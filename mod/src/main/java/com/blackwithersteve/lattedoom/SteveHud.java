package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.HudLayer;
import com.blackwithersteve.lattedoom.scene.WipeCut;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

public final class SteveHud {
    public static final int BARE = 2 | 4 | 8;

    private static DynamicTexture layer;
    private static Identifier layerId;
    private static int texW, texH, uploadedSerial = -1;
    private static int uploadedMode = -1;
    private static int[] converted;
    private static int aspectFor = -1;
    private static boolean aspectCorrect;
    private static GpuTexture shot;
    private static GpuTextureView shotView;
    private static boolean frozen, skipWipe;
    private static final WipePass WIPE = new WipePass();

    public static boolean active() {
        final Snapshot s = steveSnapshot(true);
        return s != null && s.gamestate == Snapshot.GS_LEVEL;
    }

    public static boolean screen() {
        final Snapshot s = steveSnapshot(false);
        return s != null && s.gamestate != Snapshot.GS_LEVEL;
    }

    private static Snapshot steveSnapshot(boolean ownView) {
        final WoofEngine e = Woof.engine();
        return !Steve.on() || e == null || !e.running() || ownView && !e.ownView()
            || Minecraft.getInstance().gui.screen() instanceof DoomScreen ? null : e.snapshot();
    }

    public static boolean levelInWorld() {
        return Steve.pinned() && !(Minecraft.getInstance().gui.screen() instanceof DoomScreen);
    }

    public static boolean hidesHand() {
        return screen();
    }

    static void tick(Minecraft mc) {
        final WoofEngine e = Woof.engine();
        if (e == null || !e.running() || !Steve.on() || mc.gui.screen() instanceof DoomScreen) {
            return;
        }
        final WoofEngine.Frame f = e.frame();
        e.setDisplayHz(screen() || f != null && f.wipe() != null ? 120 : 0);
    }

    // Woof's wipe in progress is left out: the switch's own wipe covers a start as Steve
    static void skipWipe() {
        skipWipe = true;
    }

