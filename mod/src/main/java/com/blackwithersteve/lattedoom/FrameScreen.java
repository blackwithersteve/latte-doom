package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.picker.DoomCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Arrays;

abstract class FrameScreen extends Screen {
    static final int W = DoomCanvas.W, H = DoomCanvas.H;
    final long openedAt = System.nanoTime();
    final int[] frame = new int[W * H];
    boolean whole;
    int pxScale = 1, pxLeft, pxTop;
    double left, top, scale = 1;
    private final String name;
    private final Identifier id;
    private int[] shown;
    private DynamicTexture texture;

    FrameScreen(String title, String name) {
        super(Component.literal(title));
        this.name = name;
        id = Identifier.fromNamespaceAndPath("lattedoom", name);
    }

    @Override
    protected void init() {
        final var win = Minecraft.getInstance().getWindow();
        final int s = Math.min(win.getWidth() / W, win.getHeight() / H);
        whole = s >= 1 && win.getGuiScale() >= 1;
        if (whole) {
            pxScale = s;
            pxLeft = (win.getWidth() - W * s) / 2;
            pxTop = (win.getHeight() - H * s) / 2;
        } else {
            scale = Math.min((double) this.width / W, (double) this.height / H);
            left = (this.width - W * scale) / 2;
            top = (this.height - H * scale) / 2;
        }
    }

    @Override
    public void removed() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(id);
            texture = null;
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, 0xFF000000);
    }

    void blitFrame(GuiGraphicsExtractor g) {
        if (texture == null) {
            texture = new DynamicTexture("latte-doom " + name, W, H, true);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            shown = null;
        }
        if (shown == null || !Arrays.equals(shown, frame)) {
            final var pixels = texture.getPixels();
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    pixels.setPixel(x, y, frame[y * W + x]);
                }
            }
            texture.upload();
            shown = frame.clone();
        }
        if (whole) {
            final float gs = Minecraft.getInstance().getWindow().getGuiScale();
            g.pose().pushMatrix();
            g.pose().scale(1.0f / gs, 1.0f / gs);
            g.blit(RenderPipelines.GUI_TEXTURED, id, pxLeft, pxTop, 0.0f, 0.0f, W * pxScale, H * pxScale, W, H, W, H);
            g.pose().popMatrix();
        } else {
            g.blit(RenderPipelines.GUI_TEXTURED, id, (int) Math.round(left), (int) Math.round(top), 0.0f, 0.0f, (int) Math.round(W * scale),
                (int) Math.round(H * scale), W, H, W, H);
        }
    }

    double toFrame(double v, boolean across) {
        if (!whole) {
            return (v - (across ? left : top)) / scale;
        }
        final var win = Minecraft.getInstance().getWindow();
        return (v * (across ? win.getWidth() : win.getHeight()) / Math.max(1, across ? this.width : this.height)
            - (across ? pxLeft : pxTop)) / pxScale;
    }
}
