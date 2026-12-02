package com.blackwithersteve.lattedoom.engine;

public final class FrameRate {
    private boolean seen;
    private int lastSerial;
    private int lastRows;

    public void present(WoofNative n, boolean fresh, int woofSerial, long nanos) {
        final boolean counts = fresh || !seen || woofSerial != lastSerial;
        seen = true;
        lastSerial = woofSerial;
        if (counts) {
            n.postFrame(Math.floorDiv(nanos, 1000L));
        }
    }

    public void levelShown(WoofNative n, long lastWorkNanos, int rows) {
        if (lastRows > 0 && lastWorkNanos > 0) {
            n.postFrameTime(Math.max(1, lastWorkNanos / 1000L), lastRows);
        }
        lastRows = rows;
    }
}
