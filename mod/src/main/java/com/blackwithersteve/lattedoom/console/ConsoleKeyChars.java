package com.blackwithersteve.lattedoom.console;

import java.text.Normalizer;

public final class ConsoleKeyChars {
    private static final String ACCENTS = "^`´~¨";
    private static final int[] MARKS = {0x302, 0x300, 0x301, 0x303, 0x308};

    private boolean own, residue, spaceNext, window, windowChar, live;
    private int keyChar = -1, liveFor = -1;

    public void consoleKey(String name) {
        final int k = single(name);
        endWindow();
        window = !(own && k == keyChar) && !residue;
        windowChar = false;
        own = true;
        spaceNext = false;
        keyChar = k;
        residue = accent(k);
    }

    public void consoleKeyGone(String name) {
        endWindow();
        own = false;
        spaceNext = false;
        keyChar = single(name);
        residue = accent(keyChar) && !(live && liveFor == keyChar);
    }

    public void consoleKeyUp() {
        endWindow();
        own = false;
    }

    public void otherKey(boolean space) {
        endWindow();
        own = false;
        spaceNext = space;
    }

    public int filter(int cp) {
        if (own) {
            residue = false;
            windowChar |= window;
            return -1;
        }
        if (!residue) {
            return cp;
        }
        residue = false;
        if (ACCENTS.indexOf(cp) >= 0) {
            return spaceNext ? ' ' : -1;
        }
        final String d = Normalizer.normalize(Character.toString(cp), Normalizer.Form.NFD);
        if (d.codePointCount(0, d.length()) == 2) {
            final int mark = d.codePointAt(d.offsetByCodePoints(0, 1));
            for (int m : MARKS) {
                if (m == mark) {
                    return d.codePointAt(0);
                }
            }
        }
        return cp;
    }

    private void endWindow() {
        if (window) {
            live = windowChar;
            liveFor = keyChar;
            window = false;
        }
    }

    private static boolean accent(int k) {
        return k >= 0 && ACCENTS.indexOf(k) >= 0;
    }

    private static int single(String name) {
        return name != null && !name.isEmpty() && name.codePointCount(0, name.length()) == 1 ? name.codePointAt(0) : -1;
    }
}
