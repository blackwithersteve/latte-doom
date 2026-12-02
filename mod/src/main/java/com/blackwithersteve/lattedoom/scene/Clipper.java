package com.blackwithersteve.lattedoom.scene;

public final class Clipper {
    private static final long FULL = 0xFFFFFFFFL;
    private long[] lo = new long[64], hi = new long[64];
    private int n;

    public void clear() {
        n = 0;
    }

    public boolean open(int start, int end) {
        final long s = start & FULL, e = end & FULL;
        return s > e ? openRange(s, FULL) || openRange(0, e) : openRange(s, e);
    }

    public void close(int start, int end) {
        final long s = start & FULL, e = end & FULL;
        if (s > e) {
            closeRange(s, FULL);
            closeRange(0, e);
        } else {
            closeRange(s, e);
        }
    }

    public boolean allClosed() {
        return n == 1 && lo[0] == 0 && hi[0] == FULL;
    }

    // merged ranges never touch, so one range must hold all of [s, e]
    private boolean openRange(long s, long e) {
        int a = 0, b = n - 1;
        while (a <= b) {
            final int m = (a + b) >>> 1;
            if (hi[m] < s) {
                a = m + 1;
            } else if (lo[m] > s) {
                b = m - 1;
            } else {
                return hi[m] < e;
            }
        }
        return true;
    }

    private void closeRange(long s, long e) {
        int i = 0;
        while (i < n && hi[i] + 1 < s) {
            i++;
        }
        int j = i;
        while (j < n && lo[j] <= e + 1) {
            s = Math.min(s, lo[j]);
            e = Math.max(e, hi[j]);
            j++;
        }
        final int removed = j - i;
        if (removed == 0) {
            if (n == lo.length) {
                lo = java.util.Arrays.copyOf(lo, n * 2);
                hi = java.util.Arrays.copyOf(hi, n * 2);
            }
            System.arraycopy(lo, i, lo, i + 1, n - i);
            System.arraycopy(hi, i, hi, i + 1, n - i);
            n++;
        } else if (removed > 1) {
            System.arraycopy(lo, j, lo, i + 1, n - j);
            System.arraycopy(hi, j, hi, i + 1, n - j);
            n -= removed - 1;
        }
        lo[i] = s;
        hi[i] = e;
    }
}
