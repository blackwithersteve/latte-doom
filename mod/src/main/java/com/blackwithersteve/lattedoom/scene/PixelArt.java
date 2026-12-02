package com.blackwithersteve.lattedoom.scene;

public final class PixelArt {
    public static boolean applies(int video, int w, int h, int shownW, int shownH) {
        return (video & com.blackwithersteve.lattedoom.engine.WoofNative.VIDEO_SMOOTH) != 0 && (w != shownW || h != shownH);
    }

    private PixelArt() {
    }
}
