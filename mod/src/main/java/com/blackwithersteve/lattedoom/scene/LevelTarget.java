package com.blackwithersteve.lattedoom.scene;

public final class LevelTarget {
    public static int[] size(int videoW, int videoH, int shownW, int shownH) {
        return new int[]{videoW, videoH};
    }

    public static boolean smoothThroughFrame(int levelW, int levelH, int frameW, int frameH) {
        return levelW == frameW && levelH == frameH;
    }

    private LevelTarget() {
    }
}
