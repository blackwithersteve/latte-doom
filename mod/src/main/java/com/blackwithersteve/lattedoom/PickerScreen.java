package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.picker.Demos;
import com.blackwithersteve.lattedoom.picker.Picker;
import com.blackwithersteve.lattedoom.picker.PickerArt;
import com.blackwithersteve.lattedoom.picker.PickerFrame;
import com.blackwithersteve.lattedoom.picker.Record;
import com.blackwithersteve.lattedoom.wads.WadFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

final class PickerScreen extends Screen {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("lattedoom", "picker");
    private final Picker picker;
    private final boolean backToDoom;
    private final long openedAt = System.nanoTime();
    private final int[] frame = new int[PickerFrame.W * PickerFrame.H];
    private int[] shown;
    private DynamicTexture texture;
    private PickerArt art;
    private WadFile artFor;
    private boolean artLooked;
    private boolean whole;
    private int pxScale = 1, pxLeft, pxTop;
    private double left, top, scale = 1;

    PickerScreen(Picker picker, boolean backToDoom) {
        super(Component.literal("WAD picker"));
        this.picker = picker;
        this.backToDoom = backToDoom;
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    protected void init() {
        final var win = Minecraft.getInstance().getWindow();
        final int s = Math.min(win.getWidth() / PickerFrame.W, win.getHeight() / PickerFrame.H);
        whole = s >= 1 && win.getGuiScale() >= 1;
        if (whole) {
            pxScale = s;
            pxLeft = (win.getWidth() - PickerFrame.W * s) / 2;
            pxTop = (win.getHeight() - PickerFrame.H * s) / 2;
        } else {
            scale = Math.min((double) this.width / PickerFrame.W, (double) this.height / PickerFrame.H);
            left = (this.width - PickerFrame.W * scale) / 2;
            top = (this.height - PickerFrame.H * scale) / 2;
        }
    }

    @Override
    public void onClose() {
        LatteDoomClient.pickerClosed(backToDoom);
    }

    @Override
    public void removed() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE);
            texture = null;
        }
    }

    private PickerArt art() {
        if (artLooked && artFor == picker.game()) {
            return art;
        }
        artLooked = true;
        artFor = picker.game();
        art = find();
        return art;
    }

    private PickerArt find() {
        if (picker.game() != null) {
            final PickerArt a = PickerArt.of(picker.game().path());
            if (a != null) {
                return a;
            }
        }
        for (WadFile g : picker.games) {
            final PickerArt a = PickerArt.of(g.path());
            if (a != null) {
                return a;
            }
        }
        return null;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, 0xFF000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        final PickerArt art = art();
        if (art == null) {
            g.centeredText(this.font, "No DOOM or DOOM II the picker can be drawn from.", this.width / 2, this.height / 2 - 6, 0xFFFF5555);
            g.centeredText(this.font, "Put DOOM2.WAD or DOOM.WAD in config/latte-doom/wads. Escape closes this.", this.width / 2,
                this.height / 2 + 6, 0xFFFFFFFF);
            return;
        }
        final int skull = (int) (((System.nanoTime() - openedAt) * 35 / 1_000_000_000L / 8) & 1);
        PickerFrame.draw(picker, art, skull, frame);
        if (texture == null) {
            texture = new DynamicTexture("latte-doom picker", PickerFrame.W, PickerFrame.H, true);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            shown = null;
        }
        if (shown == null || !Arrays.equals(shown, frame)) {
            final var pixels = texture.getPixels();
            for (int y = 0; y < PickerFrame.H; y++) {
                for (int x = 0; x < PickerFrame.W; x++) {
                    pixels.setPixel(x, y, frame[y * PickerFrame.W + x]);
                }
            }
            texture.upload();
            shown = frame.clone();
        }
        if (whole) {
            final float gs = Minecraft.getInstance().getWindow().getGuiScale();
            g.pose().pushMatrix();
            g.pose().scale(1.0f / gs, 1.0f / gs);
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, pxLeft, pxTop, 0.0f, 0.0f, PickerFrame.W * pxScale, PickerFrame.H * pxScale,
                PickerFrame.W, PickerFrame.H, PickerFrame.W, PickerFrame.H);
            g.pose().popMatrix();
        } else {
            final int w = (int) Math.round(PickerFrame.W * scale), h = (int) Math.round(PickerFrame.H * scale);
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, (int) Math.round(left), (int) Math.round(top), 0.0f, 0.0f, w, h,
                PickerFrame.W, PickerFrame.H, PickerFrame.W, PickerFrame.H);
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
        if (event.isEscape() && picker.record() != null) {
            picker.closeRecord();
            return true;
        }
        if (event.isEscape() && picker.demos() != null) {
            picker.closeDemos();
            return true;
        }
        if (event.isEscape() || LatteDoomClient.isPickerKey(event)) {
            onClose();
            return true;
        }
        final Picker.Key k = switch (event.key()) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_KP_8 -> Picker.Key.UP;
            case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_KP_2 -> Picker.Key.DOWN;
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_KP_4 -> Picker.Key.LEFT;
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_KP_6 -> Picker.Key.RIGHT;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> Picker.Key.ENTER;
            default -> null;
        };
        if (k != null) {
            picker.key(k);
            act();
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (art() != null) {
            picker.hover(toFrame(x, true), toFrame(y, false));
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && art() != null) {
            picker.click(toFrame(event.x(), true), toFrame(event.y(), false), doubleClick);
            act();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (art() != null) {
            picker.scroll(toFrame(x, true), toFrame(y, false), scrollY);
        }
        return true;
    }

    private void act() {
        if (picker.wishNames() != null) {
            LatteDoomClient.playPicked(picker.wishNames(), List.of());
            return;
        }
        final Demos.Entry w = picker.takeWatch();
        if (w != null) {
            LatteDoomClient.watch(w, picker.choice(), Demos.name(w));
            return;
        }
        final Record r = picker.takeRecord();
        if (r != null) {
            LatteDoomClient.record(r, picker.choice());
            return;
        }
        if (picker.takeFolder()) {
            LatteDoomClient.openDemoFolder();
        }
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        final List<Path> added = Demos.add(LatteDoomClient.demoDir(), paths);
        if (!added.isEmpty()) {
            picker.openDemos(added.get(0).toString());
        }
    }
}
