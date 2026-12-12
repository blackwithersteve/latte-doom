package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class LightSeat {
    public static final double CLEAR = 8;
    private static final double HALF = FreeCamera.UNITS_PER_BLOCK / 2, HALF_UP = HALF / FreeCamera.STRETCH;
    // off every unit and sixteenth of a block: a light in a surface's plane would light it by rounding
    private static final double[] SKEW = {0.37, 0.19, 0.29};
    private static final double CELL = 64;
    private static final double[][] SPOTS = spots();

    private record Kept(long stamp, double x, double y, double z) {
    }

    private final LevelData level;
    private final LineGrid grid;
    private Map<Long, Kept> kept = new HashMap<>(), next = new HashMap<>();

    public LightSeat(LevelData level) {
        this.level = level;
        grid = new LineGrid(level, CELL);
    }

    public LevelData level() {
        return level;
    }

    private static double[][] spots() {
        final List<double[]> all = new ArrayList<>();
        for (int k = -4; k <= 4; k++) {
            for (int j = -4; j <= 4; j++) {
                for (int i = -4; i <= 4; i++) {
                    all.add(new double[]{step(i, HALF), step(j, HALF), step(k, HALF_UP)});
                }
            }
        }
        all.sort((a, b) -> Double.compare(a[0] * a[0] + a[1] * a[1] + a[2] * a[2], b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
        return all.toArray(new double[0][]);
    }

    private static double step(int i, double half) {
        return Math.abs(i) < 4 ? i * half / 4 : Math.signum(i) * (half - 1);
    }

    public void turn() {
        final Map<Long, Kept> old = kept;
        kept = next;
        next = old;
        next.clear();
    }

    public void seat(Snapshot snap, long key, double x, double y, double z, double[] out) {
        final long stamp = stamp(snap, x, y);
        Kept k = kept.get(key);
        if (k == null || k.stamp != stamp) {
            find(snap, x, y, z, out);
            k = new Kept(stamp, out[0], out[1], out[2]);
        }
        next.put(key, k);
        out[0] = k.x;
        out[1] = k.y;
        out[2] = k.z;
    }

    private long stamp(Snapshot snap, double x, double y) {
        final int own = FreeCamera.sectorAt(level, x, y, false);
        long h = own < 0 ? 0 : snap.sectorFloor(own) * 31L + snap.sectorCeiling(own);
        final double far = HALF + CLEAR;
        final int[] first = grid.first, lines = grid.lines;
        final int cx0 = grid.col(x - far), cy0 = grid.row(y - far), cx1 = grid.col(x + far), cy1 = grid.row(y + far);
        for (int cy = cy0; cy <= cy1; cy++) {
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int k = first[cy * grid.w + cx]; k < first[cy * grid.w + cx + 1]; k++) {
                    final int front = level.lineFrontSector(lines[k]), back = level.lineBackSector(lines[k]);
                    if (front >= 0) {
                        h = (h * 1000003 + snap.sectorFloor(front)) * 1000003 + snap.sectorCeiling(front);
                    }
                    if (back >= 0) {
                        h = (h * 1000003 + snap.sectorFloor(back)) * 1000003 + snap.sectorCeiling(back);
                    }
                }
            }
        }
        return h;
    }

    public void find(Snapshot snap, double x, double y, double z, double[] out) {
        out[0] = x + SKEW[0];
        out[1] = y + SKEW[1];
        out[2] = z + SKEW[2];
        double best = 0;
        for (double[] s : SPOTS) {
            final double sx = x + SKEW[0] + s[0], sy = y + SKEW[1] + s[1], sz = z + SKEW[2] + s[2];
            final double room = Math.min(CLEAR, room(snap, sx, sy, sz));
            if (room > best) {
                best = room;
                out[0] = sx;
                out[1] = sy;
                out[2] = sz;
                if (room >= CLEAR) {
                    return;
                }
            }
        }
    }

    // 0 outside the level's room
    public double room(Snapshot snap, double x, double y, double z) {
        final int s = FreeCamera.sectorAt(level, x, y, true);
        if (s < 0) {
            return 0;
        }
        double room = Math.min(z - snap.sectorFloor(s) / 65536.0, snap.sectorCeiling(s) / 65536.0 - z);
        if (room <= 0) {
            return 0;
        }
        final double far = Math.min(room, CLEAR);
        final int[] first = grid.first, lines = grid.lines;
        final int cx0 = grid.col(x - far), cy0 = grid.row(y - far), cx1 = grid.col(x + far), cy1 = grid.row(y + far);
        for (int cy = cy0; cy <= cy1; cy++) {
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int k = first[cy * grid.w + cx]; k < first[cy * grid.w + cx + 1]; k++) {
                    room = Math.min(room, off(snap, lines[k], x, y, z, room));
                }
            }
        }
        return room;
    }

    private double off(Snapshot snap, int l, double x, double y, double z, double within) {
        final double ax = level.vertexX(level.lineV1(l)) / 65536.0, ay = level.vertexY(level.lineV1(l)) / 65536.0;
        final double ex = level.vertexX(level.lineV2(l)) / 65536.0 - ax, ey = level.vertexY(level.lineV2(l)) / 65536.0 - ay;
        final double len = ex * ex + ey * ey;
        final double u = len <= 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * ex + (y - ay) * ey) / len));
        final double flat = Math.hypot(ax + u * ex - x, ay + u * ey - y);
        if (flat >= within) {
            return within;
        }
        final int front = level.lineFrontSector(l), back = level.lineBackSector(l);
        if (front < 0 || back < 0) {
            return flat;
        }
        final double bottom = Math.max(snap.sectorFloor(front), snap.sectorFloor(back)) / 65536.0;
        final double top = Math.min(snap.sectorCeiling(front), snap.sectorCeiling(back)) / 65536.0;
        if (top <= bottom || z <= bottom || z >= top) {
            return flat;
        }
        return Math.hypot(flat, Math.min(z - bottom, top - z));
    }
}
