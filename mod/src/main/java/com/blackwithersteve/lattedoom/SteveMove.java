package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Lerp;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.SeamShift;
import com.blackwithersteve.lattedoom.scene.SteveButtons;
import com.blackwithersteve.lattedoom.scene.SteveClip;
import com.blackwithersteve.lattedoom.scene.SteveRide;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class SteveMove {
    static volatile boolean steve;
    private static volatile FreeCamera.Anchor pinned;
    private static int seq;
    private static int handledTic = -1;
    private static double lastFloor = Double.NaN;
    private static final SteveRide RIDE = new SteveRide();
    private static volatile WoofEngine.Pin framePin;
    private static boolean puppetBefore;
    private static Entity rideWho;
    private static int rideTick;
    private static double rideOld, rideNew;
    private static WoofEngine appliedEngine;
    private static int appliedGen, skipBefore;
    private static final double SERVER_SNAP_BLOCKS = 8;
    private static Entity slideFor;
    private static double slideX, slideZ;
    private static Vec3 slideDoom, slideOut;

    static void pin(FreeCamera.Anchor anchor, Snapshot snap) {
        pinned = anchor;
        RIDE.clear();
        resync(LatteDoomClient.engine(), snap);
    }

    static void resync(WoofEngine eng, Snapshot snap) {
        appliedEngine = eng;
        appliedGen = eng == null ? 0 : eng.teleportFloor();
        skipBefore = snap == null ? 0 : snap.gametic;
    }

    public static Vec3 clip(Entity e, Vec3 delta) {
        final FreeCamera.Anchor a = pinned;
        final LocalPlayer p = pinnedPlayer(a, e);
        if (p == null) {
            return delta;
        }
        slideFor = null;
        final WoofEngine eng = LatteDoomClient.engine();
        if (eng == null || !eng.running()) {
            return delta;
        }
        final SteveRide.Rec last = steve ? RIDE.last() : null;
        final double px = p.getX(), py = p.getY(), pz = p.getZ();
        final boolean wasPuppet = puppetBefore;
        final int applied = appliedGen, from = skipBefore;
        final boolean ours = eng == appliedEngine;
        final SteveClip.Result r = eng.clipping((clipper, snap, push, answer) -> {
            if (!steve) {
                return SteveClip.clip(a, px, py, pz, delta.x, delta.y, delta.z, clipper, null, snap, 0, 0, Double.NaN);
            }
            final SeamShift.Plan pending = ours ? SeamShift.plan(eng.takeTeleports(applied), applied, from, Integer.MAX_VALUE) : null;
            return SteveClip.move(a, px, py, pz, delta.x, delta.y, delta.z, clipper, snap, SeamShift.carryBack(push, pending),
                SeamShift.answerBack(answer, pending), last, wasPuppet, SeamShift.marineBack(snap, pending));
        });
        if (r == null) {
            return delta;
        }
        lastFloor = r.floor();
        if (steve) {
            RIDE.add(r.rec(p.tickCount));
            puppetBefore = r.puppet();
        }
        if (r.carried()) {
            p.setPos(px + r.carryX(), py + r.carryY(), pz + r.carryZ());
        }
        if (r.slid()) {
            slideFor = p;
            slideX = r.alongX();
            slideZ = r.alongZ();
        }
        return new Vec3(r.dx(), r.dy(), r.dz());
    }

    public static Vec3 collided(Entity e, Vec3 doom, Vec3 out) {
        if (e == slideFor) {
            slideDoom = doom;
            slideOut = out;
        }
        return out;
    }

    public static void keepAlong(Entity e, Vec3 before, Vec3 collided) {
        if (e != slideFor || collided != slideOut) {
            return;
        }
        slideFor = null;
        final double[] k = SteveClip.keep(before.x, before.z, slideX, slideZ);
        final Vec3 now = e.getDeltaMovement();
        e.setDeltaMovement(Mth.equal(slideDoom.x, collided.x) ? k[0] : 0, now.y, Mth.equal(slideDoom.z, collided.z) ? k[1] : 0);
    }

    public static boolean ledgeHolds(Entity e, double dx, double dz, double minHeight) {
        final FreeCamera.Anchor a = pinned;
        final LocalPlayer p = pinnedPlayer(a, e);
        if (p == null) {
            return false;
        }
        final WoofEngine eng = LatteDoomClient.engine();
        // not clipping(): that consumes the push meant for the next move
        return eng != null && eng.running() && SteveClip.holds(a, p.getX(), p.getY(), p.getZ(), dx, dz, minHeight, eng::clip);
    }

    private static LocalPlayer pinnedPlayer(FreeCamera.Anchor a, Entity e) {
        return a != null && e instanceof LocalPlayer p && p == Minecraft.getInstance().player && Voidworld.inside(Minecraft.getInstance()) ? p : null;
    }

    public static double cameraFoot(Entity e, double pt, double from, double to) {
        rideWho = null;
        final WoofEngine eng = LatteDoomClient.engine();
        if (pinned == null || eng == null || !eng.running()) {
            framePin = null;
            return Mth.lerp(pt, from, to);
        }
        final WoofEngine.Pin pin = eng.pin();
        framePin = pin;
        if (!steve || pin == null || e == null || e != Minecraft.getInstance().player) {
            return Mth.lerp(pt, from, to);
        }
        if (dead(pin.snap())) {
            final Snapshot ds = pin.snap();
            final int shown = eng == appliedEngine ? SeamShift.dzShown(pending(eng, Integer.MAX_VALUE), ds.gametic) : 0;
            final int dz = (ds.leveltime > ds.oldleveltime
                ? Lerp.fixed(ds.playerViewZOld(ds.displayPlayer), ds.playerViewZ(ds.displayPlayer), pin.frac())
                : ds.playerViewZ(ds.displayPlayer)) - shown;
            return pinned.worldY(dz / 65536.0) - e.getEyeHeight();
        }
        final double[] ends = RIDE.ends(e.tickCount, pin.snap(), pin.frac());
        rideWho = e;
        rideTick = e.tickCount;
        rideOld = ends[0];
        rideNew = ends[1];
        final double foot = Mth.lerp(pt, from + ends[0], to + ends[1]);
        final double cap = RIDE.eyeCap(e.tickCount, pin.snap(), pin.frac());
        final FreeCamera.Anchor a = pinned;
        return Double.isNaN(cap) || a == null ? foot : Math.min(foot, a.worldY(cap) - e.getEyeHeight());
    }

    public static double modelOld(Entity e, double yOld) {
        return e == rideWho && e.tickCount == rideTick ? yOld + rideOld : yOld;
    }

    public static double modelNew(Entity e, double y) {
        return e == rideWho && e.tickCount == rideTick ? y + rideNew : y;
    }

    static WoofEngine.Pin takeFramePin() {
        final WoofEngine.Pin p = framePin;
        framePin = null;
        return p;
    }

    static void tick(Minecraft mc, LocalPlayerKeys keys) {
        final FreeCamera.Anchor a = pinned;
        final LocalPlayer p = mc.player;
        final WoofEngine eng = LatteDoomClient.engine();
        if (a == null || p == null || eng == null || !eng.running()) {
            return;
        }
        final Snapshot snap = eng.snapshot();
        if (snap == null || snap.gamestate != Snapshot.GS_LEVEL) {
            return;
        }
        if (eng != appliedEngine) {
            resync(eng, snap);
        }
        final int marine = snap.playerMobj(snap.displayPlayer);
        if (dead(snap)) {
            p.setYRot((float) (-(snap.mobjAngle(marine) & 0xFFFFFFFFL) * (360.0 / 4294967296.0) - 90.0));
            p.setXRot((float) FreeCamera.xRot(snap.playerPitch(snap.displayPlayer)));
        }
        final double bx = p.getX(), by = p.getY(), bz = p.getZ();
        if (!steve) {
            RIDE.clear();
            if (marine >= 0 && marine < snap.numMobjs) {
                final SeamShift.Plan plan = pending(eng, snap.gametic);
                final boolean jump = plan.lost() || plan.place() != null;
                if (!jump && !plan.shifts().isEmpty()) {
                    final SeamShift.Body b = body(p);
                    for (SeamShift t : plan.shifts()) {
                        t.shiftOld(a, b);
                    }
                    restoreOld(p, b);
                }
                place(p, a, snap.mobjX(marine) / 65536.0, snap.mobjY(marine) / 65536.0, snap.mobjZ(marine) / 65536.0, jump);
                if (plan.lost()) {
                    resync(eng, snap);
                } else {
                    appliedGen = plan.gen();
                }
                if (!plan.shifts().isEmpty() || far(p, bx, by, bz)) {
                    serverSnap(mc, p);
                }
            }
            return;
        }
        if (applyTeleports(p, a, eng, snap) || far(p, bx, by, bz)) {
            serverSnap(mc, p);
        }
        final int[] r = eng.hostResult();
        if (r != null && r[WoofNative.HOST_GAMETIC] > handledTic) {
            final int gen = r.length > WoofNative.HOST_TELEPORT_GEN ? r[WoofNative.HOST_TELEPORT_GEN] : appliedGen;
            if (gen <= appliedGen) {
                handledTic = r[WoofNative.HOST_GAMETIC];
                if ((r[WoofNative.HOST_FLAGS] & WoofNative.HOST_REFUSED) != 0 && gen == appliedGen) {
                    place(p, a, r[WoofNative.HOST_X] / 65536.0, r[WoofNative.HOST_Y] / 65536.0, r[WoofNative.HOST_Z] / 65536.0, false);
                }
            }
        }
        final double feet = a.mapZ(p.getY());
        final double floor = Double.isNaN(lastFloor) && marine >= 0 ? snap.mobjFloorZ(marine) / 65536.0 : lastFloor;
        final int angle = FreeCamera.angle(p.getYRot());
        final int pitch = FreeCamera.pitch(p.getXRot());
        final int buttons = BUTTONS.level(keys.fire(), keys.use());
        eng.nativeApi().postHostStanding(p.onGround());
        eng.nativeApi().postHostShield(p.isBlocking());
        eng.nativeApi().postHostSpot(++seq, SteveClip.fixed(a.mapX(p.getX())), SteveClip.fixed(a.mapY(p.getZ())),
            SteveClip.fixed(Math.max(0, feet - floor)), angle, pitch, buttons, appliedGen);
    }

    private static SeamShift.Plan pending(WoofEngine eng, int beforeTic) {
        return SeamShift.plan(eng.takeTeleports(appliedGen), appliedGen, skipBefore, beforeTic);
    }

    private static boolean applyTeleports(LocalPlayer p, FreeCamera.Anchor a, WoofEngine eng, Snapshot snap) {
        SeamShift.Plan plan = pending(eng, Integer.MAX_VALUE);
        if (!plan.moves()) {
            appliedGen = plan.gen();
            return false;
        }
        final SeamShift.Body b = body(p);
        if (plan.lost()) {
            final int m = snap.playerMobj(snap.displayPlayer);
            if (m < 0 || m >= snap.numMobjs) {
                return false;
            }
            SeamShift.place(a, b, RIDE, snap.mobjX(m), snap.mobjY(m), snap.mobjZ(m), snap.mobjAngle(m));
            resync(eng, snap);
            plan = pending(eng, Integer.MAX_VALUE);
        }
        boolean shifted = false;
        if (!plan.lost()) {
            SeamShift.apply(plan, a, b, RIDE, eng::clip, snap);
            appliedGen = plan.gen();
            shifted = !plan.shifts().isEmpty();
        }
        p.setPos(b.x, b.y, b.z);
        restoreOld(p, b);
        p.setDeltaMovement(b.vx, b.vy, b.vz);
        p.setYRot(b.yRot);
        p.yRotO = b.yRotO;
        p.yHeadRot = b.yHeadRot;
        p.yHeadRotO = b.yHeadRotO;
        p.yBodyRot = b.yBodyRot;
        p.yBodyRotO = b.yBodyRotO;
        p.yBob = b.yBob;
        p.yBobO = b.yBobO;
        p.xRotO = b.xRotO;
        lastFloor = b.lastFloor;
        if (b.placed) {
            p.resetFallDistance();
        }
        return shifted;
    }

    private static void restoreOld(LocalPlayer p, SeamShift.Body b) {
        p.xo = b.xo;
        p.yo = b.yo;
        p.zo = b.zo;
        p.xOld = b.xOld;
        p.yOld = b.yOld;
        p.zOld = b.zOld;
    }

    private static SeamShift.Body body(LocalPlayer p) {
        final SeamShift.Body b = new SeamShift.Body();
        b.x = p.getX();
        b.y = p.getY();
        b.z = p.getZ();
        b.xo = p.xo;
        b.yo = p.yo;
        b.zo = p.zo;
        b.xOld = p.xOld;
        b.yOld = p.yOld;
        b.zOld = p.zOld;
        final Vec3 v = p.getDeltaMovement();
        b.vx = v.x;
        b.vy = v.y;
        b.vz = v.z;
        b.yRot = p.getYRot();
        b.yRotO = p.yRotO;
        b.yHeadRot = p.yHeadRot;
        b.yHeadRotO = p.yHeadRotO;
        b.yBodyRot = p.yBodyRot;
        b.yBodyRotO = p.yBodyRotO;
        b.yBob = p.yBob;
        b.yBobO = p.yBobO;
        b.xRot = p.getXRot();
        b.xRotO = p.xRotO;
        b.lastFloor = lastFloor;
        return b;
    }

    private static boolean far(LocalPlayer p, double x, double y, double z) {
        final double dx = p.getX() - x, dy = p.getY() - y, dz = p.getZ() - z;
        return dx * dx + dy * dy + dz * dz > SERVER_SNAP_BLOCKS * SERVER_SNAP_BLOCKS;
    }

    private static void serverSnap(Minecraft mc, LocalPlayer p) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        final UUID id = p.getUUID();
        final double x = p.getX(), y = p.getY(), z = p.getZ();
        final float yaw = p.getYRot(), pitch = p.getXRot();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null && sp.connection != null) {
                sp.absSnapTo(x, y, z, yaw, pitch);
                sp.connection.resetPosition();
            }
        });
    }

    private static final SteveButtons BUTTONS = new SteveButtons();

    static void postButtons(LocalPlayerKeys keys, boolean screen) {
        final WoofEngine eng = LatteDoomClient.engine();
        if (steve && eng != null && eng.running()) {
            eng.nativeApi().postHostButtons(screen ? BUTTONS.screen(keys.fire(), keys.use()) : BUTTONS.level(keys.fire(), keys.use()));
        }
    }

    static boolean dead(Snapshot s) {
        if (!steve || s == null || s.gamestate != Snapshot.GS_LEVEL) {
            return false;
        }
        final int m = s.playerMobj(s.displayPlayer);
        return m >= 0 && m < s.numMobjs && s.playerState(s.displayPlayer) == 1; // PST_DEAD
    }

    public static boolean deathHolds(Entity e) {
        final WoofEngine eng = LatteDoomClient.engine();
        return e == Minecraft.getInstance().player && eng != null && eng.running() && dead(eng.snapshot());
    }

    static void toMarine(Minecraft mc, LocalPlayer p, FreeCamera.Anchor a, Snapshot snap, int marine) {
        place(p, a, snap.mobjX(marine) / 65536.0, snap.mobjY(marine) / 65536.0, snap.mobjZ(marine) / 65536.0, true);
        serverSnap(mc, p);
    }

    private static void place(LocalPlayer p, FreeCamera.Anchor a, double mapX, double mapY, double mapZ, boolean snap) {
        p.setPos(a.worldX(mapX), a.worldY(mapZ), a.worldZ(mapY));
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        RIDE.clear();
        if (snap) {
            p.setOldPosAndRot();
        }
    }

    static void reset() {
        steve = false;
        BUTTONS.clear();
        pinned = null;
        handledTic = -1;
        lastFloor = Double.NaN;
        RIDE.clear();
        framePin = null;
        rideWho = null;
        puppetBefore = false;
        appliedEngine = null;
        slideFor = null;
    }

    record LocalPlayerKeys(boolean fire, boolean use) {
    }

    private SteveMove() {
    }
}
