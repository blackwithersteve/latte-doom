package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.picker.PickerArt;
import com.blackwithersteve.lattedoom.run.Altar;
import com.blackwithersteve.lattedoom.run.AltarFrame;
import com.blackwithersteve.lattedoom.run.Pact;
import com.blackwithersteve.lattedoom.run.PactFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.UUID;

final class RunScreen extends Screen {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("lattedoom", "run");
    private static final Identifier BAR = Identifier.withDefaultNamespace("hud/experience_bar_background"),
        PROGRESS = Identifier.withDefaultNamespace("hud/experience_bar_progress");
    private final WoofEngine engine;
    private final PickerArt art;
    private final Altar altar;
    private final String next;
    private Pact pact, dealt;
    private int chosen; // WoofNative.PACT_*
    private final long openedAt = System.nanoTime();
    private final int[] frame = new int[AltarFrame.W * AltarFrame.H];
    private int[] shown;
    private DynamicTexture texture;
    private boolean whole, done;
    private int pxScale = 1, pxLeft, pxTop;
    private double left, top, scale = 1;

    private RunScreen(WoofEngine engine, PickerArt art, LocalPlayer p) {
        super(Component.literal("Steve's altar"));
        this.engine = engine;
        this.art = art;
        this.altar = new Altar(SteveAltar.entries(p), p.experienceLevel);
        this.next = engine.nativeApi().runNext();
    }

    static void open(Minecraft mc, WoofEngine engine) {
        final PickerArt art = art(engine);
        if (art == null || mc.player == null) {
            LatteDoomClient.LOG.warn("no DOOM art for Steve's altar; the intermission goes on");
            engine.nativeApi().postRunGo(0);
            return;
        }
        mc.gui.setScreen(new RunScreen(engine, art, mc.player));
    }

    private static PickerArt art(WoofEngine e) {
        PickerArt a = e.iwad() == null ? null : PickerArt.of(e.iwad());
        if (a == null) {
            try {
                final Launch l = Launch.read();
                a = l.iwad == null ? null : PickerArt.of(l.iwad);
            } catch (IOException ex) {
                a = null;
            }
        }
        return a;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        final var win = Minecraft.getInstance().getWindow();
        final int s = Math.min(win.getWidth() / AltarFrame.W, win.getHeight() / AltarFrame.H);
        whole = s >= 1 && win.getGuiScale() >= 1;
        if (whole) {
            pxScale = s;
            pxLeft = (win.getWidth() - AltarFrame.W * s) / 2;
            pxTop = (win.getHeight() - AltarFrame.H * s) / 2;
        } else {
            scale = Math.min((double) this.width / AltarFrame.W, (double) this.height / AltarFrame.H);
            left = (this.width - AltarFrame.W * scale) / 2;
            top = (this.height - AltarFrame.H * scale) / 2;
        }
    }

