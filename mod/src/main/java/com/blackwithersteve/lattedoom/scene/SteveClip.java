package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofNative;

import java.util.Arrays;

public final class SteveClip {
    public interface Clipper {
        int[] clip(int x, int y, int z, int dx, int dy);
    }

    // carry: the ride and DOOM's push, before the move; step: map units a higher floor lifted the feet
    public record Result(double carryX, double carryY, double carryZ, double dx, double dy, double dz, double floor, int flags, int x,
                         int y, int[] sectors, boolean onFloor, double step, double alongX, double alongZ) {
        public SteveRide.Rec rec(int stamp) {
            return new SteveRide.Rec(stamp, x, y, fixed(floor), sectors, onFloor);
        }

        public boolean carried() {
            return carryX != 0 || carryY != 0 || carryZ != 0;
        }

        public boolean slid() {
            return alongX != 0 || alongZ != 0;
        }
    }

    public static double[] keep(double vx, double vz, double alongX, double alongZ) {
        final double k = vx * alongX + vz * alongZ;
        return new double[] {alongX * k, alongZ * k};
    }

    public static Result clip(FreeCamera.Anchor a, double px, double py, double pz, double dx, double dy, double dz, Clipper clipper,
                              SteveRide.Rec last, Snapshot snap, int pushX, int pushY) {
        final int x = fixed(a.mapX(px)), y = fixed(a.mapY(pz));
        double up = 0;
        if (last != null && last.onFloor() && last.x() == x && last.y() == y) {
            final int[] here = clipper.clip(x, y, fixed(a.mapZ(py)), 0, 0);
            if (here == null) {
                return null;
            }
            up = (here[WoofNative.CLIP_FLOORZ] - last.floor()) / 65536.0;
        }
        final double start = a.mapZ(py) + up;
        int sx = x, sy = y;
        if (pushX != 0 || pushY != 0) {
            final int[] p = clipper.clip(x, y, fixed(start), pushX, pushY);
            if (p == null) {
                return null;
            }
            final boolean free = (p[WoofNative.CLIP_FLAGS] & WoofNative.CLIP_BLOCKED) == 0;
            sx = free ? x + pushX : p[WoofNative.CLIP_X];
            sy = free ? y + pushY : p[WoofNative.CLIP_Y];
        }
        final int mx = fixed(dx * FreeCamera.UNITS_PER_BLOCK), my = fixed(-dz * FreeCamera.UNITS_PER_BLOCK);
        final int[] c = clipper.clip(sx, sy, fixed(start), mx, my);
        if (c == null) {
            return null;
        }
        final double floor = c[WoofNative.CLIP_FLOORZ] / 65536.0, ceiling = c[WoofNative.CLIP_CEILINGZ] / 65536.0;
        final double height = c[WoofNative.CLIP_HEIGHT] / 65536.0;
        final double lx = c.length > WoofNative.CLIP_LINEDY ? c[WoofNative.CLIP_LINEDX] : 0;
        final double lz = c.length > WoofNative.CLIP_LINEDY ? -c[WoofNative.CLIP_LINEDY] : 0, len = Math.hypot(lx, lz);
        final double ax = len > 0 ? lx / len : 0, az = len > 0 ? lz / len : 0;
        double feet = start + dy * FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH;
        boolean stopped = false;
        if (feet < floor) {
            feet = floor;
            stopped = true;
        }
        if (feet + height > ceiling) {
            feet = Math.max(floor, ceiling - height);
            stopped = true;
        }
        final double cx = sx == x ? px : a.worldX(sx / 65536.0), cz = sy == y ? pz : a.worldZ(sy / 65536.0);
        final double cy = up == 0 ? py : a.worldY(start);
        // dy as given: Entity.move reads any other dy as a landing or a ceiling
        return new Result(cx - px, cy - py, cz - pz, a.worldX(c[WoofNative.CLIP_X] / 65536.0) - cx, stopped ? a.worldY(feet) - cy : dy,
            a.worldZ(c[WoofNative.CLIP_Y] / 65536.0) - cz, floor, c[WoofNative.CLIP_FLAGS], c[WoofNative.CLIP_X], c[WoofNative.CLIP_Y],
            sectors(c, snap), feet <= floor, feet <= floor && floor > start ? floor - start : 0, ax, az);
    }

