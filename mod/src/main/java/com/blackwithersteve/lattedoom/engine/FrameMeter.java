package com.blackwithersteve.lattedoom.engine;

public final class FrameMeter {
    public static final long WINDOW = 4_000_000_000L, RECENT = 500_000_000L, REFRESH = 250_000_000L, GAP = 1_000_000_000L;
    public static final int MOST = 1 << 14;

    public record Numbers(int recent, long recentNanos, int frames, long windowNanos, long p99, long p999, long min, long max,
                          int since, long sinceNanos, long sceneNanos) {
        public double fps() {
            return recent * 1e9 / recentNanos;
        }

        public double avg() {
            return frames * 1e9 / windowNanos;
        }

        public double low1() {
            return 1e9 / p99;
        }

        public double low01() {
            return 1e9 / p999;
        }

        public double frameMillis() {
            return sinceNanos / 1e6 / since;
        }

        public double sceneMillis() {
            return sceneNanos / 1e6 / since;
        }

        public double minecraftMillis() {
            return Math.max(0, frameMillis() - sceneMillis());
        }
    }

    private final long[] ends = new long[MOST], took = new long[MOST], order = new long[MOST];
    private int oldest, count, since;
    private boolean started;
    private long last, refreshedAt, sceneAt, sinceNanos;
    private Numbers numbers;

    public void restart() {
        started = false;
        count = 0;
        numbers = null;
    }

    public boolean frame(long now, long sceneTotal) {
        if (!started || now < last || now - last > GAP) {
            restart();
            started = true;
            last = refreshedAt = now;
            sceneAt = sceneTotal;
            since = 0;
            sinceNanos = 0;
            return false;
        }
        if (now == last) {
            return false;
        }
        final long t = now - last;
        last = now;
        if (count == MOST) {
            oldest = (oldest + 1) % MOST;
            count--;
        }
        final int at = (oldest + count) % MOST;
        ends[at] = now;
        took[at] = t;
        count++;
        while (ends[oldest] <= now - WINDOW) {
            oldest = (oldest + 1) % MOST;
            count--;
        }
        since++;
        sinceNanos += t;
        if (numbers != null && now - refreshedAt < REFRESH) {
            return false;
        }
        refresh(now, sceneTotal);
        return true;
    }

    private void refresh(long now, long sceneTotal) {
        int recent = 0;
        long recentNanos = 0, windowNanos = 0, min = Long.MAX_VALUE, max = 0;
        for (int k = 0; k < count; k++) {
            final int i = (oldest + k) % MOST;
            final long t = took[i];
            order[k] = t;
            windowNanos += t;
            min = Math.min(min, t);
            max = Math.max(max, t);
            if (ends[i] > now - RECENT) {
                recent++;
                recentNanos += t;
            }
        }
        final int r99 = rank(count, 99, 100), r999 = rank(count, 999, 1000);
        final long p99 = select(order, 0, count, r99);
        final long p999 = select(order, r99, count, r999);
        numbers = new Numbers(recent, recentNanos, count, windowNanos, p99, p999, min, max, since, sinceNanos, sceneTotal - sceneAt);
        refreshedAt = now;
        sceneAt = sceneTotal;
        since = 0;
        sinceNanos = 0;
    }

    private static int rank(int n, int part, int whole) {
        return (int) (((long) n * part + whole - 1) / whole) - 1;
    }

    private static long select(long[] a, int from, int to, int k) {
        int l = from, m = to - 1;
        while (l < m) {
            final long x = a[k];
            int i = l, j = m;
            do {
                while (a[i] < x) {
                    i++;
                }
                while (x < a[j]) {
                    j--;
                }
                if (i <= j) {
                    final long s = a[i];
                    a[i] = a[j];
                    a[j] = s;
                    i++;
                    j--;
                }
            } while (i <= j);
            if (j < k) {
                l = i;
            }
            if (k < i) {
                m = j;
            }
        }
        return a[k];
    }

    public Numbers numbers() {
        return numbers;
    }

    public int graph(long[] into) {
        for (int k = 0; k < count; k++) {
            into[k] = took[(oldest + k) % MOST];
        }
        return count;
    }
}
