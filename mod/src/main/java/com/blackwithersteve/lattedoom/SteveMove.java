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
    // an engine tic longer than this skips the body's move for a tick
    private static final long BUSY_NANOS = 8_000_000L;
    private static final double SERVER_SNAP_BLOCKS = 8;

    private static volatile FreeCamera.Anchor pinned;
    private static int seq;
    private static double lastFloor = Double.NaN;
    private static final SteveRide RIDE = new SteveRide();
    private static volatile WoofEngine.Pin framePin;
    private static Entity rideWho;
    private static int rideTick;
    private static double rideOld, rideNew;
    private static WoofEngine appliedEngine, held;
    private static int appliedGen, skipBefore;
    private static Entity slideFor, clipped;
    private static double slideX, slideZ;
    private static Vec3 slideDoom, slideOut;
    private static boolean stood, aside;
    private static Vec3 kept = Vec3.ZERO;
    private static double fell, kick;

    static void pin(FreeCamera.Anchor anchor, Snapshot snap) {
        pinned = anchor;
        RIDE.clear();
        resync(Woof.engine(), snap);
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
        clipped = null;
        final WoofEngine eng = Woof.engine();
        if (eng == null || !eng.running()) {
            return delta;
        }
        final boolean steve = Steve.on();
        final SteveRide.Rec last = steve ? RIDE.last() : null;
        final double px = p.getX(), py = p.getY(), pz = p.getZ();
        final int applied = appliedGen, from = skipBefore;
        final boolean ours = eng == appliedEngine;
        final int[] kicked = new int[1];
        final SteveClip.Result r = eng.clipping((clipper, snap, push) -> {
            if (!steve) {
                return SteveClip.clip(a, px, py, pz, delta.x, delta.y, delta.z, clipper, null, snap, 0, 0);
            }
            final SeamShift.Plan pending = ours ? SeamShift.plan(eng.takeTeleports(applied), applied, from, Integer.MAX_VALUE) : null;
            final int[] carry = SeamShift.carryBack(push, pending);
            kicked[0] = carry[2];
            return SteveClip.clip(a, px, py, pz, delta.x, delta.y, delta.z, clipper, last, snap, carry[0], carry[1]);
        });
        if (r == null) {
            return delta;
        }
        lastFloor = r.floor();
        clipped = p;
        if (steve) {
            RIDE.add(r.rec(p.tickCount));
            RIDE.step(r.step());
            kick += kicked[0] / 65536.0;
            fell = Math.min(fell, delta.y);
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
        if (e == clipped) {
            clipped = null;
            aside = !Mth.equal(doom.x, out.x) || !Mth.equal(doom.z, out.z);
        }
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
        final WoofEngine eng = Woof.engine();
        // not clipping(): that takes the push meant for the move
        return eng != null && eng.running() && SteveClip.holds(a, p.getX(), p.getY(), p.getZ(), dx, dz, minHeight, eng::clip);
    }

    private static LocalPlayer pinnedPlayer(FreeCamera.Anchor a, Entity e) {
        return a != null && e instanceof LocalPlayer p && p == Minecraft.getInstance().player && LevelWorld.is(Minecraft.getInstance().level) ? p : null;
    }

    public static final int FREE = 0, STANDS = 1, HELD = 2;

    // HELD: the engine stays locked until traveled()
    public static int travels(Entity e) {
        if (!(e instanceof LocalPlayer) || !Steve.on()) {
            return FREE;
        }
        final WoofEngine eng = Woof.engine();
        if (pinnedPlayer(pinned, e) == null || eng == null || !eng.running()) {
            return FREE;
        }
        if (!eng.hold(BUSY_NANOS)) {
            stood = true;
            return STANDS;
        }
        final Snapshot s = eng.snapshot();
        if (s == null || s.gamestate != Snapshot.GS_LEVEL || s.epoch != Steve.anchorEpoch() || s.menuActive || s.demoPlayback
            || SteveClip.dooms(eng.hostResult(), Steve.anchorEpoch())) {
            eng.release();
            stood = true;
            return STANDS;
        }
        held = eng;
        return HELD;
    }

    public static void traveled() {
        final WoofEngine eng = held;
        held = null;
        if (eng != null) {
            eng.release();
        }
    }

    static void settle(LocalPlayer p) {
        if (stood) {
            stood = false;
            p.setDeltaMovement(kept);
        } else {
            kept = p.getDeltaMovement();
        }
    }

    public static double cameraFoot(Entity e, double pt, double from, double to) {
        rideWho = null;
        final WoofEngine eng = Woof.engine();
        if (pinned == null || eng == null || !eng.running()) {
            framePin = null;
            return Mth.lerp(pt, from, to);
        }
        final WoofEngine.Pin pin = eng.pin();
        framePin = pin;
        if (!Steve.on() || pin == null || e == null || e != Minecraft.getInstance().player) {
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
        final double foot = Mth.lerp(pt, from + ends[0], to + ends[1]) - RIDE.dip(pt);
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
        final WoofEngine eng = Woof.engine();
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
        if (!Steve.on()) {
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
        final boolean shifted = applyTeleports(p, a, eng, snap);
        final int[] r = eng.hostResult();
        final boolean dooms = SteveClip.dooms(r, Steve.anchorEpoch()) && r[WoofNative.HOST_TELEPORT_GEN] == appliedGen;
        if (dooms) {
            place(p, a, r[WoofNative.HOST_X] / 65536.0, r[WoofNative.HOST_Y] / 65536.0, r[WoofNative.HOST_Z] / 65536.0, false);
        } else if (kick != 0) {
            final Vec3 v = p.getDeltaMovement();
            final double up = SteveClip.kicked(kick);
            p.setDeltaMovement(v.x, up > 0 ? Math.max(v.y, up) : Math.min(v.y, up), v.z);
        }
        kick = 0;
        if (shifted || far(p, bx, by, bz)) {
            serverSnap(mc, p);
        }
        settle(p);
        RIDE.ease();
        final int buttons = BUTTONS.level(keys.fire(), keys.use());
        eng.nativeApi().postHostShield(p.isBlocking());
        if (dooms) {
            eng.nativeApi().postHostButtons(buttons);
            return;
        }
        final double feet = a.mapZ(p.getY());
        if (p.isSpectator()) {
            RIDE.clear();
        }
        eng.nativeApi().postHostSpot(++seq, SteveClip.fixed(a.mapX(p.getX())), SteveClip.fixed(a.mapY(p.getZ())), SteveClip.fixed(feet),
            SteveClip.fallen(fell), FreeCamera.angle(p.getYRot()), FreeCamera.pitch(p.getXRot()), buttons, appliedGen,
            Steve.anchorEpoch(), SteveClip.spot(p.isSpectator(), slowed(p), p.onGround(), aside, feet, lastFloor));
        fell = 0;
        aside = false;
    }

    // DOOM's friction acts on a floor only: any way Minecraft holds Steve up counts as one
    private static boolean slowed(LocalPlayer p) {
        return p.onGround() || p.getAbilities().flying || p.isFallFlying() || p.isInWater() || p.onClimbable() || p.isPassenger();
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
        final WoofEngine eng = Woof.engine();
        if (Steve.on() && eng != null && eng.running()) {
            eng.nativeApi().postHostButtons(screen ? BUTTONS.screen(keys.fire(), keys.use()) : BUTTONS.level(keys.fire(), keys.use()));
        }
    }

    static boolean dead(Snapshot s) {
        if (!Steve.on() || s == null || s.gamestate != Snapshot.GS_LEVEL) {
            return false;
        }
        final int m = s.playerMobj(s.displayPlayer);
        return m >= 0 && m < s.numMobjs && s.playerState(s.displayPlayer) == 1; // PST_DEAD
    }

    public static boolean deathHolds(Entity e) {
        final WoofEngine eng = Woof.engine();
        return e == Minecraft.getInstance().player && eng != null && eng.running() && dead(eng.snapshot());
    }

    static void toMarine(Minecraft mc, LocalPlayer p, FreeCamera.Anchor a, Snapshot snap, int marine) {
        place(p, a, snap.mobjX(marine) / 65536.0, snap.mobjY(marine) / 65536.0, snap.mobjZ(marine) / 65536.0, true);
        serverSnap(mc, p);
    }

    private static void place(LocalPlayer p, FreeCamera.Anchor a, double mapX, double mapY, double mapZ, boolean snap) {
        p.setPos(a.worldX(mapX), a.worldY(mapZ), a.worldZ(mapY));
        p.setDeltaMovement(Vec3.ZERO);
        kept = Vec3.ZERO;
        p.resetFallDistance();
        RIDE.clear();
        lastFloor = Double.NaN;
        if (snap) {
            p.setOldPosAndRot();
        }
    }

    static void reset() {
        Steve.on(false);
        BUTTONS.clear();
        pinned = null;
        lastFloor = Double.NaN;
        RIDE.clear();
        framePin = null;
        rideWho = null;
        appliedEngine = null;
        slideFor = clipped = null;
        stood = aside = false;
        held = null;
        kept = Vec3.ZERO;
        fell = kick = 0;
    }

    record LocalPlayerKeys(boolean fire, boolean use) {
    }

    private SteveMove() {
    }
}
