package com.blackwithersteve.lattedoom.scene;

public final class BlockRule {
    public static boolean hardware(Boolean startView, int renderer) {
        return startView != null ? startView : renderer != 0;
    }

    public static boolean ourView(boolean hardware, boolean steve, boolean passFailed) {
        return steve || hardware && !passFailed;
    }

    public static boolean blocksStand(boolean hardware, boolean ourView) {
        return hardware;
    }

    private BlockRule() {
    }
}
