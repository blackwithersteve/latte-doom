package com.blackwithersteve.lattedoom.scene;

public final class SteveButtons {
    public static final int ATTACK = 1, USE = 2;
    private boolean attackHeld;

    public int level(boolean attack, boolean use) {
        attackHeld = attack;
        return use ? USE : 0;
    }

    public int screen(boolean attack, boolean use) {
        if (!attack) {
            attackHeld = false;
        }
        return (attack && !attackHeld ? ATTACK : 0) | (use ? USE : 0);
    }

    public void clear() {
        attackHeld = false;
    }
}
