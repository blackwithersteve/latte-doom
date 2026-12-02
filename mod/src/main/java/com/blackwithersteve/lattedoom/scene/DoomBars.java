package com.blackwithersteve.lattedoom.scene;

public final class DoomBars {
    public static final float MAX_HEALTH = 20;

    private static int div(int a, int b) {
        return (a + b - 1) / b;
    }

    public static int health(int doomHealth) {
        return div(Math.max(0, Math.min(doomHealth, 100)), 5);
    }

    public static int absorption(int doomHealth) {
        return div(Math.max(0, Math.min(doomHealth, 350) - 100), 5);
    }

    public static int armour(int doomArmour) {
        return div(Math.max(0, Math.min(doomArmour, 200)), 10);
    }

    public static int blink(int damageCount, int bonusCount) {
        return damageCount > 0 || bonusCount > 0 ? 10 : 0;
    }

    private DoomBars() {
    }
}
