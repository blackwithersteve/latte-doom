package com.blackwithersteve.lattedoom.scene;

import java.util.ArrayList;
import java.util.List;

public final class WipeCut {
    public static final int NONE = 0, MELT = 1, CROSSFADE = 2, FIZZLE = 3;

    public record Piece(int x0, int y0, int x1, int y1, int srcY0) {
    }

    private final int kind, fade, screens;
    private final int oldX, oldY, oldW, oldH;
    private final int[] newRect = new int[4];
    private final List<Piece> pieces = new ArrayList<>();

    public WipeCut(int[] info) {
        kind = info[0];
        final int height = info[1];
        oldX = info[2];
        oldY = info[3];
        oldW = info[4];
        oldH = info[5];
        fade = info[6];
        System.arraycopy(info, 7, newRect, 0, 4);
        screens = info[11];
        final int blocks = info[12];
        for (int b = 0, at = 13; b < blocks && at + 2 < info.length; b++, at += 3) {
            final int drop = info[at + 2];
            if (drop < 0) {
                continue;
            }
            final int x0 = Math.max(info[at], oldX), x1 = Math.min(info[at + 1], oldX + oldW);
            final int y0 = oldY + drop, y1 = Math.min(oldY + oldH + drop, height);
            if (x1 > x0 && y1 > y0) {
                pieces.add(new Piece(x0, y0, x1, y1, oldY));
            }
        }
    }

    public int kind() {
        return kind;
    }

    public boolean marked() {
        return oldW > 0 && oldH > 0;
    }

    public int fade() {
        return fade;
    }

    public int screens() {
        return screens;
    }

    public int[] oldRect() {
        return new int[]{oldX, oldY, oldX + oldW, oldY + oldH};
    }

    public int[] newRect() {
        return new int[]{newRect[0], newRect[1], newRect[0] + newRect[2], newRect[1] + newRect[3]};
    }

    public boolean mixes() {
        return kind == CROSSFADE && screens != 0 || kind == FIZZLE;
    }

    public List<Piece> pieces() {
        return pieces;
    }

    public void punch(byte[] frame, int width, byte marker, int[] abgr) {
        for (Piece p : pieces) {
            for (int y = p.y0(); y < p.y1(); y++) {
                for (int x = p.x0(), at = y * width + x; x < p.x1(); x++, at++) {
                    if (frame[at] == marker) {
                        abgr[at] = 0;
                    }
                }
            }
        }
    }
}
