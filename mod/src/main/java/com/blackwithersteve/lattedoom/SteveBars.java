package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.DoomBars;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.world.level.GameType;

public final class SteveBars {
    private static final int GREEN = 0xFF60FF60, BLUE = 0xFF60A0FF;
    private static boolean shownDoom;
    private static long shownAt;
    private static int shownHealth;
    private static boolean rose;

    public static boolean reseed() {
        final boolean doom = snap() != null;
        final long now = Util.getMillis();
        final boolean again = doom != shownDoom || doom && now - shownAt > 250;
        shownDoom = doom;
        shownAt = now;
        return again;
    }

    private static Snapshot snap() {
        if (!SteveHud.active()) {
            return null;
        }
        final WoofEngine e = Woof.engine();
        final Snapshot s = e == null ? null : e.snapshot();
        return s == null || s.demoPlayback ? null : s;
    }

    public static float health(float minecraft) {
        final Snapshot s = snap();
        if (s == null) {
            return minecraft;
        }
        final int health = DoomBars.health(s.playerHealth(s.displayPlayer));
        rose = health > shownHealth;
        shownHealth = health;
        return health;
    }

    public static boolean doom() {
        return snap() != null;
    }

    public static float absorption(float minecraft) {
        final Snapshot s = snap();
        return s == null ? minecraft : DoomBars.absorption(s.playerHealth(s.displayPlayer));
    }

    public static double maxHealth(double minecraft) {
        return snap() == null ? minecraft : DoomBars.MAX_HEALTH;
    }

    public static int armourHalves() {
        final Snapshot s = snap();
        return s == null ? 0 : DoomBars.armour(s.playerArmor(s.displayPlayer));
    }

    public static int armourTint() {
        final Snapshot s = snap();
        return s != null && s.playerArmorType(s.displayPlayer) >= 2 ? BLUE : GREEN;
    }

    public static String armourCount() {
        final Snapshot s = snap();
        final int armour = s == null ? 0 : s.playerArmor(s.displayPlayer);
        return armour > 200 ? Integer.toString(armour) : null;
    }

    public static int blink(int minecraft) {
        final Snapshot s = snap();
        return s == null ? minecraft : rose ? 10 : DoomBars.blink(s.playerDamageCount(s.displayPlayer), s.playerBonusCount(s.displayPlayer));
    }

    public static boolean canHurt(boolean minecraft) {
        return minecraft || creativeLevel();
    }

    public static boolean creativeLevel() {
        final Minecraft mc = Minecraft.getInstance();
        return snap() != null && mc.gameMode != null && mc.gameMode.getPlayerMode() == GameType.CREATIVE;
    }

    private SteveBars() {
    }
}
