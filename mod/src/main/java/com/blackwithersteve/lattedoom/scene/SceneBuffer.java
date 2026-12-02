package com.blackwithersteve.lattedoom.scene;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SceneBuffer {
    public static final int WALL = 0, FLAT = 1, SKY = 2, SPRITE = 3;
    public static final int MASKED = 1 << 10, SWIRL = 1 << 13, PADS = 1 << 14, PADS_DOWN = 1 << 15, FULLBRIGHT = 1 << 16;

    public static int tint(int colormap) {
        return colormap < 0 || colormap > 126 ? 0 : (colormap + 1) << 17;
    }

    public static int bright(int id) {
        return (id & 0xFF) << 24;
    }

    public static int tintOf(int attr) {
        return ((attr >> 17) & 127) - 1;
    }
    public static final int FUZZ = -1;
    public static final int BLEED = -2;
    public static final int PAINT = -3, COVER = -4;

    public static int spriteId(int lump, int translation) {
        return lump | translation << 20;
    }

    public static int attr(int kind, int light, int contrast, boolean masked) {
        return Math.max(0, Math.min(255, (light >> 4) + 8)) | (contrast + 1) << 8 | (masked ? MASKED : 0) | kind << 11;
    }

    public static final class Batch {
        public final int kind, id;
        public int through;
        public double depth;
        public boolean late;
        public double planeZ;
        public float[] data = new float[5 * 96];
        public int[] attr = new int[96];
        public int vertices;
        boolean listed;

        Batch(int kind, int id) {
            this.kind = kind;
            this.id = id;
        }

        void vertex(float x, float y, float z, float u, float v, int a) {
            if (vertices == attr.length) {
                attr = java.util.Arrays.copyOf(attr, vertices * 2);
                data = java.util.Arrays.copyOf(data, vertices * 10);
            }
            final int at = vertices * 5;
            data[at] = x;
            data[at + 1] = y;
            data[at + 2] = z;
            data[at + 3] = u;
            data[at + 4] = v;
            attr[vertices++] = a;
        }
    }

    private final Map<Long, Batch> all = new HashMap<>();
    public final List<Batch> used = new ArrayList<>();
    public final List<Batch> glass = new ArrayList<>();
    public final List<Batch> bleed = new ArrayList<>();
    public final List<Batch> paint = new ArrayList<>();
    private final List<Batch> paintSpare = new ArrayList<>();
    private final List<Batch> spare = new ArrayList<>();
    int[] packed = new int[6 * 96];

    public void begin() {
        unlist(used);
        walls.values().removeIf(b -> !b.listed);
        unlist(bleed);
        paintSpare.addAll(paint);
        paint.clear();
        spare.addAll(glass);
        glass.clear();
    }

    private static void unlist(List<Batch> batches) {
        for (Batch b : batches) {
            b.vertices = 0;
            b.listed = false;
        }
        batches.clear();
    }

    public Batch glass(int kind, int id, int through, double depth) {
        final Batch b = take(spare, kind, id);
        b.vertices = 0;
        b.through = through;
        b.depth = depth;
        glass.add(b);
        return b;
    }

    private static Batch take(List<Batch> pool, int kind, int id) {
        for (int i = pool.size() - 1; i >= 0; i--) {
            if (pool.get(i).id == id && pool.get(i).kind == kind) {
                return pool.remove(i);
            }
        }
        return new Batch(kind, id);
    }

    public void sortGlass() {
        glass.sort((a, b) -> Double.compare(a.depth, b.depth));
    }

    public Batch batch(int kind, int id) {
        return batch(kind, id, kind == SPRITE);
    }

    public Batch batch(int kind, int id, boolean late) {
        final Batch b = all.computeIfAbsent((long) kind << 34 | (late ? 1L << 32 : 0) | (id & 0xFFFFFFFFL), k -> new Batch(kind, id));
        b.late = late;
        return list(b, used);
    }

    private static Batch list(Batch b, List<Batch> into) {
        if (!b.listed) {
            b.listed = true;
            into.add(b);
        }
        return b;
    }

    private final Map<Long, Batch> walls = new HashMap<>();

    public Batch bleed(int pic, double h, double over) {
        final Batch b = walls.computeIfAbsent((long) pic << 32 | (Float.floatToIntBits((float) h) & 0xFFFFFFFFL),
            k -> new Batch(FLAT, pic));
        b.through = BLEED;
        b.planeZ = over;
        return list(b, bleed);
    }

    public Batch paint(int sky) {
        if (!paint.isEmpty() && paint.get(paint.size() - 1).id == sky) {
            return paint.get(paint.size() - 1);
        }
        final Batch b = take(paintSpare, SKY, sky);
        b.vertices = 0;
        paint.add(b);
        return b;
    }

    public int triangles() {
        int n = 0;
        for (List<Batch> l : List.of(used, paint, glass, bleed)) {
            for (Batch b : l) {
                n += b.vertices / 3;
            }
        }
        return n;
    }
}
