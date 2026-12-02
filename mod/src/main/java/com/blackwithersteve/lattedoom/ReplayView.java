package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Lerp;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.ReplayCamera;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;
import com.blackwithersteve.lattedoom.scene.View;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

public final class ReplayView {
    private enum Look { EYES, BEHIND, FRONT }

    private static final double EYE = 1.62, FLY = 8, FAST = 3;
    private static final int STAND_IN_ID = -24601;
    private static final Matrix4f MAP_TO_WORLD = new Matrix4f().set(FreeCamera.mapToWorld());

    private static Look look = Look.BEHIND;
    private static boolean free, frame, drives, hiding, hidBefore;
    private static boolean fwd, back, left, right, up, down, fast;
    private static double fx, fy, fz, fyaw, fpitch;
    private static long flewAt, litAt;
    private static double[] last;
    private static FreeCamera.Anchor anchor;
    private static int anchorEpoch = Integer.MIN_VALUE;
    private static WoofEngine.Pin pin;
    private static StandIn standIn;
    private static double bodyX, bodyY, bodyZ, tickX, tickZ;
    private static float bodyYaw, bodyPitch, turnYaw;
    private static ReplayTape.Body tape;
    private static boolean shown;

    interface StandInHandle {
        void swing(InteractionHand hand);

        void wear(EquipmentSlot slot, ItemStack stack);

        void use(int hand);
    }

    private static final class StandIn extends RemotePlayer implements StandInHandle {
        StandIn(ClientLevel level, GameProfile profile, LocalPlayer like) {
            super(level, profile);
            getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION, like.getEntityData().get(DATA_PLAYER_MODE_CUSTOMISATION));
        }

        @Override
        public PlayerSkin getSkin() {
            final LocalPlayer p = Minecraft.getInstance().player;
            return p != null ? p.getSkin() : super.getSkin();
        }

        @Override
        public void tick() {
            oAttackAnim = attackAnim;
            updateSwingTime();
            if (isUsingItem() && useItemRemaining > 0) {
                useItemRemaining--;
            }
        }

        @Override
        public void aiStep() {
        }

        @Override
        public void wear(EquipmentSlot slot, ItemStack stack) {
            if (!ItemStack.matches(getItemBySlot(slot), stack)) {
                setItemSlot(slot, stack.copy());
            }
        }

        @Override
        public void use(int hand) {
            setLivingEntityFlag(2, hand == 1);
            setLivingEntityFlag(1, hand >= 0);
        }

