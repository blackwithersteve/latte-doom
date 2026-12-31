package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class FreeCamera {
    public static final double UNITS_PER_BLOCK = 32, STRETCH = 1.2;
    public static final double HEIGHT_ZERO = 64, WORLD_BOTTOM = -60, WORLD_TOP = 316;

    public record Anchor(double ax, double ay, double az, double x0, double y0, double z0) {
        public double mapX(double worldX) {
            return x0 + (worldX - ax) * UNITS_PER_BLOCK;
        }

        public double mapY(double worldZ) {
            return y0 - (worldZ - az) * UNITS_PER_BLOCK;
        }

        public double mapZ(double worldY) {
            return z0 + (worldY - ay) * UNITS_PER_BLOCK / STRETCH;
        }

        public double worldY(double mapZ) {
            return ay + (mapZ - z0) * STRETCH / UNITS_PER_BLOCK;
        }

        public double worldX(double mapX) {
            return ax + (mapX - x0) / UNITS_PER_BLOCK;
        }

        public double worldZ(double mapY) {
            return az - (mapY - y0) / UNITS_PER_BLOCK;
        }
    }

    // where this player's game lies in the level world: 0 alone
    public static volatile double placeX;

    public static Anchor anchorFor(Snapshot snap) {
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (int s = 0; s < snap.numSectors; s++) {
            low = Math.min(low, snap.sectorFloor(s) / 65536.0);
            high = Math.max(high, snap.sectorCeiling(s) / 65536.0);
        }
        double y = HEIGHT_ZERO;
        if (snap.numSectors > 0) {
            final double lo = HEIGHT_ZERO + low * STRETCH / UNITS_PER_BLOCK, hi = HEIGHT_ZERO + high * STRETCH / UNITS_PER_BLOCK;
            if (lo < WORLD_BOTTOM) {
                y += Math.ceil(WORLD_BOTTOM - lo);
            } else if (hi > WORLD_TOP) {
                y -= Math.min(Math.ceil(hi - WORLD_TOP), Math.floor(lo - WORLD_BOTTOM));
            }
        }
        return new Anchor(placeX, y, 0, 0, 0, 0);
    }

    public static int angle(double yawDegrees) {
        return (int) Math.round((-yawDegrees - 90.0) * (4294967296.0 / 360.0));
    }

    public static double xRot(int pitch) {
        return -Math.toDegrees(View.tilt(pitch, STRETCH));
    }

    public static int pitch(double xRotDegrees) {
        return (int) Math.round(Math.atan(Math.tan(Math.toRadians(-xRotDegrees)) / STRETCH) * (2147483648.0 / Math.PI));
    }

    public static View view(Anchor a, double eyeX, double eyeY, double eyeZ, double yaw, double pitch, double vfovDegrees, int width,
                            int height, double skyFocal) {
        final double focal = height / 2.0 / Math.tan(Math.toRadians(Math.max(1, Math.min(170, vfovDegrees))) / 2);
        return View.free(a.mapX(eyeX), a.mapY(eyeZ), a.mapZ(eyeY), angle(yaw), Math.toRadians(-pitch), width, height, focal, STRETCH,
            skyFocal);
    }

    public static float[] mapToWorld() {
        final float across = (float) (1 / UNITS_PER_BLOCK), up = (float) (STRETCH / UNITS_PER_BLOCK);
        return new float[]{
            across, 0, 0, 0,
            0, 0, -across, 0,
            0, up, 0, 0,
            0, 0, 0, 1};
    }

    public static int sectorAt(LevelData level, double x, double y, boolean inside) {
        int n = level.numNodes == 0 ? LevelData.SUBSECTOR_FLAG : level.numNodes - 1;
        while ((n & LevelData.SUBSECTOR_FLAG) == 0) {
            final double nx = level.nodeX(n) / 65536.0, ny = level.nodeY(n) / 65536.0, dx = level.nodeDx(n) / 65536.0, dy = level.nodeDy(n) / 65536.0;
            n = level.nodeChild(n, (y - ny) * dx < dy * (x - nx) ? 0 : 1);
        }
        final int ss = n == -1 ? 0 : n & ~LevelData.SUBSECTOR_FLAG;
        if (inside) {
            final int first = level.subsectorFirstLine(ss), end = first + level.subsectorNumLines(ss);
            for (int g = first; g < end; g++) {
                final double x1 = level.vertexX(level.segV1(g)) / 65536.0, y1 = level.vertexY(level.segV1(g)) / 65536.0;
                final double x2 = level.vertexX(level.segV2(g)) / 65536.0, y2 = level.vertexY(level.segV2(g)) / 65536.0;
                if ((x - x1) * (y2 - y1) - (y - y1) * (x2 - x1) < -1e-6) {
                    return -1;
                }
            }
        }
        return level.subsectorSector(ss);
    }

    public static int colormap(LevelData level, Snapshot snap, int sector, double eyeZ) {
        if (sector < 0 || sector >= level.numSectors) {
            return 0;
        }
        if (level.sectorColormap(sector) != 0) {
            return level.sectorColormap(sector);
        }
        final int s = level.sectorHeightSec(sector);
        if (s < 0) {
            return 0;
        }
        return eyeZ < snap.sectorFloor(s) / 65536.0 ? level.sectorBottomMap(s)
            : eyeZ > snap.sectorCeiling(s) / 65536.0 ? level.sectorTopMap(s) : level.sectorMidMap(s);
    }

    private FreeCamera() {
    }
}
