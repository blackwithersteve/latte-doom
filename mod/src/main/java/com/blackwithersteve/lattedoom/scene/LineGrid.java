package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;

import java.util.Arrays;

final class LineGrid {
    final int w;
    final int[] first, lines;
    private final double x, y, cell;
    private final int h;

    LineGrid(LevelData level, double cell) {
        this.cell = cell;
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (int v = 0; v < level.numVertices; v++) {
            x0 = Math.min(x0, level.vertexX(v) / 65536.0);
            y0 = Math.min(y0, level.vertexY(v) / 65536.0);
            x1 = Math.max(x1, level.vertexX(v) / 65536.0);
            y1 = Math.max(y1, level.vertexY(v) / 65536.0);
        }
        x = level.numVertices == 0 ? 0 : x0;
        y = level.numVertices == 0 ? 0 : y0;
        w = Math.max(1, (int) Math.ceil((x1 - x) / cell) + 1);
        h = Math.max(1, (int) Math.ceil((y1 - y) / cell) + 1);
        first = new int[w * h + 1];
        for (int l = 0; l < level.numLines; l++) {
            final int[] box = cells(level, l);
            for (int cy = box[1]; cy <= box[3]; cy++) {
                for (int cx = box[0]; cx <= box[2]; cx++) {
                    first[cy * w + cx + 1]++;
                }
            }
        }
        for (int c = 0; c < w * h; c++) {
            first[c + 1] += first[c];
        }
        lines = new int[first[w * h]];
        final int[] at = Arrays.copyOf(first, w * h);
        for (int l = 0; l < level.numLines; l++) {
            final int[] box = cells(level, l);
            for (int cy = box[1]; cy <= box[3]; cy++) {
                for (int cx = box[0]; cx <= box[2]; cx++) {
                    lines[at[cy * w + cx]++] = l;
                }
            }
        }
    }

    private int[] cells(LevelData level, int l) {
        final double ax = level.vertexX(level.lineV1(l)) / 65536.0, ay = level.vertexY(level.lineV1(l)) / 65536.0;
        final double bx = level.vertexX(level.lineV2(l)) / 65536.0, by = level.vertexY(level.lineV2(l)) / 65536.0;
        return new int[]{col(Math.min(ax, bx)), row(Math.min(ay, by)), col(Math.max(ax, bx)), row(Math.max(ay, by))};
    }

    int col(double at) {
        return Math.max(0, Math.min(w - 1, (int) Math.floor((at - x) / cell)));
    }

    int row(double at) {
        return Math.max(0, Math.min(h - 1, (int) Math.floor((at - y) / cell)));
    }
}
