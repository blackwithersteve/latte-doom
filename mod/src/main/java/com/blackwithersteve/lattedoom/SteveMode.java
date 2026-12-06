package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Lerp;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;
import com.blackwithersteve.lattedoom.scene.View;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.UUID;

final class SteveMode {
    static final String IN_BLOCK = "the marine stands inside a block";
    private static ResourceKey<Level> anchorLevel;
    private static int clearedEpoch = Integer.MIN_VALUE;
    private static double holdX, holdY, holdZ;
    private static boolean holding;
    private static boolean menuHold;
    private static boolean overlay;
    private static boolean relightTold;
    private static final Matrix4f MAP_TO_WORLD = new Matrix4f().set(FreeCamera.mapToWorld());
    // called on the server thread; the engine is the client thread's
    private static final SteveVitals.Doom MEND = (epoch, kind, amount) -> Minecraft.getInstance().execute(() -> {
        final WoofEngine eng = Woof.engine();
        if (eng != null && eng.running()) {
            eng.nativeApi().postHostMend(epoch, kind, amount);
        }
    });

    static String enter(WoofEngine engine) {
        final LocalPlayer p = Minecraft.getInstance().player;
        final Snapshot snap = engine.snapshot();
        final String why = refusal(engine, snap);
        if (why != null) {
            return why;
        }
        final int marine = snap.playerMobj(snap.displayPlayer);
        if (Steve.anchor() == null || Steve.anchorEpoch() != snap.epoch) {
            pin(p, snap);
        }
        SteveMove.toMarine(Minecraft.getInstance(), p, Steve.anchor(), snap, marine);
        p.setYRot((float) (-Lerp.angleToDegrees(snap.mobjAngle(marine)) - 90.0));
        SteveMove.resync(engine, snap);
        Steve.on(true);
        engine.nativeApi().postHostButtons(0);
        engine.setHostDrive(true);
        if (!engine.ownView()) {
            engine.setOwnView(true, Woof.sentinel());
        }
        engine.setDisplayHz(0);
        engine.setBareBase(SteveHud.BARE);
        engine.setMarkOldView(true);
        if (snap.automapActive) {
            engine.nativeApi().postKey(9, true, 9);
            engine.nativeApi().postKey(9, false, 0);
        }
        return null;
    }

    static String refusal(WoofEngine engine) {
        return refusal(engine, engine.snapshot());
    }

