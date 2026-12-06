package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.MarineLens;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;

public final class MarineView {
    static volatile boolean enabled = true;

    private static boolean frame;
    private static WoofEngine.Pin pin;
    private static MarineLens.Rect gui, shown;
    private static double[] lens;
    private static boolean merge;
    private static GpuTextureView mergeSmoothed;
    private static WorldPass told;

    public static void newFrame() {
        frame = false;
        pin = null;
        merge = false;
        mergeSmoothed = null;
    }

    public static double[] place() {
        newFrame();
        final Minecraft mc = Minecraft.getInstance();
        if (!enabled || !(mc.gui.screen() instanceof DoomScreen screen) || !screen.aspectCorrect() || Steve.on()
            || mc.player == null || mc.getCameraEntity() != mc.player || !LevelWorld.is(mc.level)) {
            return null;
        }
        final FreeCamera.Anchor a = Steve.anchor();
        final WoofEngine eng = Woof.engine();
        final WorldPass pass = Woof.worldPass();
        if (a == null || eng == null || !eng.running() || !eng.ownView() || pass == null || pass.failure() != null
            || pass.mergeFailure() != null) {
            return null;
        }
        final WoofEngine.Pin p = eng.pin();
        final Snapshot s = p == null ? null : p.snap();
        final WoofEngine.Scene level = eng.scene();
        if (s == null || s.gamestate != Snapshot.GS_LEVEL || s.demoPlayback || s.automapActive || s.epoch != Steve.anchorEpoch()
            || level == null || level.level().epoch != s.epoch || s.projection <= 0 || s.viewWidth <= 0 || s.viewHeight <= 0
            || s.videoWidth <= 0 || s.videoHeight <= 0) {
            return null;
        }
        final Window w = mc.getWindow();
        final int scale = w.getGuiScale();
        gui = MarineLens.fit(w.getGuiScaledWidth(), w.getGuiScaledHeight(), s.videoWidth, s.videoHeight, true);
        shown = new MarineLens.Rect(gui.x() * scale, gui.y() * scale, gui.w() * scale, gui.h() * scale);
        lens = MarineLens.projection(w.getWidth(), w.getHeight(), shown, s.videoWidth, s.videoHeight, s.viewWindowX, s.viewWindowY,
            s.viewWidth, s.viewHeight, s.projection / 65536.0, FreeCamera.STRETCH);
        pin = p;
        frame = true;
        return MarineLens.eye(a, s.viewAt(s.displayPlayer, p.frac()));
    }

    public static boolean frame() {
        return frame;
    }

    // must match WoofScreen.extractBackground
    public static boolean worldHidden() {
        return !frame && !ReplayView.world() && Minecraft.getInstance().gui.screen() instanceof DoomScreen;
    }

    static WoofEngine.Pin pin() {
        return pin;
    }

    public static float cullFov() {
        return (float) Math.toDegrees(2 * Math.atan(lens[4] * 1.05));
    }

    public static void lens(Matrix4f projection) {
        if (frame) {
            projection.m00((float) lens[0]).m11((float) lens[1]).m20((float) lens[2]).m21((float) lens[3]);
        }
    }

    static MarineLens.Rect frameRect() {
        return frame ? gui : null;
    }

    static boolean fits(int x, int y, int w, int h) {
        return frame && gui.x() == x && gui.y() == y && gui.w() == w && gui.h() == h;
    }

    static void mergeNext(GpuTextureView smoothed) {
        merge = true;
        mergeSmoothed = smoothed;
    }

    static void inWorld(LevelTerrainRenderContext ctx) {
        if (!merge) {
            return;
        }
        merge = false;
        final WorldPass pass = Woof.worldPass();
        final CameraRenderState cam = ctx.levelState().cameraRenderState;
        if (pass == null || cam == null || cam.projectionMatrix == null) {
            return;
        }
        final RenderTarget main = ctx.gameRenderer().mainRenderTarget();
        final boolean zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        final Matrix4f clip = cam.viewRotationMatrix == null ? null
            : new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix).mul(new Matrix4f().set(FreeCamera.mapToWorld()));
        if (!pass.merge(main.getColorTextureView(), main.getDepthTextureView(), shown.x(), shown.y(), shown.w(), shown.h(), main.height,
            cam.projectionMatrix.m22(), cam.projectionMatrix.m32(), zeroToOne, mergeSmoothed, clip) && pass.mergeFailure() != null
            && told != pass) {
            told = pass;
            Latte.chat("the marine's view of the world failed (" + pass.mergeFailure() + "); the DOOM screen is as before");
        }
    }

    static String set(Boolean on) {
        enabled = on == null ? !enabled : on;
        return "marineview " + (enabled ? "on" : "off");
    }

    private MarineView() {
    }
}
