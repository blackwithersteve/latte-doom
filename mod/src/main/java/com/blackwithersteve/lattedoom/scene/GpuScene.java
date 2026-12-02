package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;

public final class GpuScene {
    public static final int VERTEX_BYTES = 24;
    public static final float NEAR = 1.0f;
    // above the cleared 0, below any level depth
    public static final float FLOOR_DEPTH = 0x1p-24f;
    private static final float BACKDROP = 8192;

    public record Draw(int kind, int id, int first, int count, int through, float planeZ) {
        public Draw(int kind, int id, int first, int count, int through) {
            this(kind, id, first, count, through, 0);
        }
    }

    public static final int RESOLVE_VERTICES = 3;
    public static final int BANDED = 0, SMOOTH = 1;
    public static final int WEAPON = 4;
    public static final Art.Texture RUN = new Art.Texture(1, 1, new byte[]{0}, new byte[]{(byte) 255});

    public static ByteBuffer fill(SceneBuffer scene, ByteBuffer out, List<Draw> draws, int[] runs, int offX, int offY,
                                  int frameW, int frameH, int targetW, int targetH, int fuzzBlock) {
        int vertices = 36 + RESOLVE_VERTICES + (runs == null ? 0 : runs.length / 3 * 6), most = 0;
        for (List<SceneBuffer.Batch> l : List.of(scene.used, scene.glass, scene.bleed, scene.paint)) {
            for (SceneBuffer.Batch b : l) {
                vertices += b.vertices;
                most = Math.max(most, b.vertices);
            }
        }
        if (out == null || out.capacity() < vertices * VERTEX_BYTES) {
            out = ByteBuffer.allocateDirect(Math.max(vertices * VERTEX_BYTES * 3 / 2, 1 << 16)).order(ByteOrder.nativeOrder());
        }
        if (scene.packed.length < most * 6) {
            scene.packed = new int[most * 6];
        }
        out.clear();
        draws.clear();
        final Packer p = new Packer(out, scene.packed);
        backdrop(out);
        draws.add(new Draw(SceneBuffer.SKY, 0, 0, 36, 0));
        int first = 36;
        for (int pass = 0; pass < 2; pass++) {
            for (SceneBuffer.Batch b : scene.used) {
                if ((b.kind == SceneBuffer.SKY) == (pass == 1) && !b.late) {
                    first = p.put(draws, b, first);
                }
            }
        }
        for (SceneBuffer.Batch b : scene.bleed) {
            first = p.put(draws, b, first);
        }
        for (SceneBuffer.Batch b : scene.used) {
            if (b.late && b.kind != SceneBuffer.SPRITE) {
                first = p.put(draws, b, first);
            }
        }
        final int painted = draws.size();
        for (int i = scene.paint.size() - 1; i >= 0; i--) { // far to near: the nearer shows
            first = p.put(draws, scene.paint.get(i), first, SceneBuffer.PAINT);
        }
        final int paintEnd = draws.size();
        for (SceneBuffer.Batch b : scene.used) {
            if (b.late && b.kind == SceneBuffer.SPRITE) {
                first = p.put(draws, b, first);
            }
        }
        for (int i = painted; i < paintEnd; i++) {
            final Draw d = draws.get(i);
            draws.add(new Draw(d.kind(), d.id(), d.first(), d.count(), SceneBuffer.COVER));
        }
        for (int i = scene.glass.size() - 1; i >= 0; i--) {
            first = p.put(draws, scene.glass.get(i), first);
        }
        if (runs != null && runs.length >= 3) {
            // snapped to target pixels so the shader's cell test hits the first column
            final double sx = (double) targetW / frameW, sy = (double) targetH / frameH, cell = fuzzBlock;
            int count = 0;
            for (int r = 0; r + 2 < runs.length; r += 3) {
                final double x0 = Math.floor((runs[r] - offX) * sx), x1 = Math.floor((runs[r] - offX + cell) * sx);
                final double y0 = Math.floor((runs[r + 1] - offY) * sy), y1 = Math.floor((runs[r + 2] + 1 - offY) * sy);
                final float cx0 = (float) (2 * x0 / targetW - 1), cx1 = (float) (2 * x1 / targetW - 1);
                final float cy0 = (float) (2 * y0 / targetH - 1), cy1 = (float) (2 * y1 / targetH - 1);
                final float[][] v = {{cx0, cy0, 0, 0}, {cx0, cy1, 0, 1}, {cx1, cy1, 1, 1}, {cx0, cy0, 0, 0}, {cx1, cy1, 1, 1}, {cx1, cy0, 1, 0}};
                for (float[] c : v) {
                    out.putFloat(c[0]).putFloat(c[1]).putFloat(1).putFloat(c[2]).putFloat(c[3]).putInt(0xFF000000);
                }
                count += 6;
            }
            draws.add(new Draw(WEAPON, 0, first, count, SceneBuffer.FUZZ));
            first += count;
        }
        for (float[] corner : new float[][]{{-1, -1}, {3, -1}, {-1, 3}}) {
            out.putFloat(corner[0]).putFloat(corner[1]).putFloat(0).putFloat(0).putFloat(0).putInt(0);
        }
        out.flip();
        return out;
    }

