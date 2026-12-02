package com.blackwithersteve.lattedoom;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

public final class SteveSpoils {
    private static final int CHAINSAW = 9;
    // LATTE_PACT_*, set by the client each tick
    public static volatile int pact;
    static final int SWIFT = 1, THICK = 2, NIGHT = 3, LEAN = 4, ECHOES = 5, GLASS = 6;

    private record Give(Item item, int least, int most) {
    }

    // in latte_api.h's SALVAGE order
    private static final Give[][] SALVAGE = {
        {new Give(Items.IRON_NUGGET, 2, 4)},
        {new Give(Items.IRON_NUGGET, 6, 9), new Give(Items.GUNPOWDER, 1, 1)},
        {new Give(Items.GUNPOWDER, 1, 1), new Give(Items.IRON_NUGGET, 1, 2)},
        {new Give(Items.GUNPOWDER, 3, 5), new Give(Items.IRON_NUGGET, 3, 5)},
        {new Give(Items.GUNPOWDER, 1, 2), new Give(Items.IRON_NUGGET, 2, 2)},
        {new Give(Items.TNT, 1, 1), new Give(Items.GUNPOWDER, 2, 4), new Give(Items.IRON_INGOT, 1, 1)},
        {new Give(Items.REDSTONE, 2, 4)},
        {new Give(Items.REDSTONE, 8, 12), new Give(Items.GLOWSTONE_DUST, 2, 4)},
        {new Give(Items.LEATHER, 3, 5), new Give(Items.STRING, 2, 4)},
        {new Give(Items.IRON_INGOT, 3, 3), new Give(Items.IRON_CHAIN, 1, 2)},
        {new Give(Items.IRON_INGOT, 2, 3), new Give(Items.GUNPOWDER, 1, 2), new Give(Items.OAK_PLANKS, 2, 4)},
        {new Give(Items.IRON_INGOT, 4, 5), new Give(Items.GUNPOWDER, 2, 3), new Give(Items.OAK_PLANKS, 2, 3)},
        {new Give(Items.IRON_INGOT, 5, 6), new Give(Items.REDSTONE, 2, 2), new Give(Items.GUNPOWDER, 2, 2)},
        {new Give(Items.IRON_INGOT, 6, 6), new Give(Items.TNT, 1, 2), new Give(Items.REDSTONE, 2, 2)},
        {new Give(Items.GOLD_INGOT, 3, 4), new Give(Items.REDSTONE, 6, 8), new Give(Items.GLOWSTONE_DUST, 3, 3),
            new Give(Items.QUARTZ, 2, 2)},
        {new Give(Items.DIAMOND, 2, 3), new Give(Items.GOLD_INGOT, 4, 4), new Give(Items.EMERALD, 1, 1),
            new Give(Items.REDSTONE_BLOCK, 1, 1)},
    };

    private static final Give[] COMMON = {new Give(Items.IRON_NUGGET, 4, 8), new Give(Items.GUNPOWDER, 1, 3),
        new Give(Items.REDSTONE, 2, 5), new Give(Items.COAL, 2, 4)};
    private static final Give[] UNCOMMON = {new Give(Items.IRON_INGOT, 1, 2), new Give(Items.GOLD_NUGGET, 3, 6),
        new Give(Items.GLOWSTONE_DUST, 1, 3), new Give(Items.LAPIS_LAZULI, 2, 4)};
    private static final Give[] RARE = {new Give(Items.GOLD_INGOT, 1, 2), new Give(Items.EMERALD, 1, 1),
        new Give(Items.DIAMOND, 1, 1)};

    private static final Give[] SMALL = {new Give(Items.APPLE, 1, 1), new Give(Items.BREAD, 1, 1), new Give(Items.CARROT, 1, 2),
        new Give(Items.BAKED_POTATO, 1, 1), new Give(Items.COOKIE, 2, 3), new Give(Items.COOKED_COD, 1, 1)};
    private static final Give[] MEDIUM = {new Give(Items.COOKED_PORKCHOP, 1, 2), new Give(Items.COOKED_BEEF, 1, 2),
        new Give(Items.COOKED_CHICKEN, 1, 2), new Give(Items.COOKED_MUTTON, 1, 2), new Give(Items.PUMPKIN_PIE, 1, 1)};
    private static final Give[] LARGE = {new Give(Items.GOLDEN_CARROT, 1, 2), new Give(Items.COOKED_BEEF, 2, 3),
        new Give(Items.RABBIT_STEW, 1, 1), new Give(Items.CAKE, 1, 1)};
    private static final Give[] BOSS = {new Give(Items.GOLDEN_APPLE, 1, 2)};

    private SteveSpoils() {
    }

