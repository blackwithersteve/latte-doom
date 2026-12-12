package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.lwjgl.glfw.GLFW;

public final class ReplayView {
    private static final double FLY = 8, FAST = 3;

    private static boolean free, start, frame, hiding, hidBefore;
    private static boolean fwd, back, left, right, up, down, fast;
    private static double fx, fy, fz, fyaw, fpitch;
    private static long flewAt, litAt;
    private static double[] last;
    private static FreeCamera.Anchor anchor;
    private static int anchorEpoch = Integer.MIN_VALUE;
    private static WoofEngine.Pin pin;

    public static void newFrame() {
        frame = false;
        pin = null;
    }

    public static boolean frame() {
        return frame;
    }

    static double[] lit() {
        final double[] at = last;
        return at != null && anchor != null && System.nanoTime() - litAt < 500_000_000L ? at : null;
    }

    static FreeCamera.Anchor anchor() {
        return anchor;
    }

    private static Snapshot playing(WoofEngine eng) {
        final Snapshot s = eng == null || !eng.running() ? null : eng.snapshot();
        return s != null && s.demoPlayback ? s : null;
    }

    public static double[] place() {
        newFrame();
        final Minecraft mc = Minecraft.getInstance();
        final WoofEngine eng = Woof.engine();
        if (!free || !(mc.gui.screen() instanceof DoomScreen) || mc.player == null || mc.level == null || playing(eng) == null
            || !LevelWorld.is(mc.level)) {
            return null;
        }
        final WorldPass pass = Woof.worldPass();
        final WoofEngine.Frame f = eng.frame();
        final WoofEngine.Pin p = eng.pin();
        final Snapshot s = p == null ? null : p.snap();
        final WoofEngine.Scene scene = eng.scene();
        if (pass == null || pass.failure() != null || !eng.ownView() || f == null || f.wipe() != null || s == null || !s.demoPlayback
            || s.gamestate != Snapshot.GS_LEVEL || s.automapActive || scene == null || scene.level().epoch != s.epoch || s.projection <= 0) {
            return null;
        }
        final int mo = s.playerMobj(s.displayPlayer);
        if (mo < 0 || mo >= s.numMobjs) {
            return null;
        }
        if (anchor == null || anchorEpoch != s.epoch) {
            anchor = FreeCamera.anchorFor(s);
            anchorEpoch = s.epoch;
        }
        if (start) {
            final int[] v = s.viewAt(s.displayPlayer, p.frac());
            fx = anchor.worldX(v[0] / 65536.0);
            fy = anchor.worldY(v[2] / 65536.0);
            fz = anchor.worldZ(v[1] / 65536.0);
            fyaw = -(v[3] & 0xFFFFFFFFL) * (360.0 / 4294967296.0) - 90.0;
            fpitch = FreeCamera.xRot(v[4]);
            flewAt = 0;
            start = false;
        }
        if (!hiding) {
            hidBefore = SceneBuilder.hideViewer;
            hiding = true;
        }
        SceneBuilder.hideViewer = false;
        final long now = System.nanoTime();
        final double dt = flewAt == 0 ? 0 : Math.min(0.1, (now - flewAt) / 1e9), blocks = FLY * (fast ? FAST : 1) * dt;
        flewAt = now;
        final double forward = (fwd ? 1 : 0) - (back ? 1 : 0), strafe = (right ? 1 : 0) - (left ? 1 : 0);
        final double r = Math.toRadians(fyaw), len = Math.sqrt(forward * forward + strafe * strafe);
        final double along = len > 1 ? forward / len : forward, aside = len > 1 ? strafe / len : strafe;
        // Minecraft's yaw 0 looks south (+z), its right is west (-x)
        fx += (-Math.sin(r) * along - Math.cos(r) * aside) * blocks;
        fy += ((up ? 1 : 0) - (down ? 1 : 0)) * blocks;
        fz += (Math.cos(r) * along - Math.sin(r) * aside) * blocks;
        last = new double[]{fx, fy, fz, fyaw, fpitch};
        litAt = now;
        pin = p;
        frame = true;
        return last;
    }

    static void tick(Minecraft mc) {
        final WoofEngine eng = Woof.engine();
        if (playing(eng) != null && mc.gui.screen() instanceof DoomScreen) {
            eng.takeHostEvents(); // none from before the demo reach the game after it
            return;
        }
        free = false;
        fwd = back = left = right = up = down = fast = false;
        last = null;
        if (hiding) {
            SceneBuilder.hideViewer = hidBefore;
            hiding = false;
        }
    }

    static boolean key(KeyEvent event) {
        if (playing(Woof.engine()) == null) {
            return false;
        }
        if (event.key() != GLFW.GLFW_KEY_F6) {
            return free && held(event.key(), true);
        }
        free = !free;
        start = free;
        return true;
    }

    static boolean release(KeyEvent event) {
        return free && held(event.key(), false);
    }

    private static boolean held(int key, boolean down) {
        switch (key) {
            case GLFW.GLFW_KEY_W -> fwd = down;
            case GLFW.GLFW_KEY_S -> back = down;
            case GLFW.GLFW_KEY_A -> left = down;
            case GLFW.GLFW_KEY_D -> right = down;
            case GLFW.GLFW_KEY_SPACE -> up = down;
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> ReplayView.down = down;
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> fast = down;
            default -> {
                return false;
            }
        }
        return true;
    }

    static boolean look(double dx, double dy) {
        if (!free || playing(Woof.engine()) == null) {
            return false;
        }
        final var o = Minecraft.getInstance().options;
        final double s = o.sensitivity().get() * 0.6 + 0.2, k = s * s * s * 8.0 * 0.15;
        fyaw += dx * k * (o.invertMouseX().get() ? -1 : 1);
        fpitch = Math.max(-90, Math.min(90, fpitch + dy * k * (o.invertMouseY().get() ? -1 : 1)));
        return true;
    }

    static void inWorld(LevelTerrainRenderContext ctx) {
        if (!frame || anchor == null) {
            return;
        }
        final WorldPass pass = Woof.worldPass();
        final WoofEngine.Pin p = pin;
        final Snapshot snap = p == null ? null : p.snap();
        final CameraRenderState cam = ctx.levelState().cameraRenderState;
        if (Woof.engine() == null || pass == null || snap == null || cam == null || cam.pos == null || cam.projectionMatrix == null
            || cam.viewRotationMatrix == null) {
            return;
        }
        pass.renderInWorld(ctx, anchor, snap, p, true);
    }

    private ReplayView() {
    }
}