    static int[] sectors(int[] c, Snapshot snap) {
        if (snap == null || c.length <= WoofNative.CLIP_SECTORS || c[WoofNative.CLIP_SECTORS] <= 0
            || c.length < WoofNative.CLIP_SECTOR0 + c[WoofNative.CLIP_SECTORS]) {
            return null;
        }
        final int[] s = Arrays.copyOfRange(c, WoofNative.CLIP_SECTOR0, WoofNative.CLIP_SECTOR0 + c[WoofNative.CLIP_SECTORS]);
        int best = Integer.MIN_VALUE;
        for (int i : s) {
            if (i < 0 || i >= snap.numSectors) {
                return null;
            }
            best = Math.max(best, snap.sectorFloor(i));
        }
        return best == c[WoofNative.CLIP_FLOORZ] ? s : null;
    }

    public static final double TICS = 35.0 / 20.0; // engine tics a client tick
    public static final double UP = FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH; // map units a block of height
    private static final double KICK_MOST = 32;

    // DOOM's own tic: a teleporter's freeze or a death
    public static boolean dooms(int[] answer, int epoch) {
        return answer != null && answer.length > WoofNative.HOST_TELEPORT_GEN && answer[WoofNative.HOST_LEVEL] == epoch
            && ((answer[WoofNative.HOST_FLAGS] & WoofNative.HOST_LATCHED) == 0 || answer[WoofNative.HOST_REACTION] != 0);
    }

    // aside: Minecraft's blocks changed the move, so the floor under Steve is not the clip's
    public static int spot(boolean ghost, boolean slowed, boolean onGround, boolean aside, double feet, double floor) {
        if (ghost) {
            return WoofNative.SPOT_GHOST;
        }
        final boolean onFloor = onGround && !aside && !Double.isNaN(floor) && fixed(feet) <= fixed(floor);
        return (slowed ? WoofNative.SPOT_STANDING : 0) | (onFloor ? WoofNative.SPOT_FLOOR : 0);
    }

    // blocks a tick to map units an engine tic
    public static int fallen(double dy) {
        return fixed(Math.min(0, dy) * UP / TICS);
    }

    // the one Minecraft push that rises as high as DOOM's momz would
    public static double kicked(double kick) {
        final double momz = Math.max(-KICK_MOST, Math.min(KICK_MOST, kick));
        if (momz <= 0) {
            return momz * TICS / UP;
        }
        final double apex = momz * (momz + 1) / 2 / UP;
        double lo = 0, hi = 8;
        for (int i = 0; i < 32; i++) {
            final double mid = (lo + hi) / 2;
            double y = 0;
            // LivingEntity.travel: the move, then gravity and the air
            for (double v = mid; v > 0; v = (v - 0.08) * 0.98) {
                y += v;
            }
            if (y < apex) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return hi;
    }

    public static boolean holds(FreeCamera.Anchor a, double px, double feetY, double pz, double dx, double dz, double minHeight,
                                Clipper clipper) {
        final int[] c = clipper.clip(fixed(a.mapX(px)), fixed(a.mapY(pz)), fixed(a.mapZ(feetY)), fixed(dx * FreeCamera.UNITS_PER_BLOCK),
            fixed(-dz * FreeCamera.UNITS_PER_BLOCK));
        return c != null && c[WoofNative.CLIP_FLOORZ] >= fixed(a.mapZ(feetY - minHeight));
    }

    public static int fixed(double mapUnits) {
        return (int) Math.round(mapUnits * 65536);
    }

    private SteveClip() {
    }
}
