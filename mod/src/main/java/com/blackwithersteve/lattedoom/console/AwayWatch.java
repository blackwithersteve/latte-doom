package com.blackwithersteve.lattedoom.console;

public final class AwayWatch {
    public static final int TICKS = 40;
    private static final double JUMP = 8;

    private int left;
    private Object world;
    private double x, y, z;

    public void sent(Object world, double x, double y, double z) {
        left = TICKS;
        at(world, x, y, z);
    }

    public boolean tick(Object world, double x, double y, double z) {
        if (left <= 0) {
            return false;
        }
        left--;
        final double dx = x - this.x, dy = y - this.y, dz = z - this.z;
        final boolean away = world != this.world || dx * dx + dy * dy + dz * dz > JUMP * JUMP;
        at(world, x, y, z);
        if (away) {
            left = 0;
        }
        return away;
    }

    private void at(Object world, double x, double y, double z) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }
}
