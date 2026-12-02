package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class FlatMesher {
    public record Result(float[][] tris, boolean[] carved) {
    }

    public static Result mesh(LevelData level) {
        final int n = level.numSectors;
        final float[][] tris = new float[n][];
        final boolean[] carved = new boolean[n];
        List<Cell> cells = null;
        for (int s = 0; s < n; s++) {
            double[] t;
            try {
                t = fromLoops(level, s);
            } catch (RuntimeException e) {
                t = null;
            }
            if (t == null) {
                if (cells == null) {
                    cells = carve(level);
                }
                t = fromCells(cells, s);
                carved[s] = true;
            }
            tris[s] = new float[t.length];
            for (int i = 0; i < t.length; i++) {
                tris[s][i] = (float) t[i];
            }
        }
        return new Result(tris, carved);
    }

    private static double[] fromLoops(LevelData level, int s) {
        final List<double[][]> loops = loops(level, s);
        if (loops == null) {
            return null;
        }
        if (loops.isEmpty()) {
            return new double[0];
        }
        final List<double[][]> outers = new ArrayList<>(), holes = new ArrayList<>();
        for (double[][] loop : loops) {
            (area(loop) < 0 ? outers : holes).add(loop);
        }
        if (outers.isEmpty()) {
            return null;
        }
        final Map<Integer, List<double[][]>> holesOf = new HashMap<>();
        for (double[][] h : holes) {
            int best = -1;
            double bestArea = Double.MAX_VALUE;
            for (int o = 0; o < outers.size(); o++) {
                final double a = -area(outers.get(o));
                if (a < bestArea && contains(outers.get(o), leftmost(h))) {
                    best = o;
                    bestArea = a;
                }
            }
            if (best >= 0) {
                holesOf.computeIfAbsent(best, k -> new ArrayList<>()).add(h);
            }
        }
        final List<Double> out = new ArrayList<>();
        for (int o = 0; o < outers.size(); o++) {
            earcut(outers.get(o), holesOf.getOrDefault(o, List.of()), out);
        }
        return unbox(out);
    }

    private static void earcut(double[][] outer, List<double[][]> holes, List<Double> out) {
        int total = outer.length;
        for (double[][] h : holes) {
            total += h.length;
        }
        final double[] data = new double[total * 2];
        final int[] holeAt = new int[holes.size()];
        int v = 0;
        for (double[] p : outer) {
            System.arraycopy(p, 0, data, v++ * 2, 2);
        }
        for (int h = 0; h < holes.size(); h++) {
            holeAt[h] = v;
            for (double[] p : holes.get(h)) {
                System.arraycopy(p, 0, data, v++ * 2, 2);
            }
        }
        final int[] idx = Earcut.earcut(data, holeAt);
        for (int i = 0; i + 2 < idx.length; i += 3) {
            triangle(out, data[idx[i] * 2], data[idx[i] * 2 + 1], data[idx[i + 1] * 2], data[idx[i + 1] * 2 + 1],
                data[idx[i + 2] * 2], data[idx[i + 2] * 2 + 1]);
        }
    }

    private static void triangle(List<Double> out, double ax, double ay, double bx, double by, double cx, double cy) {
        final double a = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (Math.abs(a) < 1e-9) {
            return;
        }
        out.add(ax);
        out.add(ay);
        out.add(a > 0 ? bx : cx);
        out.add(a > 0 ? by : cy);
        out.add(a > 0 ? cx : bx);
        out.add(a > 0 ? cy : by);
    }

    private static List<double[][]> loops(LevelData level, int s) {
        final List<double[]> edges = new ArrayList<>();
        for (int l = 0; l < level.numLines; l++) {
            final boolean front = level.lineFrontSector(l) == s, back = level.lineBackSector(l) == s;
            if (front == back) {
                continue;
            }
            final double x1 = level.vertexX(level.lineV1(l)) / 65536.0, y1 = level.vertexY(level.lineV1(l)) / 65536.0;
            final double x2 = level.vertexX(level.lineV2(l)) / 65536.0, y2 = level.vertexY(level.lineV2(l)) / 65536.0;
            edges.add(front ? new double[]{x1, y1, x2, y2} : new double[]{x2, y2, x1, y1});
        }
        final Map<Long, List<Integer>> byStart = new HashMap<>();
        for (int i = 0; i < edges.size(); i++) {
            byStart.computeIfAbsent(key(edges.get(i)[0], edges.get(i)[1]), k -> new ArrayList<>()).add(i);
        }
        final boolean[] used = new boolean[edges.size()];
        final List<double[][]> loops = new ArrayList<>();
        for (int start = 0; start < edges.size(); start++) {
            if (used[start]) {
                continue;
            }
            final List<double[]> loop = new ArrayList<>();
            final long home = key(edges.get(start)[0], edges.get(start)[1]);
            int cur = start;
            boolean closed = false;
            for (int guard = 0; guard <= edges.size(); guard++) {
                used[cur] = true;
                final double[] e = edges.get(cur);
                loop.add(new double[]{e[0], e[1]});
                if (key(e[2], e[3]) == home) {
                    closed = true;
                    break;
                }
                int chosen = -1;
                double bestTurn = Double.MAX_VALUE;
                final double inx = e[2] - e[0], iny = e[3] - e[1];
                for (int cand : byStart.getOrDefault(key(e[2], e[3]), List.of())) {
                    if (used[cand]) {
                        continue;
                    }
                    final double[] c = edges.get(cand);
                    final double ox = c[2] - c[0], oy = c[3] - c[1];
                    double turn = Math.atan2(inx * oy - iny * ox, inx * ox + iny * oy);
                    if (turn <= -Math.PI + 1e-9) {
                        turn = Math.PI;
                    }
                    if (turn < bestTurn) {
                        bestTurn = turn;
                        chosen = cand;
                    }
                }
                if (chosen < 0) {
                    return null;
                }
                cur = chosen;
            }
            if (!closed) {
                return null;
            }
            if (loop.size() >= 3) {
                loops.add(loop.toArray(new double[0][]));
            }
        }
        return loops;
    }

    private static long key(double x, double y) {
        return (Math.round(x * 65536.0) << 32) ^ (Math.round(y * 65536.0) & 0xffffffffL);
    }

    private static double area(double[][] loop) {
        double a = 0;
        for (int i = 0, j = loop.length - 1; i < loop.length; j = i++) {
            a += loop[j][0] * loop[i][1] - loop[i][0] * loop[j][1];
        }
        return a / 2;
    }

    private static double[] leftmost(double[][] loop) {
        double[] best = loop[0];
        for (double[] v : loop) {
            if (v[0] < best[0] || (v[0] == best[0] && v[1] < best[1])) {
                best = v;
            }
        }
        return best;
    }

    private static boolean contains(double[][] loop, double[] p) {
        boolean in = false;
        for (int i = 0, j = loop.length - 1; i < loop.length; j = i++) {
            final double[] a = loop[i], b = loop[j];
            if ((a[1] > p[1]) != (b[1] > p[1]) && p[0] < (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]) + a[0]) {
                in = !in;
            }
        }
        return in;
    }

    private static double[] unbox(List<Double> list) {
        final double[] out = new double[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    private record Cell(List<double[]> poly, int sector) {
    }

    private static List<Cell> carve(LevelData level) {
        final List<Cell> cells = new ArrayList<>();
        if (level.numNodes == 0) {
            return cells;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int v = 0; v < level.numVertices; v++) {
            minX = Math.min(minX, level.vertexX(v) / 65536.0);
            maxX = Math.max(maxX, level.vertexX(v) / 65536.0);
            minY = Math.min(minY, level.vertexY(v) / 65536.0);
            maxY = Math.max(maxY, level.vertexY(v) / 65536.0);
        }
        final List<double[]> box = List.of(new double[]{minX - 64, minY - 64}, new double[]{maxX + 64, minY - 64},
            new double[]{maxX + 64, maxY + 64}, new double[]{minX - 64, maxY + 64});
        descend(level, level.numNodes - 1, box, cells);
        return cells;
    }

    private static void descend(LevelData level, int child, List<double[]> poly, List<Cell> cells) {
        if (poly.size() < 3) {
            return;
        }
        if ((child & LevelData.SUBSECTOR_FLAG) != 0) {
            final int ss = child & ~LevelData.SUBSECTOR_FLAG;
            List<double[]> p = poly;
            for (int i = 0; i < level.subsectorNumLines(ss); i++) {
                final int seg = level.subsectorFirstLine(ss) + i;
                final double x1 = level.vertexX(level.segV1(seg)) / 65536.0, y1 = level.vertexY(level.segV1(seg)) / 65536.0;
                final double x2 = level.vertexX(level.segV2(seg)) / 65536.0, y2 = level.vertexY(level.segV2(seg)) / 65536.0;
                p = clip(p, x1, y1, x2 - x1, y2 - y1, true);
            }
            if (p.size() >= 3) {
                cells.add(new Cell(p, level.subsectorSector(ss)));
            }
            return;
        }
        final double x = level.nodeX(child) / 65536.0, y = level.nodeY(child) / 65536.0;
        final double dx = level.nodeDx(child) / 65536.0, dy = level.nodeDy(child) / 65536.0;
        descend(level, level.nodeChild(child, 0), clip(poly, x, y, dx, dy, true), cells);
        descend(level, level.nodeChild(child, 1), clip(poly, x, y, dx, dy, false), cells);
    }

    private static List<double[]> clip(List<double[]> poly, double ox, double oy, double dx, double dy, boolean right) {
        final List<double[]> out = new ArrayList<>(poly.size() + 2);
        for (int i = 0; i < poly.size(); i++) {
            final double[] a = poly.get(i), b = poly.get((i + 1) % poly.size());
            final double ca = dx * (a[1] - oy) - dy * (a[0] - ox), cb = dx * (b[1] - oy) - dy * (b[0] - ox);
            final boolean inA = right ? ca <= 1e-7 : ca >= -1e-7, inB = right ? cb <= 1e-7 : cb >= -1e-7;
            if (inA) {
                out.add(a);
            }
            if (inA != inB) {
                final double t = ca / (ca - cb);
                out.add(new double[]{a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])});
            }
        }
        return out;
    }

    private static double[] fromCells(List<Cell> cells, int s) {
        final List<Double> out = new ArrayList<>();
        for (Cell c : cells) {
            if (c.sector() != s) {
                continue;
            }
            final List<double[]> p = c.poly();
            for (int i = 1; i + 1 < p.size(); i++) {
                triangle(out, p.get(0)[0], p.get(0)[1], p.get(i)[0], p.get(i)[1], p.get(i + 1)[0], p.get(i + 1)[1]);
            }
        }
        return unbox(out);
    }

    private FlatMesher() {
    }
}