    @Override
    public void tick() {
        final LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !engine.running()) {
            Minecraft.getInstance().gui.setScreen(null);
            return;
        }
        altar.update(SteveAltar.entries(p), p.experienceLevel);
    }

    @Override
    public void removed() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE);
            texture = null;
        }
        if (!done) {
            done = true;
            engine.nativeApi().postRunGo(chosen);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, 0xFF000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        final int skull = (int) (((System.nanoTime() - openedAt) * 35 / 1_000_000_000L / 8) & 1);
        if (pact != null) {
            PactFrame.draw(pact, art, next, frame);
        } else {
            AltarFrame.draw(altar, art, skull, frame);
        }
        if (texture == null) {
            texture = new DynamicTexture("latte-doom run", AltarFrame.W, AltarFrame.H, true);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            shown = null;
        }
        if (shown == null || !Arrays.equals(shown, frame)) {
            final var pixels = texture.getPixels();
            for (int y = 0; y < AltarFrame.H; y++) {
                for (int x = 0; x < AltarFrame.W; x++) {
                    pixels.setPixel(x, y, frame[y * AltarFrame.W + x]);
                }
            }
            texture.upload();
            shown = frame.clone();
        }
        if (whole) {
            final float gs = Minecraft.getInstance().getWindow().getGuiScale();
            g.pose().pushMatrix();
            g.pose().scale(1.0f / gs, 1.0f / gs);
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, pxLeft, pxTop, 0.0f, 0.0f, AltarFrame.W * pxScale, AltarFrame.H * pxScale,
                AltarFrame.W, AltarFrame.H, AltarFrame.W, AltarFrame.H);
            g.pose().popMatrix();
        } else {
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, (int) Math.round(left), (int) Math.round(top), 0.0f, 0.0f,
                (int) Math.round(AltarFrame.W * scale), (int) Math.round(AltarFrame.H * scale), AltarFrame.W, AltarFrame.H, AltarFrame.W,
                AltarFrame.H);
        }
        final LocalPlayer p = Minecraft.getInstance().player;
        if (pact != null) {
            return;
        }
        for (int i = 0; i < Altar.ITEM_ROWS && altar.itemTop() + i < altar.entries().size(); i++) {
            final Altar.Entry e = altar.entries().get(altar.itemTop() + i);
            final int y = Altar.ITEM_Y + i * Altar.ITEM_STEP;
            at(g, AltarFrame.ICON_X, y);
            if (e.icon() instanceof ItemStack s) {
                g.item(s, 0, 0);
                g.itemDecorations(this.font, s, 0, 0);
            } else if (p != null) {
                PlayerFaceExtractor.extractRenderState(g, p.getSkin(), 0, 0, 16);
            }
            g.pose().popMatrix();
        }
        if (p != null) {
            at(g, AltarFrame.BAR_X, AltarFrame.BAR_Y);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, BAR, 0, 0, 182, 5);
            final int done = (int) (p.experienceProgress * 183.0f);
            if (done > 0) {
                g.blitSprite(RenderPipelines.GUI_TEXTURED, PROGRESS, 182, 5, 0, 0, 0, 0, done, 5);
            }
            g.pose().popMatrix();
        }
    }

    private void at(GuiGraphicsExtractor g, int fx, int fy) {
        g.pose().pushMatrix();
        if (whole) {
            final float gs = Minecraft.getInstance().getWindow().getGuiScale();
            g.pose().translate((pxLeft + fx * pxScale) / gs, (pxTop + fy * pxScale) / gs);
            g.pose().scale(pxScale / gs, pxScale / gs);
        } else {
            g.pose().translate((float) (left + fx * scale), (float) (top + fy * scale));
            g.pose().scale((float) scale, (float) scale);
        }
    }

    private double toFrame(double v, boolean across) {
        if (!whole) {
            return (v - (across ? left : top)) / scale;
        }
        final var win = Minecraft.getInstance().getWindow();
        return (v * (across ? win.getWidth() : win.getHeight()) / Math.max(1, across ? this.width : this.height)
            - (across ? pxLeft : pxTop)) / pxScale;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        final Altar.Key k = switch (event.key()) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_KP_8 -> Altar.Key.UP;
            case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_KP_2 -> Altar.Key.DOWN;
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_KP_4 -> Altar.Key.LEFT;
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_KP_6 -> Altar.Key.RIGHT;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> Altar.Key.ENTER;
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_BACKSPACE -> Altar.Key.BACK;
            default -> null;
        };
        if (k != null && pact != null) {
            pact.key(Pact.Key.valueOf(k.name()));
            act();
        } else if (k != null) {
            altar.key(k);
            act();
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (pact != null) {
            pact.hover(toFrame(x, true), toFrame(y, false));
        } else {
            altar.hover(toFrame(x, true), toFrame(y, false));
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (pact != null) {
                pact.click(toFrame(event.x(), true), toFrame(event.y(), false), doubleClick);
            } else {
                altar.click(toFrame(event.x(), true), toFrame(event.y(), false), doubleClick);
            }
            act();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (pact == null) {
            altar.scroll(toFrame(x, true), toFrame(y, false), scrollY);
        }
        return true;
    }

    private void act() {
        if (pact != null) {
            if (pact.takeBack()) {
                pact = null;
                return;
            }
            final Integer took = pact.takeChoice();
            if (took != null) {
                chosen = took;
                Minecraft.getInstance().gui.setScreen(null);
            }
            return;
        }
        final Altar.Offer o = altar.takeBuy();
        if (o != null) {
            buy(altar.buySlot(), o.key());
        }
        if (altar.takeLeave()) {
            pact = dealt != null ? dealt : (dealt = new Pact(Pact.deal(new Random())));
        }
    }

    private void buy(int slot, String key) {
        final Minecraft mc = Minecraft.getInstance();
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            return;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(key.equals(SteveAltar.REPAIR) ? SoundEvents.ANVIL_USE
            : SoundEvents.ENCHANTMENT_TABLE_USE, 1.0f));
        final UUID id = mc.player.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            final String no = sp == null ? "no player" : SteveAltar.buy(sp, slot, key);
            if (no != null) {
                LatteDoomClient.LOG.info("the altar did not sell {} for slot {}: {}", key, slot, no);
            }
        });
    }
}
