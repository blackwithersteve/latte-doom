package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

final class DemoBar {
    private static final long SHOWN_MS = 3000;
    private static final int[] SPEEDS = {25, 50, 100, 200, 400, 800};
    private static final int NORMAL = 2;
    private static WoofEngine engine;
    private static boolean join, shown;
    private static int speed;
    private static long shownUntil;

    static void start(WoofEngine e, String name, boolean canJoin) {
        engine = e;
        join = canJoin;
        speed = NORMAL;
        e.nativeApi().demoName(name, canJoin);
        poke();
    }

    private static boolean playing() {
        final WoofEngine e = engine;
        final Snapshot s = e == null || !e.running() || e != LatteDoomClient.engine() ? null : e.snapshot();
        return s != null && s.demoPlayback;
    }

    private static void poke() {
        shownUntil = System.currentTimeMillis() + SHOWN_MS;
        show(true);
    }

    private static void show(boolean on) {
        shown = on;
        engine.nativeApi().demoBar(on ? SPEEDS[speed] : 0);
    }

    static void mouse() {
        if (playing()) {
            poke();
        }
    }

    static boolean key(KeyEvent event) {
        if (!playing()) {
            return false;
        }
        poke();
        switch (event.key()) {
            case GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_P -> engine.nativeApi().demoAction(WoofNative.DEMO_PAUSE);
            case GLFW.GLFW_KEY_LEFT -> engine.nativeApi().demoAction(WoofNative.DEMO_BACK);
            case GLFW.GLFW_KEY_RIGHT -> engine.nativeApi().demoAction(WoofNative.DEMO_FORWARD);
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                speed = Math.clamp(speed + (event.key() == GLFW.GLFW_KEY_UP ? 1 : -1), 0, SPEEDS.length - 1);
                engine.setSpeed(SPEEDS[speed] / 100.0);
                show(true);
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (!join) {
                    return false;
                }
                speed = NORMAL;
                engine.setSpeed(1);
                engine.nativeApi().demoAction(WoofNative.DEMO_JOIN);
            }
            case GLFW.GLFW_KEY_ESCAPE -> engine.nativeApi().demoAction(WoofNative.DEMO_STOP);
            default -> {
                return false;
            }
        }
        return true;
    }

    static void tick() {
        if (engine == null) {
            return;
        }
        if (!engine.running() || engine != LatteDoomClient.engine()) {
            engine = null;
        } else if (shown && System.currentTimeMillis() > shownUntil) {
            show(false);
        }
    }

    private DemoBar() {
    }
}
