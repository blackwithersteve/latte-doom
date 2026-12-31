package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Listed;
import com.blackwithersteve.lattedoom.picker.Demos;
import com.blackwithersteve.lattedoom.picker.Picker;
import com.blackwithersteve.lattedoom.picker.PickerArt;
import com.blackwithersteve.lattedoom.picker.PickerFrame;
import com.blackwithersteve.lattedoom.picker.Record;
import com.blackwithersteve.lattedoom.wads.WadFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.List;

final class PickerScreen extends FrameScreen {
    private final Picker picker;
    private final boolean backToDoom;
    private PickerArt art;
    private WadFile artFor;
    private boolean artLooked;
    private List<Listed> games;

    PickerScreen(Picker picker, boolean backToDoom) {
        super("WAD picker", "picker");
        this.picker = picker;
        this.backToDoom = backToDoom;
        games = Coop.served() ? Coop.games() : List.of();
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void tick() {
        final List<Listed> now = Coop.served() ? Coop.games() : List.of();
        if (now != games) {
            games = now;
            Coop.shared(picker.library, now, picker::shared);
        }
    }

    @Override
    public void onClose() {
        LatteDoomClient.pickerClosed(backToDoom);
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
        blitFrame(g);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape() && picker.asking()) {
            picker.closeAsk();
            return true;
        }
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
            LatteDoomClient.playPicked(picker.wishNames(), List.of(), picker.wishSteve());
            return;
        }
        final int join = picker.takeJoin();
        if (join != 0) {
            Minecraft.getInstance().gui.setScreen(null);
            Coop.join(join, picker.wishSteve());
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