    public static int resolveFirst(ByteBuffer filled) {
        return filled.limit() / VERTEX_BYTES - RESOLVE_VERTICES;
    }

    private static final class Packer {
        private final ByteBuffer out;
        private final IntBuffer ints;
        private final int[] packed;
        private final boolean little;

        Packer(ByteBuffer out, int[] packed) {
            this.out = out;
            this.ints = out.asIntBuffer();
            this.packed = packed;
            this.little = out.order() == ByteOrder.LITTLE_ENDIAN;
        }

        int put(List<Draw> draws, SceneBuffer.Batch b, int first) {
            return put(draws, b, first, b.through);
        }

        int put(List<Draw> draws, SceneBuffer.Batch b, int first, int through) {
            if (b.vertices <= 0) {
                return first;
            }
            final float[] data = b.data;
            final int[] attr = b.attr;
            for (int v = 0, k = 0; v < b.vertices; v++, k += 6) {
                final int at = v * 5;
                packed[k] = Float.floatToRawIntBits(data[at]);
                packed[k + 1] = Float.floatToRawIntBits(data[at + 1]);
                packed[k + 2] = Float.floatToRawIntBits(data[at + 2]);
                packed[k + 3] = Float.floatToRawIntBits(data[at + 3]);
                packed[k + 4] = Float.floatToRawIntBits(data[at + 4]);
                packed[k + 5] = little ? attr[v] : Integer.reverseBytes(attr[v]);
            }
            ints.position(out.position() >> 2);
            ints.put(packed, 0, b.vertices * 6);
            out.position(out.position() + b.vertices * VERTEX_BYTES);
            draws.add(new Draw(b.kind, b.id, first, b.vertices, through, (float) b.planeZ));
            return first + b.vertices;
        }
    }