    static void drawLayer(GuiGraphicsExtractor g) {
        final boolean menuUp = Minecraft.getInstance().gui.screen() instanceof SteveMenuScreen;
        final boolean whole = screen();
        final WoofEngine e = Woof.engine();
        final WoofEngine.Frame f = e == null ? null : e.frame();
        final Snapshot s = e == null ? null : e.snapshot();
        if (f == null || s == null) {
            return;
        }
        if (skipWipe) {
            if (f.wipe() != null && !whole) {
                return;
            }
            skipWipe = false;
        }
        final WipeCut cut = f.wipe() != null && e.ownView() && Steve.on() ? new WipeCut(f.wipe()) : null;
        final boolean wiping = cut != null && (whole || active() && s.videoWidth == f.width() && s.videoHeight == f.height());
        if (!wiping) {
            frozen = false;
            if (!whole || menuUp) {
                return;
            }
        } else if (cut.marked() && !frozen) {
            frozen = freeze();
        }
        final int[] at = fit(f.width(), f.height(), aspect(e), g.guiWidth(), g.guiHeight(), !whole);
        if (whole) {
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), 0xFF000000);
        }
        if (wiping && cut.mixes()) {
            final int gs = Minecraft.getInstance().getWindow().getGuiScale();
            final GpuTextureView mixed = WIPE.render(f, cut, e.wipeScreens(cut.screens()), e.wipeTables(), e.sentinel(), e.oldViewMarker(),
                frozen ? new WipePass.Old(shotView, at[0] * gs, at[1] * gs, shot.getHeight(0)) : null, null, at[2] * gs, at[3] * gs, true);
            if (mixed != null) {
                g.blit(mixed, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), at[0], at[1], at[0] + at[2], at[1] + at[3],
                    0.0f, 1.0f, 0.0f, 1.0f);
                return;
            }
        }
        final WipeCut melt = wiping && cut.kind() == WipeCut.MELT && cut.marked() && frozen ? cut : null;
        if (melt != null) {
            oldPieces(g, melt, at, f.width(), f.height());
        }
        upload(f, e.sentinel(), whole ? 1 : 2, melt, (byte) e.oldViewMarker());
        g.blit(RenderPipelines.GUI_TEXTURED, layerId, at[0], at[1], 0.0f, 0.0f, at[2], at[3], texW, texH, texW, texH);
        if (whole && !wiping) {
            SteveRun.drawBar(g, at, texW, texH);
        }
    }

    private static boolean freeze() {
        try {
            final RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            if (main == null || main.getColorTexture() == null) {
                return false;
            }
            final GpuDevice device = RenderSystem.getDevice();
            if (shot == null || shot.getWidth(0) != main.width || shot.getHeight(0) != main.height) {
                if (shot != null) {
                    shotView.close();
                    shot.close();
                }
                shot = device.createTexture("latte-doom steve frozen", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM, main.width, main.height, 1, 1);
                shotView = device.createTextureView(shot);
            }
            device.createCommandEncoder().copyTextureToTexture(main.getColorTexture(), shot, 0, 0, 0, 0, 0, main.width, main.height);
            return true;
        } catch (RuntimeException ex) {
            Latte.LOG.warn("keeping Steve's picture for Woof's wipe failed; his old view cuts", ex);
            return false;
        }
    }

    private static void oldPieces(GuiGraphicsExtractor g, WipeCut cut, int[] at, int fw, int fh) {
        final var win = Minecraft.getInstance().getWindow();
        final float gs = (float) win.getGuiScale(), sw = shot.getWidth(0), sh = shot.getHeight(0);
        final float sx = (float) at[2] / fw, sy = (float) at[3] / fh;
        final var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        g.pose().pushMatrix();
        g.pose().translate(at[0], at[1]);
        g.pose().scale(sx, sy);
        for (WipeCut.Piece p : cut.pieces()) {
            final int rows = p.y1() - p.y0();
            final float u0 = (at[0] + p.x0() * sx) * gs / sw, u1 = (at[0] + p.x1() * sx) * gs / sw;
            final float v0 = 1.0f - (at[1] + p.srcY0() * sy) * gs / sh, v1 = 1.0f - (at[1] + (p.srcY0() + rows) * sy) * gs / sh;
            g.blit(shotView, sampler, p.x0(), p.y0(), p.x1(), p.y1(), u0, u1, v0, v1);
        }
        g.pose().popMatrix();
    }

    static int[] drawMenuLayer(GuiGraphicsExtractor g) {
        final WoofEngine e = Woof.engine();
        final WoofEngine.Frame f = e == null ? null : e.frame();
        final Snapshot s = e == null ? null : e.snapshot();
        if (f == null || s == null) {
            return null;
        }
        final boolean level = s.gamestate == Snapshot.GS_LEVEL && e.ownView() && s.videoWidth == f.width() && s.videoHeight == f.height();
        upload(f, e.sentinel(), level ? 2 : 1, null, (byte) 0);
        return blit(g, e, level, level && f.viewCleared() ? f.shades() : null);
    }

    static int[] fit(int frameW, int frameH, boolean aspect, int boxW, int boxH, boolean bottom) {
        final double frameAspect = (double) frameW / (aspect ? frameH * 1.2 : frameH);
        int destW = boxW, destH = (int) Math.round(destW / frameAspect);
        if (destH > boxH) {
            destH = boxH;
            destW = (int) Math.round(destH * frameAspect);
        }
        return new int[]{(boxW - destW) / 2, bottom ? boxH - destH : (boxH - destH) / 2, destW, destH};
    }

    private static int[] blit(GuiGraphicsExtractor g, WoofEngine e, boolean level, int[] shades) {
        final int[] at = fit(texW, texH, aspect(e), g.guiWidth(), g.guiHeight(), level);
        final int x = at[0], y = at[1], destW = at[2], destH = at[3];
        if (!level) {
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), 0xFF000000);
        }
        if (shades != null && shades.length > 0) {
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale((float) destW / texW, (float) destH / texH);
            for (int i = 0; i * 4 + 3 < shades.length; i++) {
                if (!HudLayer.fullShade(shades, i, texW, texH)) {
                    g.fill(shades[i * 4], shades[i * 4 + 1], shades[i * 4] + shades[i * 4 + 2], shades[i * 4 + 1] + shades[i * 4 + 3],
                        HudLayer.MENU_SHADE_FILL);
                }
            }
            g.pose().popMatrix();
        }
        g.blit(RenderPipelines.GUI_TEXTURED, layerId, x, y, 0.0f, 0.0f, destW, destH, texW, texH, texW, texH);
        return at;
    }

    private static boolean aspect(WoofEngine e) {
        final int id = System.identityHashCode(e);
        if (aspectFor != id) {
            aspectCorrect = e.nativeApi().get(WoofNative.ASPECT_CORRECT) != 0;
            aspectFor = id;
        }
        return aspectCorrect;
    }

    private static void upload(WoofEngine.Frame f, int sentinelIndex, int mode, WipeCut melt, byte marker) {
        if (layer == null || texW != f.width() || texH != f.height()) {
            if (layer != null) {
                layer.close();
            }
            texW = f.width();
            texH = f.height();
            layer = new DynamicTexture("latte-doom steve layer", texW, texH, true);
            layerId = Identifier.fromNamespaceAndPath("lattedoom", "steve_layer");
            Minecraft.getInstance().getTextureManager().register(layerId, layer);
            uploadedSerial = -1;
        }
        final int key = mode | (melt != null ? 4 : 0);
        if (f.serial() == uploadedSerial && key == uploadedMode) {
            return;
        }
        final NativeImage pixels = layer.getPixels();
        if (pixels == null) {
            return;
        }
        final int n = texW * texH;
        if (converted == null || converted.length != n) {
            converted = new int[n];
        }
        if (mode == 2) {
            HudLayer.convertHoles(f.pixels(), f.palette(), texW, texH, sentinelIndex, f.viewCleared(), converted);
        } else {
            HudLayer.convertWhole(f.pixels(), f.palette(), texW, texH, converted);
        }
        if (melt != null) {
            melt.punch(f.pixels(), texW, marker, converted);
        }
        final MemorySegment dst = MemorySegment.ofAddress(pixels.getPointer()).reinterpret((long) n * 4);
        MemorySegment.copy(converted, 0, dst, ValueLayout.JAVA_INT_UNALIGNED, 0, n);
        layer.upload();
        uploadedSerial = f.serial();
        uploadedMode = key;
    }

    private SteveHud() {
    }
}
