package com.blackwithersteve.lattedoom.scene;

import java.nio.ByteBuffer;
import java.util.List;

public final class GlassPlan {
    private static final int MOST_MEMBERS = 32;
    public int[] group = new int[0];
    public int[] copy = new int[0];
    private final int[] wrote = new int[4 * MOST_MEMBERS];
    private final int[] box = new int[4];

    public static boolean translucent(GpuScene.Draw d) {
        return d.through() > 0 || d.through() == SceneBuffer.FUZZ;
    }

    public void plan(ByteBuffer filled, List<GpuScene.Draw> draws, float[] clip, int width, int height,
                     int fuzzCell) {
        final int n = draws.size();
        if (group.length < n) {
            group = new int[n];
            copy = new int[n * 4];
        }
        boolean apart = false;
        int first = -1, depth = -1, members = 0, ux0 = 0, uy0 = 0, ux1 = 0, uy1 = 0;
        for (int i = 0; i < n; i++) {
            final GpuScene.Draw d = draws.get(i);
            apart |= d.through() == SceneBuffer.COVER;
            if (!translucent(d)) {
                group[i] = -1;
                if (first >= 0) {
                    close(first, ux0, uy0, ux1, uy1);
                    first = -1;
                }
                continue;
            }
            final int on = d.kind() == SceneBuffer.SPRITE && apart ? 1 : 0;
            final int margin = d.through() == SceneBuffer.FUZZ ? 6 * Math.max(fuzzCell, 1) + 18 : 0;
            box(filled, d, d.kind() == GpuScene.WEAPON ? null : clip, width, height);
            final boolean empty = box[2] <= box[0] || box[3] <= box[1];
            final int rx0 = Math.max(0, box[0] - margin), ry0 = Math.max(0, box[1] - margin);
            final int rx1 = Math.min(width, box[2] + margin), ry1 = Math.min(height, box[3] + margin);
            boolean joins = first >= 0 && on == depth && members < MOST_MEMBERS;
            for (int m = 0; joins && !empty && m < members; m++) {
                final int at = m * 4;
                joins = rx1 <= wrote[at] || wrote[at + 2] <= rx0 || ry1 <= wrote[at + 1] || wrote[at + 3] <= ry0;
            }
            if (!joins) {
                if (first >= 0) {
                    close(first, ux0, uy0, ux1, uy1);
                }
                first = i;
                depth = on;
                members = 0;
                ux0 = uy0 = Integer.MAX_VALUE;
                ux1 = uy1 = Integer.MIN_VALUE;
            }
            group[i] = first;
            if (!empty) {
                ux0 = Math.min(ux0, rx0);
                uy0 = Math.min(uy0, ry0);
                ux1 = Math.max(ux1, rx1);
                uy1 = Math.max(uy1, ry1);
                System.arraycopy(box, 0, wrote, members * 4, 4);
            } else {
                wrote[members * 4] = wrote[members * 4 + 1] = wrote[members * 4 + 2] = wrote[members * 4 + 3] = 0;
            }
            members++;
        }
        if (first >= 0) {
            close(first, ux0, uy0, ux1, uy1);
        }
    }

    private void close(int first, int x0, int y0, int x1, int y1) {
        final boolean made = x1 > x0 && y1 > y0;
        final int at = first * 4;
        copy[at] = made ? x0 : 0;
        copy[at + 1] = made ? y0 : 0;
        copy[at + 2] = made ? x1 - x0 : 0;
        copy[at + 3] = made ? y1 - y0 : 0;
    }

    private void box(ByteBuffer filled, GpuScene.Draw d, float[] m, int width, int height) {
        double x0 = Double.POSITIVE_INFINITY, y0 = Double.POSITIVE_INFINITY, x1 = Double.NEGATIVE_INFINITY, y1 = Double.NEGATIVE_INFINITY;
        for (int v = d.first(); v < d.first() + d.count(); v++) {
            final int at = v * GpuScene.VERTEX_BYTES;
            final double px = filled.getFloat(at), py = filled.getFloat(at + 4), pz = filled.getFloat(at + 8);
            final double cx = m == null ? px : m[0] * px + m[4] * py + m[8] * pz + m[12];
            final double cy = m == null ? py : m[1] * px + m[5] * py + m[9] * pz + m[13];
            final double cw = m == null ? 1 : m[3] * px + m[7] * py + m[11] * pz + m[15];
            final double sx = (cx / cw + 1) * 0.5 * width, sy = (cy / cw + 1) * 0.5 * height;
            if (!(cw > 1e-6) || !Double.isFinite(sx) || !Double.isFinite(sy)) {
                box[0] = box[1] = 0;
                box[2] = width;
                box[3] = height;
                return;
            }
            x0 = Math.min(x0, sx);
            y0 = Math.min(y0, sy);
            x1 = Math.max(x1, sx);
            y1 = Math.max(y1, sy);
        }
        if (d.count() == 0) {
            box[0] = box[1] = box[2] = box[3] = 0;
            return;
        }
        box[0] = (int) Math.max(0, Math.floor(x0) - 1);
        box[1] = (int) Math.max(0, Math.floor(y0) - 1);
        box[2] = (int) Math.min(width, Math.ceil(x1) + 1);
        box[3] = (int) Math.min(height, Math.ceil(y1) + 1);
    }
}