        void pose(ReplayTape.Body b) {
            if (b == null) {
                return;
            }
            final Pose p = b.minecraftPose();
            if (getPose() != p) {
                setPose(p);
            }
            setShiftKeyDown((b.flags() & ReplayTape.CROUCH) != 0);
            setSprinting((b.flags() & ReplayTape.SPRINT) != 0);
        }
    }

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

    static boolean plain() {
        return frame && (free || look != Look.EYES);
    }

    public static boolean standIn(Entity e) {
        return e != null && e == standIn;
    }

    static boolean world() {
        return frame;
    }

    private static Snapshot playing(WoofEngine eng) {
        final Snapshot s = eng == null || !eng.running() ? null : eng.snapshot();
        return s != null && s.demoPlayback ? s : null;
    }

    public static double[] place() {
        newFrame();
        final Minecraft mc = Minecraft.getInstance();
        final double[] cam = camera(mc);
        if (cam == null) {
            dropStandIn(mc);
        }
        return cam;
    }

    private static double[] camera(Minecraft mc) {
        final WoofEngine eng = LatteDoomClient.engine();
        if (!(mc.gui.screen() instanceof WoofScreen) || mc.player == null || mc.level == null || playing(eng) == null
            || !Voidworld.inside(mc)) {
            return null;
        }
        final WorldPass pass = LatteDoomClient.worldPass();
        final WoofEngine.Frame f = eng.frame();
        final WoofEngine.Pin p = eng.pin();
        final Snapshot s = p == null ? null : p.snap();
        final WoofEngine.Scene scene = eng.scene();
        if (pass == null || pass.failure() != null || !eng.ownView() || f == null || f.wipe() != null || s == null || !s.demoPlayback
            || s.gamestate != Snapshot.GS_LEVEL || s.automapActive || scene == null || scene.level().epoch != s.epoch || s.projection <= 0) {
            return null;
        }
        drives = eng.nativeApi().get(WoofNative.REPLAY_DRIVE) != 0;
        final int mo = s.playerMobj(s.displayPlayer);
        if (!free && !drives || mo < 0 || mo >= s.numMobjs) {
            return null;
        }
        tape = ReplayTape.bodyAt(eng.nativeApi().get(WoofNative.PLAYBACK_TIC) - 1, p.frac());
        if (anchor == null || anchorEpoch != s.epoch) {
            anchor = FreeCamera.anchorFor(s);
            anchorEpoch = s.epoch;
        }
        final int[] v = s.viewAt(s.displayPlayer, p.frac());
        final int z = s.mobjLerps(mo) ? Lerp.fixed(s.mobjZOld(mo), s.mobjZ(mo), p.frac()) : s.mobjZ(mo);
        bodyX = anchor.worldX(v[0] / 65536.0);
        bodyY = anchor.worldY(z / 65536.0);
        bodyZ = anchor.worldZ(v[1] / 65536.0);
        bodyYaw = (float) (-(v[3] & 0xFFFFFFFFL) * (360.0 / 4294967296.0) - 90.0);
        bodyPitch = (float) FreeCamera.xRot(v[4]);
        if (!drives && tape != null) {
            bodyX = tape.x();
            bodyY = tape.y();
            bodyZ = tape.z();
            bodyYaw = tape.head();
            bodyPitch = tape.pitch();
        }
        turnYaw = tape != null ? tape.body() : bodyYaw;
        hideViewer(drives);
        final double[] cam;
        if (free) {
            cam = fly();
        } else if (look == Look.EYES) {
            cam = new double[]{bodyX, bodyY + EYE, bodyZ, bodyYaw, bodyPitch};
        } else {
            final double sign = look == Look.BEHIND ? -1 : 1;
            final double[] d = ReplayCamera.look(bodyYaw, bodyPitch);
            final double[] dir = {d[0] * sign, d[1] * sign, d[2] * sign};
            final double ey = bodyY + EYE;
            double reach = ReplayCamera.reach(scene.level(), s, anchor, bodyX, ey, bodyZ, dir, ReplayCamera.DISTANCE);
            final Vec3 eye = new Vec3(bodyX, ey, bodyZ);
            final HitResult hit = mc.level.clip(new ClipContext(eye, eye.add(dir[0] * reach, dir[1] * reach, dir[2] * reach),
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.BLOCK) {
                reach = Math.max(0, hit.getLocation().distanceTo(eye) - ReplayCamera.MARGIN);
            }
            cam = new double[]{bodyX + dir[0] * reach, ey + dir[1] * reach, bodyZ + dir[2] * reach,
                look == Look.BEHIND ? bodyYaw : bodyYaw + 180, look == Look.BEHIND ? bodyPitch : -bodyPitch};
        }
        shown = drives && (free || look != Look.EYES) || free && tape != null;
        standIn(mc, shown);
        last = cam;
        litAt = System.nanoTime();
        pin = p;
        frame = true;
        return cam;
    }

    private static double[] fly() {
        final long now = System.nanoTime();
        final double dt = flewAt == 0 ? 0 : Math.min(0.1, (now - flewAt) / 1e9);
        flewAt = now;
        final double[] at = ReplayCamera.fly(fx, fy, fz, fyaw, (fwd ? 1 : 0) - (back ? 1 : 0), (right ? 1 : 0) - (left ? 1 : 0),
            (up ? 1 : 0) - (down ? 1 : 0), FLY * (fast ? FAST : 1) * dt);
        fx = at[0];
        fy = at[1];
        fz = at[2];
        return new double[]{fx, fy, fz, fyaw, fpitch};
    }

    private static void hideViewer(boolean hide) {
        if (!hiding) {
            hidBefore = SceneBuilder.hideViewer;
            hiding = true;
        }
        SceneBuilder.hideViewer = hide;
    }

    private static void standIn(Minecraft mc, boolean shown) {
        if (!shown || mc.level == null || mc.player == null) {
            dropStandIn(mc);
            return;
        }
        if (standIn == null || standIn.level() != mc.level) {
            dropStandIn(mc);
            standIn = new StandIn(mc.level, new GameProfile(UUID.randomUUID(), mc.player.getGameProfile().name()), mc.player);
            standIn.setId(STAND_IN_ID);
            standIn.snapTo(bodyX, bodyY, bodyZ, bodyYaw, bodyPitch);
            tickX = bodyX;
            tickZ = bodyZ;
            mc.level.addEntity(standIn);
        }
        standIn.setPos(bodyX, bodyY, bodyZ);
        standIn.setYRot(bodyYaw);
        standIn.setXRot(bodyPitch);
        standIn.yHeadRot = standIn.yHeadRotO = bodyYaw;
        standIn.yBodyRot = standIn.yBodyRotO = turnYaw;
        standIn.pose(tape);
        standIn.setOldPosAndRot();
    }

    private static void dropStandIn(Minecraft mc) {
        if (standIn != null) {
            if (standIn.level() == mc.level && mc.level != null) {
                mc.level.removeEntity(standIn.getId(), Entity.RemovalReason.DISCARDED);
            }
            standIn = null;
        }
    }

    static void tick(Minecraft mc) {
        final WoofEngine eng = LatteDoomClient.engine();
        if (playing(eng) == null || !(mc.gui.screen() instanceof WoofScreen)) {
            stop(mc);
            return;
        }
        ReplayTape.play(mc, eng.nativeApi().get(WoofNative.PLAYBACK_TIC) - 1, standIn);
        final int[] ev = eng.takeHostEvents();
        if (shown) {
            SteveMode.voices(mc, ev, bodyX, bodyY, bodyZ);
        }
        if (standIn != null) {
            final double moved = Math.hypot(bodyX - tickX, bodyZ - tickZ);
            standIn.walkAnimation.update((float) Math.min(moved * 4.0, 1.0), 0.4f, 1.0f);
        }
        tickX = bodyX;
        tickZ = bodyZ;
    }

    private static void stop(Minecraft mc) {
        dropStandIn(mc);
        ReplayTape.stop(mc);
        tape = null;
        free = false;
        fwd = back = left = right = up = down = fast = false;
        last = null;
        if (hiding) {
            SceneBuilder.hideViewer = hidBefore;
            hiding = false;
        }
    }

    static boolean key(KeyEvent event) {
        if (playing(LatteDoomClient.engine()) == null) {
            return false;
        }
        switch (event.key()) {
            case GLFW.GLFW_KEY_F5 -> look = Look.values()[(look.ordinal() + 1) % Look.values().length];
            case GLFW.GLFW_KEY_F6 -> {
                free = !free;
                if (free) {
                    final double[] from = last;
                    fx = from != null ? from[0] : bodyX;
                    fy = from != null ? from[1] : bodyY + EYE;
                    fz = from != null ? from[2] : bodyZ;
                    fyaw = from != null ? from[3] : bodyYaw;
                    fpitch = from != null ? from[4] : bodyPitch;
                    flewAt = 0;
                }
            }
            default -> {
                return free && held(event.key(), true);
            }
        }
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
        if (!free || playing(LatteDoomClient.engine()) == null) {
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
        final WoofEngine engine = LatteDoomClient.engine();
        final WorldPass pass = LatteDoomClient.worldPass();
        final Minecraft mc = Minecraft.getInstance();
        final WoofEngine.Pin p = pin;
        final Snapshot snap = p == null ? null : p.snap();
        final CameraRenderState cam = ctx.levelState().cameraRenderState;
        if (engine == null || pass == null || snap == null || cam == null || cam.pos == null || cam.projectionMatrix == null
            || cam.viewRotationMatrix == null) {
            return;
        }
        final RenderTarget main = ctx.gameRenderer().mainRenderTarget();
        final int levelH = snap.videoHeight > 0 && snap.videoHeight < main.height ? snap.videoHeight : main.height;
        final int levelW = levelH == main.height ? main.width : Math.max(1, (int) Math.round(main.width * (double) levelH / main.height));
        final double vfov = Math.toDegrees(2 * Math.atan(1 / Math.max(1e-3, Math.abs(cam.projectionMatrix.m11()))));
        final View view = FreeCamera.view(anchor, cam.pos.x, cam.pos.y, cam.pos.z, cam.yRot, cam.xRot, vfov, levelW, levelH,
            snap.projection / 65536.0);
        final Matrix4f clip = new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix).mul(MAP_TO_WORLD);
        final boolean drawn = pass.renderInWorld(view, clip, main.getColorTextureView(), main.getDepthTextureView(), main.width, main.height,
            levelW, levelH, Voidworld.inside(mc), p, plain());
        engine.levelShown(mc.getFrameTimeNs(), drawn ? snap.videoHeight : 0);
    }

    private ReplayView() {
    }
}
