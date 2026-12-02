package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;

import java.util.Arrays;

/** Map units; any thread. */
public final class LevelSolid {
    public static final int WALL = 0, FLOOR = 1, CEILING = 2;
    private static final double MARGIN = 0.5;
    private static final double PAST = 1e-4;
    private static final double CORNER = 0.01;

    public interface Heights {
        double floor(int sector);

        double ceiling(int sector);

        boolean skyCeiling(int sector);
    }

    public record Hit(double x, double y, double z, int kind, int line, int sector, double nx, double ny, double nz, double distance) {
    }

    private record Cross(int line, double u) {
    }

    private final LevelData level;
    private final int[] lineFirst, lineList;

    public LevelSolid(LevelData level) {
        this.level = level;
        lineFirst = new int[level.numSectors + 1];
        for (int l = 0; l < level.numLines; l++) {
            for (int s : sides(l)) {
                if (s >= 0) {
                    lineFirst[s + 1]++;
                }
            }
        }
        for (int s = 0; s < level.numSectors; s++) {
            lineFirst[s + 1] += lineFirst[s];
        }
        lineList = new int[lineFirst[level.numSectors]];
        final int[] next = Arrays.copyOf(lineFirst, level.numSectors);
        for (int l = 0; l < level.numLines; l++) {
            for (int s : sides(l)) {
                if (s >= 0) {
                    lineList[next[s]++] = l;
                }
            }
        }
    }

    public LevelData level() {
        return level;
    }

    private int[] sides(int l) {
        final int f = level.lineFrontSector(l), b = level.lineBackSector(l);
        return f == b ? new int[]{f} : new int[]{f, b};
    }

    public int sectorAt(double x, double y) {
        return FreeCamera.sectorAt(level, x, y, true);
    }

    /** (dx, dy, dz) is a unit vector. */
    public Hit ray(Heights h, double x, double y, double z, double dx, double dy, double dz, double length) {
        int s = sectorAt(x, y), last = -1;
        double t0 = 0;
        final double ex = x + dx * length, ey = y + dy * length;
        for (int n = 0; n < 256 && s >= 0; n++) {
            final Cross c = crossing(s, x, y, ex, ey, t0 / length, last);
            final double tc = c == null ? length : c.u * length;
            final Hit plane = plane(h, s, x, y, z, dx, dy, dz, t0, tc);
            if (plane != null || c == null) {
                return plane;
            }
            final double cx = x + dx * tc, cy = y + dy * tc, cz = z + dz * tc;
            final double[] near = normal(c.line, x, y);
            final int back = beyond(c.line, s, cx, cy, cx - near[0] * PAST, cy - near[1] * PAST);
            if (back < 0 || cz < h.floor(back) || cz > h.ceiling(back)) {
                if (back >= 0 && cz > h.ceiling(back) && h.skyCeiling(s) && h.skyCeiling(back)) {
                    return null;
                }
                return new Hit(cx, cy, cz, WALL, c.line, s, near[0], near[1], 0, tc);
            }
            s = back;
            t0 = tc;
            last = c.line;
        }
        return null;
    }

    private int beyond(int l, int s, double cx, double cy, double px, double py) {
        final int back = level.lineFrontSector(l) == s ? level.lineBackSector(l) : level.lineFrontSector(l);
        return back >= 0 && (corner(level.lineV1(l), cx, cy) || corner(level.lineV2(l), cx, cy)) ? sectorAt(px, py) : back;
    }

    private boolean corner(int v, double cx, double cy) {
        return Math.hypot(level.vertexX(v) / 65536.0 - cx, level.vertexY(v) / 65536.0 - cy) < CORNER;
    }

    private static Hit plane(Heights h, int s, double x, double y, double z, double dx, double dy, double dz, double t0, double t1) {
        if (dz < 0) {
            final double t = (h.floor(s) - z) / dz;
            if (t >= t0 && t <= t1) {
                return new Hit(x + dx * t, y + dy * t, h.floor(s), FLOOR, -1, s, 0, 0, 1, t);
            }
        } else if (dz > 0 && !h.skyCeiling(s)) {
            final double t = (h.ceiling(s) - z) / dz;
            if (t >= t0 && t <= t1) {
                return new Hit(x + dx * t, y + dy * t, h.ceiling(s), CEILING, -1, s, 0, 0, -1, t);
            }
        }
        return null;
    }

