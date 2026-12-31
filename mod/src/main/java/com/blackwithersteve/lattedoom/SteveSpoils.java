package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.config.SteveConfig;
import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.coop.Games;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class SteveSpoils {
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");
    private static final int CHAINSAW = 9;
    public static volatile SteveLevel level = SteveConfig
        .load(name -> SteveConfig.DEFAULT.equals(name) ? SteveConfig.shipped() : null, null, null).level("", 4, null);
    // as the level began: its tally goes by them
    public static volatile SteveLevel started;

    public static SteveLevel rules(Player p) {
        final SteveLevel his = p instanceof ServerPlayer sp ? Games.rules(sp) : null;
        return his == null ? level : his;
    }

    public static boolean itemKnown(String text) {
        final int at = text.indexOf('[');
        final Identifier id = Identifier.tryParse((at < 0 ? text : text.substring(0, at)).trim());
        return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }

    // an item's text read against one server's registries; the server thread's alone
    private static final Map<String, Optional<ItemInput>> ITEMS = new HashMap<>();
    private static MinecraftServer itemsOf;

    private SteveSpoils() {
    }

    private static SteveLevel.Rng rng(RandomSource r) {
        return new SteveLevel.Rng() {
            @Override
            public int between(int least, int most) {
                return least + r.nextInt(most - least + 1);
            }

            @Override
            public double unit() {
                return r.nextDouble();
            }
        };
    }

    private static Optional<ItemInput> item(ServerLevel world, String text) {
        if (itemsOf != world.getServer()) {
            ITEMS.clear();
            itemsOf = world.getServer();
        }
        return ITEMS.computeIfAbsent(text, t -> {
            try {
                final StringReader reader = new StringReader(t);
                final ItemInput in = new ItemParser(world.registryAccess()).parse(reader);
                if (!reader.canRead()) {
                    return Optional.of(in);
                }
                LOG.warn("Steve's config: \"{}\" goes on after its item; nothing is given for it", t);
            } catch (CommandSyntaxException e) {
                LOG.warn("Steve's config: no item \"{}\" ({}); nothing is given for it", t, e.getMessage());
            }
            return Optional.empty();
        });
    }

    static List<ItemStack> stacks(ServerPlayer sp, SteveLevel.Drop d, double x, double y, double z) {
        final List<ItemStack> out = new ArrayList<>();
        if (d.lootTable()) {
            final Identifier id = Identifier.tryParse(d.item());
            if (id == null) {
                return out;
            }
            final LootTable table = sp.level().getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
            final LootParams params = new LootParams.Builder(sp.level()).withParameter(LootContextParams.ORIGIN, new Vec3(x, y, z))
                .withOptionalParameter(LootContextParams.THIS_ENTITY, sp).withLuck(sp.getLuck()).create(LootContextParamSets.CHEST);
            for (int i = 0; i < d.count(); i++) {
                out.addAll(table.getRandomItems(params));
            }
            return out;
        }
        final ItemInput in = item(sp.level(), d.item()).orElse(null);
        try {
            for (int left = d.count(); in != null && left > 0; ) {
                final ItemStack s = in.createItemStack(1);
                final int n = Math.min(left, s.getMaxStackSize());
                s.setCount(n);
                out.add(s);
                left -= n;
            }
        } catch (CommandSyntaxException e) {
            LOG.warn("Steve's config: \"{}\" makes no item ({})", d.item(), e.getMessage());
        }
        return out;
    }

    private static void give(ServerPlayer sp, List<SteveLevel.Drop> drops, double x, double y, double z, boolean now) {
        for (SteveLevel.Drop d : drops) {
            for (ItemStack s : stacks(sp, d, x, y, z)) {
                drop(sp.level(), s, x, y, z, now);
            }
        }
    }

    public static void salvage(ServerPlayer sp, int item, boolean dropped, boolean custom, double x, double y, double z) {
        if (item < 0 || item >= 16) {
            return;
        }
        final String name = custom ? item >= CHAINSAW ? "other_weapon" : "other_ammo" : SteveConfig.PICKUPS.get(item);
        give(sp, rules(sp).pickup(rng(sp.getRandom()), name, dropped), x, y, z, true);
    }

    static int level(ServerPlayer sp, ResourceKey<Enchantment> key) {
        return EnchantmentHelper.getItemEnchantmentLevel(sp.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key),
            sp.getMainHandItem());
    }

    public static void killed(ServerPlayer sp, SteveLevel.Monster monster, double x, double y, double z) {
        final RandomSource r = sp.getRandom();
        final SteveLevel.Kill kill = rules(sp).kill(rng(r), monster, level(sp, Enchantments.LOOTING));
        final int xp = (int) kill.xp() + (r.nextDouble() < kill.xp() - (int) kill.xp() ? 1 : 0);
        if (xp > 0) {
            ExperienceOrb.award(sp.level(), new Vec3(x, y, z), xp);
        }
        give(sp, kill.drops(), x, y, z, false);
    }

    public static void felled(ServerPlayer sp, int tree, double x, double y, double z) {
        give(sp, rules(sp).tree(rng(sp.getRandom()), tree == 2 ? "big_tree" : "burnt_tree"), x, y + 0.5, z, true);
    }

    // null: not mined
    public static BlockState block(SteveLevel level, String texture, int surface) {
        final String name = texture.toUpperCase(Locale.ROOT);
        final SteveLevel.Surface s = name.isEmpty() || name.equals("-") || name.startsWith("F_SKY") ? null : level.surface(name, surface);
        if (s == null) {
            return null;
        }
        final Identifier id = s.block() == null ? null : Identifier.tryParse(s.block());
        return (id == null ? Optional.<Block>empty() : BuiltInRegistries.BLOCK.getOptional(id)).orElse(Blocks.STONE).defaultBlockState();
    }

    // surface: SteveConfig.WALL, FLOOR or CEILING
    public static void mined(ServerPlayer sp, String texture, int surface, BlockState block, BlockPos pos, double x, double y, double z) {
        sp.getMainHandItem().mineBlock(sp.level(), block, pos, sp);
        sp.causeFoodExhaustion(0.005f);
        final boolean tool = sp.hasCorrectToolForDrops(block);
        final List<SteveLevel.Drop> drops = rules(sp).mine(rng(sp.getRandom()), texture, surface, tool, level(sp, Enchantments.FORTUNE));
        if (drops == null) {
            return;
        }
        for (SteveLevel.Drop d : drops) {
            for (ItemStack s : stacks(sp, d, x, y, z)) {
                final ItemEntity e = new ItemEntity(sp.level(), x, y, z, s);
                e.setDefaultPickUpDelay();
                sp.level().addFreshEntity(e);
            }
        }
    }

    public static List<ItemStack> tally(ServerPlayer sp, int before, int landed, int kills, int items, int secrets, boolean par) {
        final SteveLevel his = Games.rules(sp), lv = his != null ? his : started != null ? started : level;
        final int[] lines = lv.lines(kills, items, secrets, par);
        final int levels = due(lv, lines, landed) - due(lv, lines, before);
        if (levels > 0) {
            sp.giveExperienceLevels(levels);
        }
        final List<ItemStack> out = new ArrayList<>();
        for (SteveLevel.Reward r : lv.rewards()) {
            if (((landed & ~before) >> r.line() & 1) == 0 || !r.met(kills, items, secrets, par)) {
                continue;
            }
            for (SteveLevel.Drop d : lv.pay(rng(sp.getRandom()), r)) {
                for (ItemStack s : stacks(sp, d, sp.getX(), sp.getY(), sp.getZ())) {
                    out.add(s.copy());
                    sp.getInventory().placeItemBackInInventory(s);
                }
            }
        }
        return out;
    }

    private static int due(SteveLevel lv, int[] lines, int landed) {
        int sum = 0;
        for (int i = 0; i < lines.length; i++) {
            sum += (landed >> i & 1) != 0 ? lines[i] : 0;
        }
        return (landed & 8) != 0 ? lv.total(lines) : Math.min(sum, lv.total(lines));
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
