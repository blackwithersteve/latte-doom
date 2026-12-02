package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class LightShadows {
    public static final int ANGLES = 1024, WIDTH = 1024, MOST = 768, NUMBERS = 5;
    public static final int HEAD = 2 * LightCollector.MOST;
    public static final int ROWS = (HEAD + NUMBERS * MOST * LightCollector.MOST + WIDTH - 1) / WIDTH;
    public static final int LAYERS = 4;
    public static final int FULL = -1, SPAN = 2048;
    private static final double CELL = 128;

    /** Minecraft's blocks: x0, y0, x1, y1, z0, z1 in map units, open sides y0 1, x1 2, y1 4, x0 8. */
    public static volatile float[] blocks = new float[0];

    private final LevelData level;
    private final double gridX, gridY;
    private final int gridW, gridH;
    private final int[] cellFirst, cellLines;
    private final int[] seen;
    private int stamp;
    private final ByteBuffer bytes = ByteBuffer.allocateDirect(ROWS * WIDTH * 4).order(ByteOrder.LITTLE_ENDIAN);
    public float[] segments = new float[4 * 256];
    public int[] heights = new int[256];
    public final int[] first = new int[LightCollector.MOST], count = new int[LightCollector.MOST];
    private int total;

    public LightShadows(LevelData level) {
        this.level = level;
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (int v = 0; v < level.numVertices; v++) {
            x0 = Math.min(x0, level.vertexX(v) / 65536.0);
            y0 = Math.min(y0, level.vertexY(v) / 65536.0);
            x1 = Math.max(x1, level.vertexX(v) / 65536.0);
            y1 = Math.max(y1, level.vertexY(v) / 65536.0);
        }
        gridX = level.numVertices == 0 ? 0 : x0;
        gridY = level.numVertices == 0 ? 0 : y0;
        gridW = Math.max(1, (int) Math.ceil((x1 - gridX) / CELL) + 1);
        gridH = Math.max(1, (int) Math.ceil((y1 - gridY) / CELL) + 1);
        cellFirst = new int[gridW * gridH + 1];
        for (int l = 0; l < level.numLines; l++) {
            final int[] box = cells(l);
            for (int cy = box[1]; cy <= box[3]; cy++) {
                for (int cx = box[0]; cx <= box[2]; cx++) {
                    cellFirst[cy * gridW + cx + 1]++;
                }
            }
        }
        for (int c = 0; c < gridW * gridH; c++) {
            cellFirst[c + 1] += cellFirst[c];
        }
        cellLines = new int[cellFirst[gridW * gridH]];
        final int[] at = Arrays.copyOf(cellFirst, gridW * gridH);
        for (int l = 0; l < level.numLines; l++) {
            final int[] box = cells(l);
            for (int cy = box[1]; cy <= box[3]; cy++) {
                for (int cx = box[0]; cx <= box[2]; cx++) {
                    cellLines[at[cy * gridW + cx]++] = l;
                }
            }
        }
        seen = new int[level.numLines];
    }

    public LevelData level() {
        return level;
    }

    private int[] cells(int l) {
        final double ax = level.vertexX(level.lineV1(l)) / 65536.0, ay = level.vertexY(level.lineV1(l)) / 65536.0;
        final double bx = level.vertexX(level.lineV2(l)) / 65536.0, by = level.vertexY(level.lineV2(l)) / 65536.0;
        return new int[]{cell(Math.min(ax, bx) - gridX, gridW), cell(Math.min(ay, by) - gridY, gridH), cell(Math.max(ax, bx) - gridX, gridW),
            cell(Math.max(ay, by) - gridY, gridH)};
    }

    private static int cell(double d, int n) {
        return Math.max(0, Math.min(n - 1, (int) Math.floor(d / CELL)));
    }

    public int collect(LightCollector lights, View view, Snapshot snap, int frac, float reachScale, float[] mcBlocks) {
        total = 0;
        for (int i = 0; i < lights.count; i++) {
            final double lx = view.x + lights.place[i * 4], ly = view.y + lights.place[i * 4 + 1], lz = view.z + lights.place[i * 4 + 2];
            final double reach = lights.place[i * 4 + 3] * reachScale;
            first[i] = total;
            stamp++;
            final int cx0 = cell(lx - reach - gridX, gridW), cy0 = cell(ly - reach - gridY, gridH);
            final int cx1 = cell(lx + reach - gridX, gridW), cy1 = cell(ly + reach - gridY, gridH);
            for (int cy = cy0; cy <= cy1; cy++) {
                for (int cx = cx0; cx <= cx1; cx++) {
                    for (int k = cellFirst[cy * gridW + cx]; k < cellFirst[cy * gridW + cx + 1]; k++) {
                        final int l = cellLines[k];
                        if (seen[l] == stamp) {
                            continue;
                        }
                        seen[l] = stamp;
                        if (total - first[i] < MOST - 2) {
                            line(l, lx, ly, lz, reach, snap, frac);
                        }
                    }
                }
            }
            for (int b = 0; b + 7 <= mcBlocks.length && total - first[i] < MOST - 4; b += 7) {
                final double x0 = mcBlocks[b], y0 = mcBlocks[b + 1], x1 = mcBlocks[b + 2], y1 = mcBlocks[b + 3];
                final double z0 = mcBlocks[b + 4], z1 = mcBlocks[b + 5];
                final int open = (int) mcBlocks[b + 6];
                if (lx > x0 && lx < x1 && ly > y0 && ly < y1 && lz > z0 && lz < z1 || lx < x0 - reach || lx > x1 + reach || ly < y0 - reach
                    || ly > y1 + reach) {
                    continue;
                }
                final int h = heights(z0 - lz, z1 - lz);
                if ((open & 1) != 0) {
                    add(lx, ly, reach, x0, y0, x1, y0, h);
                }
                if ((open & 2) != 0) {
                    add(lx, ly, reach, x1, y0, x1, y1, h);
                }
                if ((open & 4) != 0) {
                    add(lx, ly, reach, x1, y1, x0, y1, h);
                }
                if ((open & 8) != 0) {
                    add(lx, ly, reach, x0, y1, x0, y0, h);
                }
            }
            count[i] = total - first[i];
        }
        bytes.clear();
        for (int i = 0; i < LightCollector.MOST; i++) {
            bytes.putInt(i < lights.count ? first[i] : 0).putInt(i < lights.count ? count[i] : 0);
        }
        for (int s = 0; s < total; s++) {
            for (int n = 0; n < 4; n++) {
                bytes.putInt((int) Math.round(segments[s * 4 + n] * 65536.0));
            }
            bytes.putInt(heights[s]);
        }
        final int rows = (HEAD + NUMBERS * total + WIDTH - 1) / WIDTH;
        bytes.limit(rows * WIDTH * 4).position(0);
        return rows;
    }

    public ByteBuffer bytes() {
        return bytes;
    }

    public static int heights(double low, double high) {
        final long lo = Math.max(0, Math.min(4095, Math.round(low) + SPAN)), hi = Math.max(0, Math.min(4095, Math.round(high) + SPAN));
        return (int) (lo | hi << 12);
    }

    private void line(int l, double lx, double ly, double lz, double reach, Snapshot snap, int frac) {
        final double ax = level.vertexX(level.lineV1(l)) / 65536.0, ay = level.vertexY(level.lineV1(l)) / 65536.0;
        final double bx = level.vertexX(level.lineV2(l)) / 65536.0, by = level.vertexY(level.lineV2(l)) / 65536.0;
        final int front = level.lineFrontSector(l), back = level.lineBackSector(l);
        if (front < 0 || back < 0) {
            add(lx, ly, reach, ax, ay, bx, by, FULL);
            return;
        }
        final int frontFloor = snap.sectorFloorAt(front, frac), backFloor = snap.sectorFloorAt(back, frac);
        final int frontCeiling = snap.sectorCeilingAt(front, frac), backCeiling = snap.sectorCeilingAt(back, frac);
        final double bottom = Math.max(frontFloor, backFloor) / 65536.0, top = Math.min(frontCeiling, backCeiling) / 65536.0;
        if (top <= bottom) {
            add(lx, ly, reach, ax, ay, bx, by, FULL);
            return;
        }
        if (frontFloor != backFloor) {
            add(lx, ly, reach, ax, ay, bx, by, heights(-SPAN, bottom - lz));
        }
        if (frontCeiling != backCeiling && !(level.isSkyPic(snap.sectorCeilingPicRaw(front)) && level.isSkyPic(snap.sectorCeilingPicRaw(back)))) {
            add(lx, ly, reach, ax, ay, bx, by, heights(top - lz, SPAN));
        }
    }

    private void add(double lx, double ly, double reach, double ax, double ay, double bx, double by, int h) {
        final double ex = bx - ax, ey = by - ay, len = ex * ex + ey * ey;
        final double u = len <= 0 ? 0 : Math.max(0, Math.min(1, ((lx - ax) * ex + (ly - ay) * ey) / len));
        final double nx = ax + u * ex - lx, ny = ay + u * ey - ly;
        if (nx * nx + ny * ny >= reach * reach) {
            return;
        }
        if (heights.length <= total) {
            segments = Arrays.copyOf(segments, segments.length * 2);
            heights = Arrays.copyOf(heights, heights.length * 2);
        }
        segments[total * 4] = (float) (ax - lx);
        segments[total * 4 + 1] = (float) (ay - ly);
        segments[total * 4 + 2] = (float) (bx - lx);
        segments[total * 4 + 3] = (float) (by - ly);
        heights[total] = h;
        total++;
    }
}