    public static void salvage(ServerPlayer sp, int item, boolean dropped, boolean custom, double x, double y, double z) {
        final RandomSource r = sp.getRandom();
        final Give[] gives = custom ? draws(r, item >= CHAINSAW ? 2 : 1) : SALVAGE[item];
        for (Give g : gives) {
            final int n = g.least() + r.nextInt(g.most() - g.least() + 1), got = dropped ? Math.max(1, n / 2) : n;
            drop(sp.level(), new ItemStack(g.item(), finds() ? got * 2 : got), x, y, z, true);
        }
    }

    private static Give[] draws(RandomSource r, int count) {
        final Give[] out = new Give[count];
        for (int i = 0; i < count; i++) {
            final int roll = r.nextInt(100);
            final Give[] pool = roll < 75 ? COMMON : roll < 95 ? UNCOMMON : RARE;
            out[i] = pool[r.nextInt(pool.length)];
        }
        return out;
    }

    static boolean finds() {
        return pact == NIGHT || pact == LEAN;
    }

    static int experience(int health) {
        return health < 100 ? 3 : health < 500 ? 5 : health < 1000 ? 10 : health < 3000 ? 20 : 50;
    }

    public static int worth(int health) {
        return experience(health) * (pact == ECHOES ? 2 : 1);
    }

    static int level(ServerPlayer sp, ResourceKey<Enchantment> key) {
        return EnchantmentHelper.getItemEnchantmentLevel(sp.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key),
            sp.getMainHandItem());
    }

    public static void killed(ServerPlayer sp, int type, int health, double x, double y, double z) {
        final RandomSource r = sp.getRandom();
        final int looting = level(sp, Enchantments.LOOTING) + (pact == GLASS ? 1 : 0), food = pact == THICK ? 2 : 1;
        ExperienceOrb.award(sp.level(), new Vec3(x, y, z), worth(health));
        if (r.nextInt(100) < Math.min(100, (health < 100 ? 30 : health < 1000 ? 45 : 100) + 10 * looting)) {
            final int arrows = (health < 100 ? 1 + r.nextInt(3) : health < 1000 ? 2 + r.nextInt(4) : 4 + r.nextInt(5)) + r.nextInt(looting + 1);
            drop(sp.level(), new ItemStack(Items.ARROW, pact == SWIFT ? arrows * 2 : arrows), x, y, z, false);
        }
        final int chance = Math.min(100, (health < 100 ? 20 : health < 500 ? 30 : health < 1000 ? 45 : 100) + 10 * looting);
        if (r.nextInt(100) >= chance) {
            return;
        }
        final Give[] pool = health < 100 ? SMALL : health < 500 ? MEDIUM : health < 1000 ? LARGE : BOSS;
        final boolean undead = SteveStrike.kind(type) == SteveStrike.Kind.UNDEAD && r.nextInt(3) == 0;
        final Give g = undead ? new Give(Items.ROTTEN_FLESH, 1, 2) : pool[r.nextInt(pool.length)];
        drop(sp.level(), new ItemStack(g.item(), (g.least() + r.nextInt(g.most() - g.least() + 1) + r.nextInt(looting + 1)) * food), x, y,
            z, false);
        if (health >= 1000) {
            drop(sp.level(), new ItemStack(Items.COOKED_BEEF, (2 + r.nextInt(3)) * food), x, y, z, false);
            if (health >= 3000 && r.nextInt(10) == 0) {
                drop(sp.level(), new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), x, y, z, false);
            }
        }
    }

    public static void felled(ServerPlayer sp, int tree, double x, double y, double z) {
        final RandomSource r = sp.getRandom();
        final boolean big = tree == 2;
        drop(sp.level(), new ItemStack(Items.OAK_LOG, big ? 3 + r.nextInt(3) : 1 + r.nextInt(3)), x, y + 0.5, z, true);
        final int more = big ? r.nextInt(3) : 1 + r.nextInt(2);
        if (more > 0) {
            drop(sp.level(), new ItemStack(big ? Items.STICK : Items.CHARCOAL, more), x, y + 0.5, z, true);
        }
    }

    private static void drop(ServerLevel level, ItemStack stack, double x, double y, double z, boolean now) {
        final ItemEntity e = new ItemEntity(level, x, y + 0.25, z, stack);
        if (now) {
            e.setNoPickUpDelay();
        } else {
            e.setDefaultPickUpDelay();
        }
        level.addFreshEntity(e);
    }

    public static void blocked(ServerPlayer sp, int damage) {
        final ItemStack shield = sp.getItemBlockingWith();
        final BlocksAttacks blocks = shield == null ? null : shield.get(DataComponents.BLOCKS_ATTACKS);
        if (blocks == null) {
            return;
        }
        blocks.hurtBlockingItem(sp.level(), shield, sp, sp.getUsedItemHand(), damage / (float) SteveStrike.SCALE);
        blocks.onBlocked(sp.level(), sp);
    }
}