    public double[] clip(Heights h, double x, double y, double z, double tall, double mx, double my, double mz) {
        final int from = sectorAt(x, y);
        if (from < 0) {
            return new double[]{mx, my, mz};
        }
        double ax = mx, ay = my;
        if (!walk(h, from, x, y, x + ax, y + ay, z, tall)) {
            if (walk(h, from, x, y, x + ax, y, z, tall)) {
                ay = 0;
            } else if (walk(h, from, x, y, x, y + ay, z, tall)) {
                ax = 0;
            } else {
                ax = 0;
                ay = 0;
            }
        }
        final int s = sectorAt(x + ax, y + ay);
        double az = mz;
        if (s >= 0) {
            final double floor = h.floor(s), ceiling = h.ceiling(s);
            if (!h.skyCeiling(s) && z + tall + az > ceiling) {
                az = Math.min(az, Math.max(floor - z, ceiling - tall - z));
            }
            if (z + az < floor) {
                az = floor - z;
            }
        }
        return new double[]{ax, ay, az};
    }

    private boolean walk(Heights h, int from, double x, double y, double tx, double ty, double z, double tall) {
        int s = from, last = -1;
        double u0 = 0;
        for (int n = 0; n < 16 && s >= 0; n++) {
            final Cross c = crossing(s, x, y, tx, ty, u0, last);
            if (c == null) {
                return true;
            }
            final double cx = x + (tx - x) * c.u, cy = y + (ty - y) * c.u;
            final double[] near = normal(c.line, x, y);
            final int back = beyond(c.line, s, cx, cy, cx - near[0] * PAST, cy - near[1] * PAST);
            if (back < 0 || h.floor(back) > z + MARGIN || (!h.skyCeiling(back) && h.ceiling(back) < z + tall)) {
                return false;
            }
            s = back;
            u0 = c.u;
            last = c.line;
        }
        return s >= 0;
    }

    private Cross crossing(int s, double px, double py, double qx, double qy, double uMin, int skip) {
        final double rx = qx - px, ry = qy - py;
        int best = -1;
        double bestU = Double.MAX_VALUE;
        for (int k = lineFirst[s]; k < lineFirst[s + 1]; k++) {
            final int l = lineList[k];
            if (l == skip) {
                continue;
            }
            final double x1 = level.vertexX(level.lineV1(l)) / 65536.0, y1 = level.vertexY(level.lineV1(l)) / 65536.0;
            final double x2 = level.vertexX(level.lineV2(l)) / 65536.0, y2 = level.vertexY(level.lineV2(l)) / 65536.0;
            final double sx = x2 - x1, sy = y2 - y1, den = rx * sy - ry * sx;
            if (Math.abs(den) < 1e-12) {
                continue;
            }
            final double u = ((x1 - px) * sy - (y1 - py) * sx) / den, v = ((x1 - px) * ry - (y1 - py) * rx) / den;
            if (u >= uMin && u <= 1 && v >= 0 && v <= 1 && u < bestU) {
                bestU = u;
                best = l;
            }
        }
        return best < 0 ? null : new Cross(best, bestU);
    }

    private double[] normal(int l, double px, double py) {
        final double x1 = level.vertexX(level.lineV1(l)) / 65536.0, y1 = level.vertexY(level.lineV1(l)) / 65536.0;
        final double x2 = level.vertexX(level.lineV2(l)) / 65536.0, y2 = level.vertexY(level.lineV2(l)) / 65536.0;
        final double len = Math.max(1e-9, Math.hypot(x2 - x1, y2 - y1));
        double nx = (y2 - y1) / len, ny = -(x2 - x1) / len;
        if ((px - x1) * nx + (py - y1) * ny < 0) {
            nx = -nx;
            ny = -ny;
        }
        return new double[]{nx, ny};
    }
}