    private static void backdrop(ByteBuffer out) {
        final float r = BACKDROP;
        final float[][] c = {{-r, -r, -r}, {r, -r, -r}, {r, r, -r}, {-r, r, -r}, {-r, -r, r}, {r, -r, r}, {r, r, r}, {-r, r, r}};
        final int[][] faces = {{0, 1, 5, 4}, {1, 2, 6, 5}, {2, 3, 7, 6}, {3, 0, 4, 7}, {4, 5, 6, 7}, {3, 2, 1, 0}};
        for (int[] f : faces) {
            for (int k : new int[]{0, 1, 2, 0, 2, 3}) {
                final float[] p = c[f[k]];
                out.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]).putFloat(0).putFloat(0);
                out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 255);
            }
        }
    }

    public static Art.Texture art(Art store, int kind, int id) {
        return kind == SceneBuffer.FLAT ? store.flat(id) : kind == SceneBuffer.SPRITE ? store.sprite(id & 0xFFFFF, id >>> 20)
            : kind == WEAPON ? RUN : store.wall(id);
    }

    public static ByteBuffer artPixels(Art.Texture t) {
        return artPixels(t, false);
    }

    public static ByteBuffer artPixels(Art.Texture t, boolean zeroPads) {
        final byte[] pads = t.mask() == null ? null : zeroPads ? new byte[t.width() * t.height()] : pads(t);
        final ByteBuffer out = ByteBuffer.allocateDirect(t.width() * t.height() * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < t.width() * t.height(); i++) {
            out.put(t.pixels()[i]).put(t.mask() == null ? (byte) 255 : t.mask()[i]).put((byte) t.sourceAt(i))
                .put(pads == null ? (byte) 255 : pads[i]);
        }
        out.flip();
        return out;
    }

    public static byte[] pads(Art.Texture t) {
        final int w = t.width(), h = t.height();
        final byte[] mask = t.mask(), out = new byte[w * h];
        for (int x = 0; x < w; x++) {
            int j = 0, pos = 0, reltop = 0;
            for (;;) {
                while (j < h && reltop < 254 && mask[j * w + x] == 0) {
                    j++;
                    reltop++;
                }
                if (j >= h) {
                    break;
                }
                final int top = j;
                if (top >= 254) {
                    reltop = 0;
                }
                int len = 0;
                while (j < h && reltop < 254 && mask[j * w + x] != 0) {
                    j++;
                    reltop++;
                    len++;
                }
                if (len > 0) {
                    if (top > 0 && mask[(top - 1) * w + x] == 0) {
                        out[top * w + x] = raw(t, x, pos - 1);
                    }
                    if (top + len == h || mask[(top + len) * w + x] == 0) {
                        out[(top + len) % h * w + x] = raw(t, x, pos + len);
                    }
                }
                pos += len + 4;
            }
        }
        return out;
    }

    private static byte raw(Art.Texture t, int x, int row) {
        return row < 0 || row >= t.height() ? 0 : t.pixels()[row * t.width() + x];
    }

    public static void padParams(float[] p, double focal, double center, double rowsPerPixel, View v, boolean band) {
        p[11] = (float) (band ? -focal : focal);
        p[13] = (float) center;
        p[14] = midFraction(v);
        p[15] = (float) rowsPerPixel;
    }

    public static int midFraction(View v) {
        return (int) (-Math.round(v.z * 65536) & 0xFFFF);
    }

    public static ByteBuffer colourTable(byte[][] colormaps, byte[] palette, byte[] swirlTerms, byte[][] brightMasks) {
        final int rows = colourTableRows(colormaps, brightMasks), colours = colormaps.length * COLORMAP_ROWS + 1;
        final ByteBuffer out = ByteBuffer.allocateDirect(256 * rows * 4).order(ByteOrder.nativeOrder());
        for (int r = 0; r < colours; r++) {
            final byte[] map = r < colours - 1 ? colormaps[r / COLORMAP_ROWS] : null;
            for (int i = 0; i < 256; i++) {
                final int c = map == null ? i : map[(r % COLORMAP_ROWS) * 256 + i] & 0xFF;
                out.put(palette[c * 3]).put(palette[c * 3 + 1]).put(palette[c * 3 + 2]).put((byte) c);
            }
        }
        for (int i = 0; i < SWIRL_ROWS * 256 * 4; i++) {
            out.put(swirlTerms != null && swirlTerms.length == SWIRL_ROWS * 1024 ? swirlTerms[i] : (byte) 2);
        }
        for (int k = 1; brightMasks != null && k < brightMasks.length; k++) {
            for (int i = 0; i < 256; i++) {
                out.put(brightMasks[k][i] != 0 ? (byte) 255 : 0).put((byte) 0).put((byte) 0).put((byte) 255);
            }
        }
        out.flip();
        return out;
    }

    public static final int SWIRL_ROWS = 64;

    // must match WoofNative.COLORMAP_ROWS
    public static final int COLORMAP_ROWS = 34;

    public static int colourTableRows(byte[][] colormaps, byte[][] brightMasks) {
        return colormaps.length * COLORMAP_ROWS + 1 + SWIRL_ROWS + (brightMasks == null ? 0 : Math.max(0, brightMasks.length - 1));
    }

    public static ByteBuffer tranmapPixels(byte[] table) {
        final ByteBuffer out = ByteBuffer.allocateDirect(65536 * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 65536; i++) {
            out.put(table[i]).put((byte) 0).put((byte) 0).put((byte) 255);
        }
        out.flip();
        return out;
    }

    public static float[] clipMatrix(View v, int frameW, int frameH, int windowX, int windowY, boolean flipY) {
        final double sx = (double) v.width / frameW, ox = 2.0 * (windowX + v.width / 2.0) / frameW - 1;
        final double sy = (double) v.height / frameH, oy = 1 - 2.0 * (windowY + v.height / 2.0) / frameH;
        final float[] m = new float[16];
        final double f = flipY ? -1 : 1;
        for (int i = 0; i < 3; i++) {
            m[i * 4] = (float) (sx * v.rowX[i] + ox * v.rowW[i]);
            m[i * 4 + 1] = (float) (f * (sy * v.rowY[i] + oy * v.rowW[i]));
            m[i * 4 + 3] = v.rowW[i];
        }
        m[14] = NEAR;
        return m;
    }

    public static float[] worldParams(View v, int extraLight, int fixedRow, byte[][] colormaps, int viewColormap, int fuzzPos,
                                      float fuzzCell, int fuzzStyle, int swirlPhase) {
        final float[] p = new float[16];
        p[0] = (float) v.cos;
        p[1] = (float) v.sin;
        p[2] = extraLight;
        p[3] = fixedRow;
        p[4] = colormaps.length * COLORMAP_ROWS;
        p[5] = Math.floorMod(fuzzPos, 50);
        p[6] = fuzzCell;
        p[7] = (viewColormap < 0 || viewColormap >= colormaps.length ? 0 : viewColormap) * COLORMAP_ROWS;
        p[8] = fuzzStyle;
        p[12] = swirlPhase;
        return p;
    }

    public static float doomPixel(int targetH) {
        return Math.max(1f, targetH / 200f);
    }

    public static int fuzzStyle(Snapshot s) {
        return s.fuzzStyle;
    }

    public static int fuzzBlock(Snapshot s) {
        return fuzzStyle(s) <= 1 ? Math.max(1, s.videoHeight / 200) : 1;
    }

    public static float fuzzCell(Snapshot s, int targetH) {
        return s.videoHeight <= 0 ? targetH / 200f : (float) (fuzzBlock(s) * (double) targetH / s.videoHeight);
    }

    public static int tableRow(int attr, int row, int viewColormap, int colormaps) {
        final int tint = SceneBuffer.tintOf(attr);
        final int map = tint >= 0 && tint < colormaps ? tint : viewColormap >= 0 && viewColormap < colormaps ? viewColormap : 0;
        return map * COLORMAP_ROWS + row;
    }

    public static int fuzzPos(int gametic) {
        return Math.floorMod(gametic * 21 + 7, 50);
    }

    public static float[] skyParams(View v, SkyModel.Layer sky, int textureWidth, int colormapRow, Snapshot snap, boolean fade) {
        final float[] p = new float[16];
        p[0] = (float) v.cos;
        p[1] = (float) v.sin;
        p[2] = colormapRow;
        p[3] = sky.fades() ? fade ? 2 : 1 : 0;
        p[4] = sky.mid() / 65536f;
        p[5] = (float) (v.skyFocal * sky.iscale() / 65536.0);
        p[6] = (float) ((sky.turn() & 0xFFFFFFFFL) / 4294967296.0);
        p[7] = sky.scaleX() / 65536f;
        p[8] = textureWidth;
        p[9] = sky.height();
        p[10] = sky.fadeColor() + 256 * sky.bottomColor();
        if (snap != null && snap.linearSky && snap.viewWidth > 0) {
            p[11] = (float) (snap.projection / 65536.0 * snap.skySlope / (snap.viewWidth * 262144.0));
            p[12] = (float) (((v.angle + sky.turn()) & 0xFFFFFFFFL) / 4294967296.0);
            p[13] = v.rowW[0];
            p[14] = v.rowW[1];
            p[15] = v.rowW[2];
        }
        return p;
    }

    private GpuScene() {
    }
}
