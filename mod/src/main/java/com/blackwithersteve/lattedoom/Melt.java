package com.blackwithersteve.lattedoom;

import java.util.Random;

public final class Melt {
    public static final int ROWS = 200;
    private int[] prev, cur;
    private boolean done;

    public Melt(int columns, long seed) {
        final Random rnd = new Random(seed);
        cur = new int[Math.max(1, columns)];
        cur[0] = -(rnd.nextInt(256) % 16);
        for (int i = 1; i < cur.length; i++) {
            final int r = (rnd.nextInt(256) % 3) - 1;
            cur[i] = cur[i - 1] + r;
            if (cur[i] > 0) {
                cur[i] = 0;
            } else if (cur[i] == -16) {
                cur[i] = -15;
            }
        }
        prev = cur.clone();
    }

    public void tic() {
        final int[] t = prev;
        prev = cur;
        cur = t;
        boolean moving = false;
        for (int c = 0; c < cur.length; c++) {
            if (prev[c] < 0) {
                cur[c] = prev[c] + 1;
                moving = true;
            } else if (prev[c] < ROWS) {
                cur[c] = Math.min(prev[c] + (prev[c] < 16 ? prev[c] + 1 : 8), ROWS);
                moving = true;
            } else {
                cur[c] = ROWS;
            }
        }
        done = !moving;
    }

    public boolean done() {
        return done;
    }

    public int columns() {
        return cur.length;
    }

    public int drop(int c, double frac) {
        // FixedToInt(LerpFixed(prev, cur)) rounds toward minus infinity
        return (int) Math.floor(prev[c] + (cur[c] - prev[c]) * Math.max(0, Math.min(1, frac)));
    }
}
