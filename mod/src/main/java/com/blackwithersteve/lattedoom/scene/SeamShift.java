package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofNative;

import java.util.ArrayList;
import java.util.List;

public final class SeamShift {
    public static final int END_X = WoofNative.TELE_INTS, END_Y = END_X + 1, END_Z = END_X + 2, END_ANGLE = END_X + 3, INTS = END_X + 4;

    private static final double UNIT = 65536;
    private final int[] rec;
    private final int r;
    private final double c, s, sx, sy, ex, ey, dz;

    public SeamShift(int[] rec) {
        this.rec = rec;
        r = rec[WoofNative.TELE_R];
        c = rec[WoofNative.TELE_C] / UNIT;
        s = rec[WoofNative.TELE_S] / UNIT;
        sx = rec[WoofNative.TELE_SX] / UNIT;
        sy = rec[WoofNative.TELE_SY] / UNIT;
        ex = rec[WoofNative.TELE_EX] / UNIT;
        ey = rec[WoofNative.TELE_EY] / UNIT;
        dz = rec[WoofNative.TELE_DZ] / UNIT;
    }

    public int gametic() {
        return rec[WoofNative.TELE_GAMETIC];
    }

    public int dzFixed() {
        return rec[WoofNative.TELE_DZ];
    }

    public double[] turn(double x, double y) {
        return switch (r) {
            case WoofNative.TELE_R_NONE -> new double[] {x, y};
            case WoofNative.TELE_R_HALF -> new double[] {-x, -y};
            case WoofNative.TELE_R_LEFT -> new double[] {-y, x};
            case WoofNative.TELE_R_RIGHT -> new double[] {y, -x};
            default -> new double[] {x * c - y * s, y * c + x * s};
        };
    }

    public double[] unturn(double x, double y) {
        return switch (r) {
            case WoofNative.TELE_R_NONE -> new double[] {x, y};
            case WoofNative.TELE_R_HALF -> new double[] {-x, -y};
            case WoofNative.TELE_R_LEFT -> new double[] {y, -x};
            case WoofNative.TELE_R_RIGHT -> new double[] {-y, x};
            default -> {
                final double k = c * c + s * s;
                yield new double[] {(x * c + y * s) / k, (y * c - x * s) / k};
            }
        };
    }

    public double[] mapPoint(double x, double y) {
        final double[] v = turn(x - sx, y - sy);
        return new double[] {ex + v[0], ey + v[1]};
    }

    public double[] unmapPoint(double x, double y) {
        final double[] v = unturn(x - ex, y - ey);
        return new double[] {sx + v[0], sy + v[1]};
    }

    public int[] mapFixed(int x, int y) {
        final double[] q = mapPoint(x / UNIT, y / UNIT);
        return new int[] {SteveClip.fixed(q[0]), SteveClip.fixed(q[1])};
    }

    public int[] unmapFixed(int x, int y) {
        final double[] q = unmapPoint(x / UNIT, y / UNIT);
        return new int[] {SteveClip.fixed(q[0]), SteveClip.fixed(q[1])};
    }

    public double yawTurn() {
        return switch (r) {
            case WoofNative.TELE_R_NONE -> 0;
            case WoofNative.TELE_R_HALF -> -180;
            case WoofNative.TELE_R_LEFT -> -90;
            case WoofNative.TELE_R_RIGHT -> 90;
            default -> -rec[WoofNative.TELE_DA] * (360.0 / 4294967296.0);
        };
    }

    public double[] world(FreeCamera.Anchor a, double x, double y, double z) {
        final double[] p = {x, y, z};
        if (r == WoofNative.TELE_R_NONE) {
            p[0] += (ex - sx) / FreeCamera.UNITS_PER_BLOCK;
            p[2] -= (ey - sy) / FreeCamera.UNITS_PER_BLOCK;
        } else {
            final double[] q = mapPoint(a.mapX(x), a.mapY(z));
            p[0] = a.worldX(q[0]);
            p[2] = a.worldZ(q[1]);
        }
        p[1] += dz * FreeCamera.STRETCH / FreeCamera.UNITS_PER_BLOCK;
        return p;
    }

    public void turnVelocity(double[] v) {
        if (r == WoofNative.TELE_R_NONE) {
            return;
        }
        final double[] m = turn(v[0], -v[2]);
        v[0] = m[0];
        v[2] = -m[1];
    }

    public static final class Body {
        public double x, y, z, xo, yo, zo, xOld, yOld, zOld, vx, vy, vz, lastFloor;
        public float yRot, yRotO, yHeadRot, yHeadRotO, yBodyRot, yBodyRotO, yBob, yBobO, xRot, xRotO;
        public boolean placed;
    }

    public void shift(FreeCamera.Anchor a, Body b, SteveRide ride, SteveClip.Clipper clipper, Snapshot snap) {
        final double[] p = world(a, b.x, b.y, b.z), v = {b.vx, b.vy, b.vz};
        turnVelocity(v);
        b.x = p[0];
        b.y = p[1];
        b.z = p[2];
        b.vx = v[0];
        b.vy = v[1];
        b.vz = v[2];
        shiftOld(a, b);
        final float t = (float) yawTurn();
        if (t != 0) {
            b.yRot += t;
            b.yRotO += t;
            b.yHeadRot += t;
            b.yHeadRotO += t;
            b.yBodyRot += t;
            b.yBodyRotO += t;
            b.yBob += t;
            b.yBobO += t;
        }
        b.lastFloor += dz;
        if (ride != null) {
            ride.shift(this, clipper, snap);
        }
    }

