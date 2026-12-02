package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofNative;

import java.util.Arrays;

public final class SteveClip {
    public interface Clipper {
        int[] clip(int x, int y, int z, int dx, int dy);
    }

    public record Result(double carryX, double carryY, double carryZ, double dx, double dy, double dz, double floor, int flags, int x,
                         int y, int[] sectors, boolean onFloor, boolean flying, boolean puppet, double alongX, double alongZ) {
        public SteveRide.Rec rec(int stamp) {
            return new SteveRide.Rec(stamp, x, y, fixed(floor), sectors, onFloor, flying);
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

    public static double flightZ(int[] answer, SteveRide.Rec last) {
        if (answer == null) {
            return Double.NaN;
        }
        final boolean flying = (answer[WoofNative.HOST_FLAGS] & WoofNative.HOST_FLYING) != 0;
        return flying || last != null && last.flying() ? answer[WoofNative.HOST_Z] / 65536.0 : Double.NaN;
    }

    public static Result clip(FreeCamera.Anchor a, double px, double py, double pz, double dx, double dy, double dz, Clipper clipper,
                              SteveRide.Rec last, Snapshot snap, int pushX, int pushY, double flightZ) {
        final boolean flying = !Double.isNaN(flightZ);
        final int x = fixed(a.mapX(px)), y = fixed(a.mapY(pz));
        double up = 0;
        if (!flying && last != null && last.onFloor() && last.x() == x && last.y() == y) {
            final int[] here = clipper.clip(x, y, fixed(a.mapZ(py)), 0, 0);
            if (here == null) {
                return null;
            }
            up = (here[WoofNative.CLIP_FLOORZ] - last.floor()) / 65536.0;
        }
        final double start = flying ? flightZ : a.mapZ(py) + up;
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
        if (flying) {
            // dy unchanged: Entity.move reads any other dy as a landing or a ceiling
            final double cy = a.worldY(flightZ) - dy;
            return new Result(cx - px, cy - py, cz - pz, a.worldX(c[WoofNative.CLIP_X] / 65536.0) - cx, dy,
                a.worldZ(c[WoofNative.CLIP_Y] / 65536.0) - cz, floor, c[WoofNative.CLIP_FLAGS], c[WoofNative.CLIP_X], c[WoofNative.CLIP_Y],
                sectors(c, snap), flightZ <= floor, flightZ > floor, false, ax, az);
        }
        final double cy = up == 0 ? py : a.worldY(start);
        return new Result(cx - px, cy - py, cz - pz, a.worldX(c[WoofNative.CLIP_X] / 65536.0) - cx, stopped ? a.worldY(feet) - cy : dy,
            a.worldZ(c[WoofNative.CLIP_Y] / 65536.0) - cz, floor, c[WoofNative.CLIP_FLAGS], c[WoofNative.CLIP_X], c[WoofNative.CLIP_Y],
            sectors(c, snap), feet <= floor, false, false, ax, az);
    }

    public static boolean drives(int[] answer, Snapshot snap) {
        return answer == null || snap == null
            || answer[WoofNative.HOST_REACTION] == 0 && answer[WoofNative.HOST_GAMETIC] + 1 >= snap.gametic;
    }

    public static Result move(FreeCamera.Anchor a, double px, double py, double pz, double dx, double dy, double dz, Clipper clipper,
                              Snapshot snap, int[] push, int[] answer, SteveRide.Rec last, boolean wasPuppet, int[] marine) {
        if (!drives(answer, snap)) {
            final int m = snap.playerMobj(snap.displayPlayer);
            if (marine != null) {
                return puppet(a, px, py, pz, dy, clipper, marine[0], marine[1], marine[2], snap, true);
            }
            if (m >= 0 && m < snap.numMobjs) {
                return puppet(a, px, py, pz, dy, clipper, snap.mobjX(m), snap.mobjY(m), snap.mobjZ(m), snap, true);
            }
        }
        if (wasPuppet && answer != null) {
            return puppet(a, px, py, pz, dy, clipper, answer[WoofNative.HOST_X], answer[WoofNative.HOST_Y], answer[WoofNative.HOST_Z], snap,
                false);
        }
        return clip(a, px, py, pz, dx, dy, dz, clipper, last, snap, push[0], push[1], flightZ(answer, last));
    }

    public static Result puppet(FreeCamera.Anchor a, double px, double py, double pz, double dy, Clipper clipper, int x, int y, int z,
                                Snapshot snap, boolean still) {
        final int[] c = clipper.clip(x, y, z, 0, 0);
        if (c == null) {
            return null;
        }
        final double floor = c[WoofNative.CLIP_FLOORZ] / 65536.0, mz = z / 65536.0;
        final double tx = a.worldX(x / 65536.0), ty = a.worldY(mz), tz = a.worldZ(y / 65536.0);
        final boolean standing = mz <= floor;
        final double cy = standing ? ty : ty - dy;
        final double dyOut = standing ? 0 : dy;
        return new Result(tx - px, cy - py, tz - pz, 0, dyOut, 0, floor, 0, x, y, sectors(c, snap), standing, !standing, still, 0, 0);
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
