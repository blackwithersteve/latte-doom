package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class ReplayCamera {
    public static final double DISTANCE = 4, STEP = 1.0 / 16, MARGIN = 0.2, HEADROOM = 0.1;

    public static double[] look(double yaw, double pitch) {
        final double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new double[]{-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)};
    }

    public static boolean inside(LevelData level, Snapshot snap, FreeCamera.Anchor a, double x, double y, double z) {
        final double mz = a.mapZ(y), room = HEADROOM * FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH;
        for (int k = 0; k < 5; k++) {
            final double ox = k == 1 ? MARGIN : k == 2 ? -MARGIN : 0, oz = k == 3 ? MARGIN : k == 4 ? -MARGIN : 0;
            final int s = FreeCamera.sectorAt(level, a.mapX(x + ox), a.mapY(z + oz), true);
            if (s < 0 || s >= snap.numSectors || mz < snap.sectorFloor(s) / 65536.0 + room || mz > snap.sectorCeiling(s) / 65536.0 - room) {
                return false;
            }
        }
        return true;
    }

    public static double reach(LevelData level, Snapshot snap, FreeCamera.Anchor a, double ex, double ey, double ez, double[] dir, double most) {
        double ok = 0;
        for (double d = STEP; d <= most + 1e-9; d += STEP) {
            if (!inside(level, snap, a, ex + dir[0] * d, ey + dir[1] * d, ez + dir[2] * d)) {
                break;
            }
            ok = d;
        }
        return ok;
    }

    public static double[] fly(double x, double y, double z, double yaw, double forward, double strafe, double up, double blocks) {
        final double r = Math.toRadians(yaw), len = Math.sqrt(forward * forward + strafe * strafe);
        final double f = len > 1 ? forward / len : forward, s = len > 1 ? strafe / len : strafe;
        // Minecraft's yaw 0 looks south (+z), its right is west (-x)
        final double fx = -Math.sin(r), fz = Math.cos(r), rx = -Math.cos(r), rz = -Math.sin(r);
        return new double[]{x + (fx * f + rx * s) * blocks, y + up * blocks, z + (fz * f + rz * s) * blocks};
    }

    private ReplayCamera() {
    }
}