    public void shiftOld(FreeCamera.Anchor a, Body b) {
        final double[] o = world(a, b.xo, b.yo, b.zo), old = world(a, b.xOld, b.yOld, b.zOld);
        b.xo = o[0];
        b.yo = o[1];
        b.zo = o[2];
        b.xOld = old[0];
        b.yOld = old[1];
        b.zOld = old[2];
    }

    public static float yaw(int angle) {
        return (float) (-(angle & 0xFFFFFFFFL) * (360.0 / 4294967296.0) - 90.0);
    }

    public static void place(FreeCamera.Anchor a, Body b, SteveRide ride, int x, int y, int z, int angle) {
        b.x = a.worldX(x / UNIT);
        b.y = a.worldY(z / UNIT);
        b.z = a.worldZ(y / UNIT);
        b.vx = b.vy = b.vz = 0;
        b.placed = true;
        if (ride != null) {
            ride.clear();
        }
        b.xo = b.xOld = b.x;
        b.yo = b.yOld = b.y;
        b.zo = b.zOld = b.z;
        b.yRotO = b.yRot;
        b.xRotO = b.xRot;
        b.yRot = yaw(angle);
    }

    public record Plan(boolean lost, int[] place, List<SeamShift> shifts, int gen) {
        public boolean moves() {
            return lost || place != null || !shifts.isEmpty();
        }
    }

    public static Plan plan(int[][] recs, int applied, int fromTic, int beforeTic) {
        if (recs == null) {
            return new Plan(true, null, List.of(), applied);
        }
        int gen = applied;
        int[] place = null;
        final List<SeamShift> shifts = new ArrayList<>();
        for (int[] r : recs) {
            if (r[WoofNative.TELE_GEN] <= gen) {
                continue;
            }
            final int tic = r[WoofNative.TELE_GAMETIC];
            if (tic >= beforeTic) {
                break;
            }
            gen = r[WoofNative.TELE_GEN];
            if (tic < fromTic || place != null && tic == place[WoofNative.TELE_GAMETIC]) {
                continue;
            }
            if (r[WoofNative.TELE_KIND] == WoofNative.TELE_FOG) {
                place = r;
                shifts.clear();
            } else {
                shifts.add(new SeamShift(r));
            }
        }
        return new Plan(false, place, List.copyOf(shifts), gen);
    }

    public static void apply(Plan plan, FreeCamera.Anchor a, Body b, SteveRide ride, SteveClip.Clipper clipper, Snapshot snap) {
        final int[] f = plan.place();
        if (f != null) {
            place(a, b, ride, f[END_X], f[END_Y], f[END_Z], f[END_ANGLE]);
        }
        for (SeamShift t : plan.shifts()) {
            t.shift(a, b, ride, clipper, snap);
        }
    }

    private static List<SeamShift> backwards(Plan p) {
        return p == null || p.lost() || p.place() != null ? List.of() : p.shifts().reversed();
    }

    public static int[] carryBack(int[] push, Plan pending) {
        if (push == null || backwards(pending).isEmpty() || push[0] == 0 && push[1] == 0) {
            return push;
        }
        double x = push[0], y = push[1];
        for (SeamShift t : backwards(pending)) {
            final double[] v = t.unturn(x, y);
            x = v[0];
            y = v[1];
        }
        return new int[] {(int) Math.round(x), (int) Math.round(y)};
    }

    public static int[] marineBack(Snapshot snap, Plan pending) {
        if (snap == null) {
            return null;
        }
        final int m = snap.playerMobj(snap.displayPlayer);
        if (m < 0 || m >= snap.numMobjs) {
            return null;
        }
        int x = snap.mobjX(m), y = snap.mobjY(m), z = snap.mobjZ(m);
        for (SeamShift t : backwards(pending)) {
            if (t.gametic() < snap.gametic) {
                final int[] q = t.unmapFixed(x, y);
                x = q[0];
                y = q[1];
                z -= t.dzFixed();
            }
        }
        return new int[] {x, y, z};
    }

    public static int dzShown(Plan pending, int snapTic) {
        int dz = 0;
        for (SeamShift t : backwards(pending)) {
            dz += t.gametic() < snapTic ? t.dzFixed() : 0;
        }
        return dz;
    }

    public static int[] answerBack(int[] answer, Plan pending) {
        if (answer == null || backwards(pending).isEmpty() || answer.length <= WoofNative.HOST_PUSHY) {
            return answer;
        }
        final int[] out = answer.clone();
        for (SeamShift t : backwards(pending)) {
            if (t.gametic() > out[WoofNative.HOST_GAMETIC]) {
                continue;
            }
            final int[] q = t.unmapFixed(out[WoofNative.HOST_X], out[WoofNative.HOST_Y]);
            out[WoofNative.HOST_X] = q[0];
            out[WoofNative.HOST_Y] = q[1];
            out[WoofNative.HOST_Z] -= t.dzFixed();
            out[WoofNative.HOST_FLOORZ] -= t.dzFixed();
            out[WoofNative.HOST_CEILINGZ] -= t.dzFixed();
            final double[] m = t.unturn(out[WoofNative.HOST_PUSHX], out[WoofNative.HOST_PUSHY]);
            out[WoofNative.HOST_PUSHX] = (int) Math.round(m[0]);
            out[WoofNative.HOST_PUSHY] = (int) Math.round(m[1]);
        }
        return out;
    }
}
