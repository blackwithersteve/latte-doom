package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.BlockRule;
import com.blackwithersteve.lattedoom.scene.GpuScene;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;

final class Woof {
    private static WoofEngine engine;
    private static WorldPass worldPass;
    private static Boolean startView;
    private static int startRenderer;
    private static boolean viewChosen = true;

    static WoofEngine engine() {
        return engine;
    }

    static WorldPass worldPass() {
        return worldPass;
    }

    static boolean running() {
        return engine != null && engine.running();
    }

    static void started(WoofEngine e, Boolean view) {
        engine = e;
        worldPass = new WorldPass(e);
        startView = view;
        viewChosen = false;
    }

    static WoofEngine end() {
        final WoofEngine e = engine;
        engine = null;
        if (worldPass != null) {
            worldPass.close();
            worldPass = null;
        }
        return e;
    }

    static void chooseStartView() {
        if (viewChosen || engine == null || engine.frame() == null) {
            return;
        }
        viewChosen = true;
        startRenderer = engine.nativeApi().get(WoofNative.RENDERER);
        followHardware();
    }

    static void followHardware() {
        if (!running() || !viewChosen) {
            return;
        }
        final var n = engine.nativeApi();
        final boolean extras = n.get(WoofNative.EXTRAS) != 0;
        SceneBuilder.spritesFaceEye = extras && n.get(WoofNative.SPRITES_FACE_EYE) != 0;
        WorldPass.lighting = extras ? n.get(WoofNative.LIGHTING) : GpuScene.BANDED;
        WorldPass.ao = extras ? n.get(WoofNative.AMBIENT_OCCLUSION) : 0;
        WorldPass.bloom = extras ? n.get(WoofNative.BLOOM) : 0;
        WorldPass.lights = extras ? n.get(WoofNative.DYNAMIC_LIGHTS) : 0;
        WorldPass.lightReach = n.get(WoofNative.LIGHT_REACH);
        WorldPass.shadows = extras && n.get(WoofNative.LIGHT_SHADOWS) != 0;
        WorldPass.skyFade = extras ? n.get(WoofNative.SKY_FADE) : 0;
        SceneBuilder.spriteClipping = extras ? n.get(WoofNative.SPRITE_CLIPPING) : SceneBuilder.WOOFS;
        final int renderer = n.get(WoofNative.RENDERER);
        if (startView != null && renderer != startRenderer) {
            startView = null;
        }
        final boolean hardware = BlockRule.hardware(startView, renderer);
        final boolean ours = BlockRule.ourView(hardware, Steve.on(), worldPass != null && worldPass.failure() != null);
        if (ours != engine.ownView()) {
            engine.setOwnView(ours, sentinel());
        }
    }

    static void setSoftware(boolean on) {
        if (!running()) {
            return;
        }
        startView = null;
        engine.nativeApi().setRenderer(!on);
        followHardware();
        final boolean failed = worldPass != null && worldPass.failure() != null;
        engine.nativeApi().toggleMessage(on ? "Software Renderer" : failed ? "Hardware Renderer Unavailable" : "Hardware Renderer");
        Latte.chat(on ? (Steve.on() ? "the renderer is Software: Woof's own view once the marine is back (Steve's view stays ours)"
                : "the renderer is Software: Woof's own view")
            : failed ? "the renderer is Hardware, but the world pass failed: Woof's view stays"
            : "the renderer is Hardware: the view is ours");
    }

    static boolean hardware() {
        return running() && BlockRule.hardware(startView, engine.nativeApi().get(WoofNative.RENDERER));
    }

    static int sentinel() {
        final WoofEngine.Frame f = engine.frame();
        final int spare = f == null ? 0 : WoofEngine.marker(f.palette(), -1);
        return spare > 0 ? spare : 255;
    }

    private Woof() {
    }
}
