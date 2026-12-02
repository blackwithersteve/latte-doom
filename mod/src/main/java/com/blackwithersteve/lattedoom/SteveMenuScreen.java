package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.HudLayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

final class SteveMenuScreen extends Screen {
    private static boolean pauseOver;
    private final WoofEngine engine;
    private final Set<Integer> held = new HashSet<>();
    private boolean escapeDown = true;
    private boolean seen;
    private final int openTic;
    private static int bareSince = -1;
    private int[] frame = {0, 0, 1, 1};
    private boolean frameChanged = true;

    private SteveMenuScreen(WoofEngine engine, boolean up) {
        super(Component.literal("Woof's menu"));
        this.engine = engine;
        final Snapshot s = engine.snapshot();
        this.openTic = s == null ? 0 : s.gametic;
        this.seen = up;
    }

    static boolean escape() {
        if (!escapeRepeat()) {
            return false;
        }
        final WoofEngine e = LatteDoomClient.engine();
        final boolean up = (e.nativeApi().get(WoofNative.MENU_STATE) & WoofNative.MENU_ACTIVE) != 0;
        Minecraft.getInstance().gui.setScreen(new SteveMenuScreen(e, up));
        if (!up) {
            e.nativeApi().postKey(KeyTable.KEY_ESCAPE, true, 0);
            e.nativeApi().postKey(KeyTable.KEY_ESCAPE, false, 0);
        }
        return true;
    }

    static boolean escapeRepeat() {
        final Minecraft mc = Minecraft.getInstance();
        final WoofEngine e = LatteDoomClient.engine();
        return mc.gui.screen() == null && mc.player != null && SteveMode.on() && e != null && e.running()
            && GLFW.glfwGetKey(mc.getWindow().handle(), GLFW.GLFW_KEY_F3) != GLFW.GLFW_PRESS;
    }

    static void tick(Minecraft mc) {
        final WoofEngine e = LatteDoomClient.engine();
        if (!pauseOver) {
            final Snapshot s = e == null || !e.running() ? null : e.snapshot();
            if (s != null && s.menuActive && mc.gui.screen() == null && mc.player != null && SteveMode.on()) {
                if (bareSince < 0) {
                    bareSince = s.gametic;
                } else if (s.gametic - bareSince >= 3) {
                    bareSince = -1;
                    mc.gui.setScreen(new SteveMenuScreen(e, true));
                }
            } else {
                bareSince = -1;
            }
            return;
        }
        if (mc.player == null || e == null || !e.running()) {
            pauseOver = false;
            return;
        }
        if (mc.gui.screen() == null) {
            pauseOver = false;
            if ((e.nativeApi().get(WoofNative.MENU_STATE) & WoofNative.MENU_TOP) != 0) {
                e.nativeApi().postKey(KeyTable.KEY_ESCAPE, true, 0);
                e.nativeApi().postKey(KeyTable.KEY_ESCAPE, false, 0);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (!engine.running()) {
            onClose();
            return;
        }
        // the snapshot, not a live read: mid-tic the menu can look closed
        final Snapshot snap = engine.snapshot();
        if (snap != null && snap.menuActive) {
            seen = true;
        } else if (seen || snap != null && snap.gametic - openTic >= 2) {
            onClose();
            return;
        }
        pointer();
        final WoofEngine.Frame f = engine.frame();
        for (int k = f == null ? 0 : HudLayer.fullShades(f.shades(), f.width(), f.height()); k > 0; k--) {
            g.fill(0, 0, this.width, this.height, HudLayer.MENU_SHADE_FILL);
        }
        final int[] r = SteveHud.drawMenuLayer(g);
        if (r != null && !Arrays.equals(r, frame)) {
            frame = r;
            final Minecraft mc = Minecraft.getInstance();
            engine.nativeApi().postMouseState((float) ((mc.mouseHandler.getScaledXPos(mc.getWindow()) - frame[0]) / frame[2]),
                (float) ((mc.mouseHandler.getScaledYPos(mc.getWindow()) - frame[1]) / frame[3]), true);
            frameChanged = false;
        }
    }

    private void pointer() {
        final long handle = Minecraft.getInstance().getWindow().handle();
        final int want = engine.nativeApi().get(WoofNative.SHOW_CURSOR) != 0 ? GLFW.GLFW_CURSOR_NORMAL : GLFW.GLFW_CURSOR_HIDDEN;
        if (GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) != want) {
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, want);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (escapeDown) {
                return true;
            }
            if ((engine.nativeApi().get(WoofNative.MENU_STATE) & WoofNative.MENU_TOP) != 0) {
                releaseHeld();
                pauseOver = true;
                Minecraft.getInstance().gui.setScreen(new PauseScreen(true));
                return true;
            }
        }
        final int key = KeyTable.map(event.key());
        if (key != 0) {
            held.add(key);
            engine.nativeApi().postKey(key, true, key < 128 ? key : 0);
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            escapeDown = false;
        }
        final int key = KeyTable.map(event.key());
        if (key != 0 && held.remove(key)) {
            engine.nativeApi().postKey(key, false, 0);
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        final String s = event.codepointAsString();
        if (!s.isEmpty()) {
            final int c = s.codePointAt(0);
            if (c > 0 && c < 128) {
                engine.nativeApi().postText(c);
            }
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        engine.nativeApi().postMouseState((float) ((x - frame[0]) / frame[2]), (float) ((y - frame[1]) / frame[3]), frameChanged);
        frameChanged = false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        engine.nativeApi().postMouseButton(KeyTable.button(event.button()), true);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        engine.nativeApi().postMouseButton(KeyTable.button(event.button()), false);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        final int wheel = KeyTable.wheel(scrollX, scrollY);
        if (wheel >= 0) {
            engine.nativeApi().postMouseButton(wheel, true);
        }
        return true;
    }

    @Override
    public void removed() {
        releaseHeld();
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
    }

    private void releaseHeld() {
        if (engine.running()) { // running is cleared before the library unloads
            for (int key : held) {
                engine.nativeApi().postKey(key, false, 0);
            }
        }
        held.clear();
    }
}
