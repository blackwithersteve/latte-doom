package com.blackwithersteve.lattedoom.engine;

public final class GpuTimes {
    public static final int START = 0, OCCLUSION = 1, OCCLUDED = 2, DRAWN = 3, END = 4, STAMPS = 5, FRAMES = 6;
    private static final int NEEDED = 1 << START | 1 << DRAWN | 1 << END, OCCLUDING = 1 << OCCLUSION | 1 << OCCLUDED;

    public interface Stamps {
        void write(int index);

        long read(int index);
    }

    private final int[] marked = new int[FRAMES];
    private final long[] at = new long[STAMPS];
    private int slot = -1;
    private long scene, occlusion, bloom, total, frames;

    public void begin(Stamps s) {
        slot = (slot + 1) % FRAMES;
        read(s, slot);
        marked[slot] = 0;
        mark(s, START);
    }

    public void mark(Stamps s, int stamp) {
        s.write(slot * STAMPS + stamp);
        marked[slot] |= 1 << stamp;
    }

    private void read(Stamps s, int k) {
        final int m = marked[k];
        if ((m & NEEDED) != NEEDED) {
            return;
        }
        for (int i = 0; i < STAMPS; i++) {
            at[i] = (m & 1 << i) == 0 ? 0 : s.read(k * STAMPS + i);
            if (at[i] < 0) {
                return;
            }
        }
        final long occluded = (m & OCCLUDING) == OCCLUDING ? at[OCCLUDED] - at[OCCLUSION] : 0;
        total += at[END] - at[START];
        occlusion += occluded;
        scene += at[DRAWN] - at[START] - occluded;
        bloom += at[END] - at[DRAWN];
        frames++;
    }

    public long frames() {
        return frames;
    }

    public long total() {
        return total;
    }

    public long scene() {
        return scene;
    }

    public long occlusion() {
        return occlusion;
    }

    public long bloom() {
        return bloom;
    }
}
