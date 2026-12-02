package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

import java.util.Optional;

final class MeltLayer {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("lattedoom", "melt");
    private static final int NONE = 0, MELT = 1, CROSSFADE = 2;
    private static RenderPipeline copy;
    private static Shot shot;
    private static Melt melt;
    private static int kind, ticsDone;
    private static long startNanos;

    private static final class Shot extends AbstractTexture {
        final int width, height;

        Shot(GpuDevice device, int width, int height) {
            this.width = width;
            this.height = height;
            texture = device.createTexture("latte-doom melt", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        }
    }

    private MeltLayer() {
    }

    static void begin() {
        try {
            capture();
        } catch (RuntimeException e) {
            melt = null;
            LatteDoomClient.LOG.warn("the switch's wipe failed; the switch cuts", e);
        }
    }

    private static void capture() {
        final WoofEngine e = LatteDoomClient.engine();
        kind = e == null ? MELT : switch (e.nativeApi().get(WoofNative.SCREEN_WIPE)) {
            case 0 -> NONE;
            case 2 -> CROSSFADE;
            default -> MELT;
        };
        melt = null;
        if (kind == NONE) {
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        final RenderTarget main = mc.gameRenderer.mainRenderTarget();
        if (main == null || main.getColorTextureView() == null) {
            return;
        }
        final GpuDevice device = RenderSystem.getDevice();
        if (shot == null || shot.width != main.width || shot.height != main.height) {
            shot = new Shot(device, main.width, main.height);
            mc.getTextureManager().register(ID, shot);
        }
        if (copy == null) {
            // resolve forces alpha 1: the main target can hold alpha 0
            copy = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/melt_copy"))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/resolve"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .build();
        }
        try (RenderPass pass = device.createCommandEncoder().createRenderPass(() -> "latte-doom melt copy", shot.getTextureView(),
            Optional.empty())) {
            pass.setPipeline(copy);
            pass.bindTexture("Sampler0", main.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        final WoofEngine.Frame f = e == null ? null : e.frame();
        final int unscaled = f != null && f.hud() != null ? f.hud()[WoofNative.HUD_UNSCALEDW] : 320;
        melt = new Melt(unscaled / 2, System.nanoTime());
        startNanos = System.nanoTime();
        ticsDone = 0;
    }

    static boolean active() {
        return melt != null;
    }

    static void draw(GuiGraphicsExtractor g) {
        if (melt == null || shot == null) {
            return;
        }
        final long elapsed = System.nanoTime() - startNanos;
        final int due = (int) (elapsed * 35 / 1_000_000_000L) + 1;
        final WoofEngine e = LatteDoomClient.engine();
        final Minecraft mc = Minecraft.getInstance();
        final int winW = mc.getWindow().getWidth(), winH = mc.getWindow().getHeight();
        final float gs = (float) mc.getWindow().getGuiScale();
        g.pose().pushMatrix();
        g.pose().scale(1.0f / gs, 1.0f / gs);
        if (kind == CROSSFADE) {
            final int fade = 2 * (due - 1);
            if (fade > 64) {
                melt = null;
            } else {
                g.blit(RenderPipelines.GUI_TEXTURED, ID, 0, 0, 0.0f, shot.height, winW, winH, shot.width, -shot.height,
                    shot.width, shot.height, ((64 - fade) * 255 / 64) << 24 | 0xFFFFFF);
            }
        } else {
            while (ticsDone < due && !melt.done()) {
                melt.tic();
                ticsDone++;
            }
            if (melt.done()) {
                melt = null;
            } else {
                final double frac = e != null && (e.video() & WoofNative.VIDEO_UNCAPPED) == 0 ? 1.0 : (elapsed * 35 % 1_000_000_000L) / 1e9;
                final int cols = melt.columns();
                final int hb = winW * 100 / cols, vb = winH * 100 / Melt.ROWS;
                for (int c = 0; c < cols; c++) {
                    final int x0 = c * hb / 100, x1 = (c + 1) * hb / 100;
                    final int drop = Math.max(0, melt.drop(c, frac));
                    if (drop >= Melt.ROWS || x1 <= x0) {
                        continue;
                    }
                    final int dy = drop * vb / 100;
                    g.blit(RenderPipelines.GUI_TEXTURED, ID, x0, dy, x0 * (float) shot.width / winW, shot.height, x1 - x0, winH - dy,
                        Math.round((x1 - x0) * (float) shot.width / winW), -Math.round((winH - dy) * (float) shot.height / winH),
                        shot.width, shot.height, 0xFFFFFFFF);
                }
                final int edge = cols * hb / 100;
                if (edge < winW) {
                    g.fill(edge, 0, winW, winH, 0xFF000000);
                }
            }
        }
        g.pose().popMatrix();
    }
}