    private static String refusal(WoofEngine engine, Snapshot snap) {
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || snap == null || snap.gamestate != Snapshot.GS_LEVEL) {
            return "no level is running";
        }
        if (snap.demoRecording && engine.nativeApi().get(WoofNative.REPLAY_RECORDING) == 0) {
            return "the marine is recording a demo";
        }
        if (snap.demoPlayback) {
            return "a demo is playing";
        }
        if (mc.getSingleplayerServer() == null) {
            return "single player only for now";
        }
        final int marine = snap.playerMobj(snap.displayPlayer);
        if (marine < 0 || marine >= snap.numMobjs) {
            return "no marine to stand by";
        }
        final WorldPass pass = Woof.worldPass();
        if (pass != null && pass.failure() != null) {
            return "the world pass failed (" + pass.failure() + ")";
        }
        final LocalPlayer p = mc.player;
        final boolean pinned = Steve.anchor() != null && Steve.anchorEpoch() == snap.epoch;
        final double x = pinned ? Steve.anchor().worldX(snap.mobjX(marine) / 65536.0) : p.getX();
        final double y = pinned ? Steve.anchor().worldY(snap.mobjZ(marine) / 65536.0) : p.getY();
        final double z = pinned ? Steve.anchor().worldZ(snap.mobjY(marine) / 65536.0) : p.getZ();
        if (mc.level != null && InBlock.inside(mc.level, p, p.getDimensions(Pose.STANDING), x, y, z)) {
            return IN_BLOCK;
        }
        return null;
    }

    private static void pin(LocalPlayer p, Snapshot snap) {
        final int marine = snap.playerMobj(snap.displayPlayer);
        if (marine < 0 || marine >= snap.numMobjs) {
            return;
        }
        Steve.pin(FreeCamera.anchorFor(snap), snap.epoch);
        anchorLevel = p.level().dimension();
        SteveMove.pin(Steve.anchor(), snap);
        if (Steve.on()) {
            SteveMove.toMarine(Minecraft.getInstance(), p, Steve.anchor(), snap, marine);
        }
        SceneBuilder.hideViewer = true;
    }

    static void leave() {
        Steve.on(false);
        final WoofEngine e = Woof.engine();
        if (e != null) {
            e.setHostDrive(false);
            e.setBareBase(0);
            if (!(Minecraft.getInstance().gui.screen() instanceof DoomScreen)) {
                e.setDisplayHz(0);
                e.setMarkOldView(false);
            }
        }
    }

    static void forget() {
        leave();
        Steve.unpin();
        anchorLevel = null;
        holding = false;
        SteveMove.reset();
        SceneBuilder.hideViewer = false;
    }

    static void levelBlocks(Minecraft mc) {
        final Snapshot snap = runningSnapshot();
        if (snap != null && snap.gamestate == Snapshot.GS_LEVEL && !snap.demoPlayback && snap.epoch != clearedEpoch && LevelWorld.is(mc.level)) {
            clearedEpoch = snap.epoch;
            Voidworld.clearLevel(mc);
        }
    }

    private static Snapshot runningSnapshot() {
        final WoofEngine engine = Woof.engine();
        return engine == null || !engine.running() ? null : engine.snapshot();
    }

    static void newEngine() {
        clearedEpoch = Integer.MIN_VALUE;
    }

    static void pinForMarine(Minecraft mc) {
        final LocalPlayer p = mc.player;
        if (Steve.anchor() != null || !MarineView.enabled || !(mc.gui.screen() instanceof DoomScreen) || p == null || !p.isAlive()
            || mc.getSingleplayerServer() == null || !LevelWorld.is(mc.level)) {
            return;
        }
        final Snapshot snap = runningSnapshot();
        if (snap == null || snap.gamestate != Snapshot.GS_LEVEL || snap.demoPlayback) {
            return;
        }
        pin(p, snap);
    }

    static void inWorld(LevelTerrainRenderContext ctx) {
        if (Steve.anchor() == null || overlay) {
            return;
        }
        final WoofEngine engine = Woof.engine();
        final WorldPass pass = Woof.worldPass();
        final Minecraft mc = Minecraft.getInstance();
        if (engine == null || pass == null || !engine.running() || mc.gui.screen() instanceof DoomScreen) {
            return;
        }
        if (pass.failure() != null) {
            passFailed(pass);
            return;
        }
        final WoofEngine.Pin pin = SteveMove.takeFramePin();
        final Snapshot snap = pin != null ? pin.snap() : engine.snapshot();
        final CameraRenderState cam = ctx.levelState().cameraRenderState;
        if (snap == null || snap.projection <= 0 || cam == null || cam.pos == null || cam.projectionMatrix == null
            || cam.viewRotationMatrix == null) {
            return;
        }
        final RenderTarget main = ctx.gameRenderer().mainRenderTarget();
        final int levelH = snap.videoHeight > 0 && snap.videoHeight < main.height ? snap.videoHeight : main.height;
        final int levelW = levelH == main.height ? main.width : Math.max(1, (int) Math.round(main.width * (double) levelH / main.height));
        final double vfov = Math.toDegrees(2 * Math.atan(1 / Math.max(1e-3, Math.abs(cam.projectionMatrix.m11()))));
        final View view = FreeCamera.view(Steve.anchor(), cam.pos.x, cam.pos.y, cam.pos.z, cam.yRot, cam.xRot, vfov, levelW, levelH,
            snap.projection / 65536.0);
        final Matrix4f clip = new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix).mul(MAP_TO_WORLD);
        final boolean drawn = pass.renderInWorld(view, clip, main.getColorTextureView(), main.getDepthTextureView(), main.width, main.height,
            levelW, levelH, LevelWorld.is(mc.level), pin, false);
        engine.levelShown(mc.getFrameTimeNs(), drawn ? snap.videoHeight : 0);
        if (!drawn && pass.inWorldFailure() != null) {
            overlay = true;
            Latte.chat("drawing inside the world failed (" + pass.inWorldFailure() + "); the level is drawn over the world instead");
        }
    }

    static void relight(boolean hand) {
        final WorldPass pass = Woof.worldPass();
        if (pass == null) {
            return;
        }
        pass.relight(Minecraft.getInstance().gameRenderer.mainRenderTarget(), hand);
        if (pass.relightFailure() != null && !relightTold) {
            relightTold = true;
            Latte.chat("Minecraft's things in DOOM's light failed (" + pass.relightFailure() + "); they keep Minecraft's own light");
        }
    }

    static void draw(GuiGraphicsExtractor g) {
        final WoofEngine engine = Woof.engine();
        final WorldPass pass = Woof.worldPass();
        final Minecraft mc = Minecraft.getInstance();
        if (Steve.anchor() == null || !overlay || engine == null || pass == null || !engine.running() || mc.gui.screen() instanceof DoomScreen) {
            return;
        }
        final Snapshot snap = engine.snapshot();
        if (snap == null || snap.projection <= 0) {
            return;
        }
        final Camera cam = mc.gameRenderer.mainCamera();
        final Vec3 eye = cam.position();
        final int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        final View view = FreeCamera.view(Steve.anchor(), eye.x, eye.y, eye.z, cam.yRot(), cam.xRot(), cam.getFov(), width, height,
            snap.projection / 65536.0);
        if (pass.renderFree(width, height, view)) {
            g.blit(pass.stevePicture(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), 0, 0,
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), 0.0f, 1.0f, 0.0f, 1.0f);
        } else if (pass.failure() != null) {
            passFailed(pass);
        }
    }

    private static void passFailed(WorldPass pass) {
        forget();
        Latte.chat("the world pass failed (" + pass.failure() + "); Steve mode is off");
    }

    static void tick(Minecraft mc, SteveMove.LocalPlayerKeys keys) {
        if (Steve.anchor() == null) {
            return;
        }
        final WoofEngine engine = Woof.engine();
        final LocalPlayer p = mc.player;
        if (engine == null || !engine.running() || p == null || mc.level == null || !mc.level.dimension().equals(anchorLevel)) {
            forget();
            return;
        }
        if (!p.isAlive()) {
            leave();
            return;
        }
        final Snapshot snap = engine.snapshot();
        if (snap == null) {
            return;
        }
        SteveRun.tick(mc, engine, snap);
        final boolean menu = Steve.on() && snap.menuActive;
        if (menu || snap.gamestate != Snapshot.GS_LEVEL || snap.demoPlayback || engine.scene() == null
            || engine.scene().level().epoch != snap.epoch) {
            if (!holding) {
                holding = true;
                menuHold = menu && snap.gamestate == Snapshot.GS_LEVEL && !snap.demoPlayback;
                if (snap.gamestate != Snapshot.GS_LEVEL) {
                    Voidworld.clearLevel(mc);
                }
                holdX = p.getX();
                holdY = p.getY();
                holdZ = p.getZ();
            } else if (menuHold && (snap.gamestate != Snapshot.GS_LEVEL || snap.demoPlayback)) {
                menuHold = false;
                Voidworld.clearLevel(mc);
            }
            p.setPos(holdX, holdY, holdZ);
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            SteveMove.postButtons(menu ? new SteveMove.LocalPlayerKeys(false, false) : keys, snap.gamestate != Snapshot.GS_LEVEL);
            if (snap.gamestate == Snapshot.GS_LEVEL && !snap.demoPlayback) {
                vitals(mc, snap);
            }
            return;
        }
        holding = false;
        if (snap.epoch != Steve.anchorEpoch()) {
            pin(p, snap);
        }
        SteveMove.tick(mc, keys);
        guard(p, engine);
        vitals(mc, snap);
        SteveMine.tick(mc, engine);
        spoils(mc, engine);
    }

    private static void guard(LocalPlayer p, WoofEngine eng) {
        final int[] g = SteveGuard.guard(p);
        eng.nativeApi().postHostGuard(g[0], g[1], g[2], g[3], g[4], g[5], g[6]);
        eng.nativeApi().postHostLimits(p.getAttachedOrElse(SteveGuard.VITALITY, 0), p.getAttachedOrElse(SteveGuard.PLATING, 0));
    }

    private static void vitals(Minecraft mc, Snapshot snap) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (!Steve.on() || server == null || mc.player == null) {
            return;
        }
        final UUID id = mc.player.getUUID();
        final int epoch = snap.epoch, health = SteveMove.dead(snap) ? 0 : snap.playerHealth(snap.displayPlayer);
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null && sp.level().dimension().equals(LevelWorld.KEY)) {
                SteveVitals.mirror(sp, epoch, health, MEND);
            }
        });
    }

    private static void spoils(Minecraft mc, WoofEngine eng) {
        final int[] ev = eng.takeHostEvents();
        final IntegratedServer server = mc.getSingleplayerServer();
        if (ev.length == 0 || server == null || mc.player == null) {
            return;
        }
        voices(mc, ev, mc.player.getX(), mc.player.getY(), mc.player.getZ());
        final UUID id = mc.player.getUUID();
        for (int i = 0; i + WoofNative.HOST_EVENT_INTS <= ev.length; i += WoofNative.HOST_EVENT_INTS) {
            final int kind = ev[i], v = ev[i + 1], w = ev[i + 2];
            final double x = Steve.anchor().worldX(ev[i + 3] / 65536.0), y = Steve.anchor().worldY(ev[i + 5] / 65536.0);
            final double z = Steve.anchor().worldZ(ev[i + 4] / 65536.0);
            server.execute(() -> {
                final ServerPlayer sp = server.getPlayerList().getPlayer(id);
                if (sp == null || !sp.level().dimension().equals(LevelWorld.KEY)) {
                    return;
                }
                switch (kind) {
                    case WoofNative.HOST_EVENT_PICKUP -> SteveSpoils.salvage(sp, v, (w & 1) != 0, (w & 2) != 0, x, y, z);
                    case WoofNative.HOST_EVENT_KILL -> SteveSpoils.killed(sp, v, w, x, y, z);
                    case WoofNative.HOST_EVENT_BLOCKED -> SteveSpoils.blocked(sp, v);
                    case WoofNative.HOST_EVENT_STRUCK -> SteveGuard.wear(sp, v, w);
                    case WoofNative.HOST_EVENT_FELLED -> SteveSpoils.felled(sp, v, x, y, z);
                    default -> {
                    }
                }
            });
        }
    }

    static void voices(Minecraft mc, int[] ev, double x, double y, double z) {
        if (mc.level == null) {
            return;
        }
        for (int i = 0; i + WoofNative.HOST_EVENT_INTS <= ev.length; i += WoofNative.HOST_EVENT_INTS) {
            final boolean died = ev[i] == WoofNative.HOST_EVENT_DIED;
            if (ev[i] == WoofNative.HOST_EVENT_HURT || died) {
                final float pitch = (mc.level.getRandom().nextFloat() - mc.level.getRandom().nextFloat()) * 0.2f + 1.0f;
                mc.level.playLocalSound(x, y, z, died ? SoundEvents.PLAYER_DEATH : SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 1.0f,
                    pitch, false);
            }
        }
    }

    private SteveMode() {
    }
}
