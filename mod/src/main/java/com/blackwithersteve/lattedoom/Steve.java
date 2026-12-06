package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.scene.FreeCamera;

final class Steve {
    private static volatile boolean on;
    private static FreeCamera.Anchor anchor;
    private static int anchorEpoch;

    static boolean on() {
        return on;
    }

    static void on(boolean out) {
        on = out;
    }

    static boolean pinned() {
        return anchor != null;
    }

    static FreeCamera.Anchor anchor() {
        return anchor;
    }

    static int anchorEpoch() {
        return anchorEpoch;
    }

    static void pin(FreeCamera.Anchor a, int epoch) {
        anchor = a;
        anchorEpoch = epoch;
    }

    static void unpin() {
        anchor = null;
    }

    private Steve() {
    }
}
