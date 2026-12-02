package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class SteveRide {
    public record Rec(int stamp, int x, int y, int floor, int[] sectors, boolean onFloor, boolean flying) {
    }

    private Rec older, newer;

    public void add(Rec r) {
        if (newer != null && newer.stamp() == r.stamp()) {
            newer = r;
        } else {
            older = newer;
            newer = r;
        }
    }

    public void clear() {
        older = newer = null;
    }

    public Rec last() {
        return newer;
    }

    public void shift(SeamShift t, SteveClip.Clipper clipper, Snapshot snap) {
        older = shifted(older, t, clipper, snap);
        newer = shifted(newer, t, clipper, snap);
    }

    private static Rec shifted(Rec r, SeamShift t, SteveClip.Clipper clipper, Snapshot snap) {
        if (r == null) {
            return null;
        }
        final int[] q = t.mapFixed(r.x(), r.y());
        final int floor = r.floor() + t.dzFixed();
        int[] sectors = null;
        if (r.sectors() != null && clipper != null) {
            final int[] c = clipper.clip(q[0], q[1], floor, 0, 0);
            sectors = c == null ? null : SteveClip.sectors(c, snap);
        }
        return new Rec(r.stamp(), q[0], q[1], floor, sectors, r.onFloor(), r.flying());
    }

    public static int drawnFloor(Snapshot s, int frac, int[] sectors) {
        int best = Integer.MIN_VALUE;
        for (int i : sectors) {
            if (i < 0 || i >= s.numSectors) {
                return Integer.MIN_VALUE;
            }
            best = Math.max(best, s.sectorFloorAt(i, frac));
        }
        return best;
    }

    public static int drawnCeiling(Snapshot s, int frac, int[] sectors) {
        int best = Integer.MAX_VALUE;
        for (int i : sectors) {
            if (i < 0 || i >= s.numSectors) {
                return Integer.MAX_VALUE;
            }
            best = Math.min(best, s.sectorCeilingAt(i, frac));
        }
        return best;
    }

    // P_CalcHeight keeps the view 4 units under the ceiling
    public double eyeCap(int tick, Snapshot s, int frac) {
        if (newer == null || newer.stamp() != tick || newer.sectors() == null || s == null) {
            return Double.NaN;
        }
        final int c = drawnCeiling(s, frac, newer.sectors());
        return c == Integer.MAX_VALUE ? Double.NaN : c / 65536.0 - 4;
    }

    public static double lag(Rec r, int stamp, Snapshot s, int frac) {
        if (r == null || r.stamp() != stamp || r.sectors() == null || s == null) {
            return 0;
        }
        final int d = drawnFloor(s, frac, r.sectors());
        return d == Integer.MIN_VALUE ? 0 : (d - r.floor()) / 65536.0;
    }

    public double[] ends(int tick, Snapshot s, int frac) {
        final double k = FreeCamera.STRETCH / FreeCamera.UNITS_PER_BLOCK;
        return new double[] {lag(older, tick - 1, s, frac) * k, lag(newer, tick, s, frac) * k};
    }
}
