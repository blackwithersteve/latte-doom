package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.DoomBars;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.GameType;

public final class SteveBars {
    private static final int GREEN = 0xFF60FF60, BLUE = 0xFF60A0FF;
    private static final Identifier BACKDROP = sprite("key_backdrop");
    // card_t's order: the keycards blue, yellow, red, then the skull keys
    private static final Identifier[] KEYS = {sprite("blue_key"), sprite("yellow_key"), sprite("red_key"),
        sprite("blue_key_skull"), sprite("yellow_key_skull"), sprite("red_key_skull")};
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

    private static Identifier sprite(String name) {
        return Identifier.fromNamespaceAndPath("lattedoom", "hud/" + name);
    }

    // keycards left of the hotbar, skull keys right, past the offhand slot or the attack indicator
    public static void keys(GuiGraphicsExtractor g) {
        final Snapshot s = snap();
        final Minecraft mc = Minecraft.getInstance();
        final int keys = s == null || mc.player == null ? 0 : s.playerKeys(s.displayPlayer);
        if (keys == 0) {
            return;
        }
        final boolean rightHanded = mc.player.getMainArm() == HumanoidArm.RIGHT;
        final int slot = mc.player.getOffhandItem().isEmpty() ? 0 : 29;
        final boolean meter = mc.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR;
        final int mid = g.guiWidth() / 2, y = g.guiHeight() - 22;
        final int[] x = {mid - 91 - (rightHanded ? slot : meter ? 22 : 0) - 10, mid + 91 + (rightHanded ? meter ? 24 : 0 : slot) + 2};
        for (int side = 0; side < 2; side++) {
            final int held = keys >> side * 3 & 7;
            if (held == 0) {
                continue;
            }
            g.blitSprite(RenderPipelines.GUI_TEXTURED, BACKDROP, x[side], y, 8, 22);
            for (int k = 0; k < 3; k++) {
                if ((held >> k & 1) != 0) {
                    g.blitSprite(RenderPipelines.GUI_TEXTURED, KEYS[side * 3 + k], x[side] + 1, y + 1 + 7 * k, 6, 6);
                }
            }
        }
    }

    private SteveBars() {
    }
}
