package com.blackwithersteve.lattedoom;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public enum LevelMaterial {
    STONE(Blocks.STONE.defaultBlockState(), give(Items.COBBLESTONE, 1, 3),
        find(Items.COAL, 1, 3, 400), find(Items.FLINT, 1, 2, 200), find(Items.RAW_COPPER, 2, 4, 150), find(Items.RAW_IRON, 1, 2, 140),
        find(Items.REDSTONE, 2, 4, 50), find(Items.LAPIS_LAZULI, 2, 5, 40), find(Items.RAW_GOLD, 1, 1, 30), find(Items.EMERALD, 1, 1, 6),
        find(Items.DIAMOND, 1, 1, 4)),
    BRICK(Blocks.BRICKS.defaultBlockState(), give(Items.BRICK, 1, 3),
        find(Items.CLAY_BALL, 1, 3, 400), find(Items.FLINT, 1, 2, 200), find(Items.COAL, 1, 2, 200), find(Items.IRON_NUGGET, 2, 5, 150),
        find(Items.GOLD_NUGGET, 2, 4, 40), find(Items.EMERALD, 1, 1, 5), find(Items.DIAMOND, 1, 1, 3)),
    METAL(Blocks.IRON_BLOCK.defaultBlockState(), give(Items.IRON_NUGGET, 2, 5),
        find(Items.IRON_INGOT, 1, 2, 400), find(Items.COPPER_INGOT, 1, 3, 300), find(Items.REDSTONE, 1, 3, 150), find(Items.IRON_CHAIN, 1, 1, 60),
        find(Items.GOLD_INGOT, 1, 1, 60), find(Items.DIAMOND, 1, 1, 4), find(Items.NETHERITE_SCRAP, 1, 1, 2)),
    TECH(Blocks.IRON_BLOCK.defaultBlockState(), give(Items.REDSTONE, 1, 3),
        find(Items.IRON_NUGGET, 2, 5, 350), find(Items.QUARTZ, 1, 2, 250), find(Items.GOLD_NUGGET, 2, 4, 200), find(Items.GLOWSTONE_DUST, 1, 3, 100),
        find(Items.REPEATER, 1, 1, 50), find(Items.COMPARATOR, 1, 1, 30), find(Items.EMERALD, 1, 1, 5), find(Items.DIAMOND, 1, 1, 4)),
    WOOD(Blocks.OAK_PLANKS.defaultBlockState(), give(Items.OAK_PLANKS, 1, 3),
        find(Items.STICK, 2, 4, 450), find(Items.OAK_LOG, 1, 2, 250), find(Items.APPLE, 1, 1, 120), find(Items.PAPER, 1, 3, 100),
        find(Items.BOOK, 1, 1, 50), find(Items.GOLDEN_APPLE, 1, 1, 3)),
    MARBLE(Blocks.CALCITE.defaultBlockState(), give(Items.CALCITE, 1, 2),
        find(Items.QUARTZ, 1, 3, 400), find(Items.BONE_MEAL, 2, 4, 250), find(Items.AMETHYST_SHARD, 1, 2, 150), find(Items.LAPIS_LAZULI, 2, 4, 100),
        find(Items.GOLD_NUGGET, 3, 6, 80), find(Items.EMERALD, 1, 1, 6), find(Items.DIAMOND, 1, 1, 3)),
    FLESH(Blocks.NETHER_WART_BLOCK.defaultBlockState(), give(Items.ROTTEN_FLESH, 1, 2),
        find(Items.BONE, 1, 3, 400), find(Items.STRING, 1, 2, 250), find(Items.SPIDER_EYE, 1, 1, 150), find(Items.SLIME_BALL, 1, 2, 100),
        find(Items.NETHER_WART, 1, 2, 60), find(Items.FERMENTED_SPIDER_EYE, 1, 1, 30), find(Items.GHAST_TEAR, 1, 1, 5)),
    HELL(Blocks.NETHERRACK.defaultBlockState(), give(Items.NETHERRACK, 1, 3),
        find(Items.QUARTZ, 1, 3, 400), find(Items.GLOWSTONE_DUST, 1, 3, 200), find(Items.GOLD_NUGGET, 2, 5, 150), find(Items.MAGMA_CREAM, 1, 1, 150),
        find(Items.BLAZE_POWDER, 1, 1, 60), find(Items.GHAST_TEAR, 1, 1, 8), find(Items.NETHERITE_SCRAP, 1, 1, 2)),
    GLOW(Blocks.GLOWSTONE.defaultBlockState(), give(Items.GLOWSTONE_DUST, 1, 3),
        find(Items.REDSTONE, 1, 2, 400), find(Items.QUARTZ, 1, 2, 300), find(Items.GLOWSTONE, 1, 1, 200), find(Items.EMERALD, 1, 1, 5)),
    DIRT(Blocks.DIRT.defaultBlockState(), give(Items.DIRT, 1, 3),
        find(Items.WHEAT_SEEDS, 1, 2, 350), find(Items.FLINT, 1, 1, 200), find(Items.POTATO, 1, 1, 150), find(Items.CARROT, 1, 1, 150),
        find(Items.BEETROOT_SEEDS, 1, 2, 100), find(Items.PUMPKIN_SEEDS, 1, 1, 50), find(Items.EMERALD, 1, 1, 3), find(Items.DIAMOND, 1, 1, 2));

    public static final int FIND_CHANCE = 30;
    private static final Pattern NONE = Pattern.compile("F_SKY.*|(NUKAGE|FWATER|SWATER|LAVA|BLOOD|SLIME|[BS]FALL).*");
    private static final Look[] LOOKS = {
        new Look(GLOW, "(LITE|TLITE|TEKLITE|GRNLITE|BRICKLIT|CRATELIT|EXITSIGN|GATE).*|CEIL1_[23]|CEIL3_[46]|FLAT2|FLAT17|FLOOR1_7"),
        new Look(TECH, "(COMP|PLANET|SPACEW).*"),
        new Look(WOOD, "(WOOD|PANEL|PANBOOK|PANBORD|PANBLACK|PANBLUE|PANRED|PANCASE|CRAT|BIGDOOR[5-7]).*|FLAT5_[125]"),
        new Look(FLESH, "(SKIN|SK_|SKSNAKE|SKSPINE|SKULWAL|SP_FACE|SP_DUDE|ZIMMER|BLOD|SLOPPY|SFLR[67]|DBRAIN|ZZZFACE).*"),
        new Look(HELL, "(FIRE|ROCKRED|SP_HOT|DEM1).*|RROCK0[5-8]"),
        new Look(MARBLE, "(MARB|GST).*"),
        new Look(BRICK, "(BRICK|BIGBRIK|BRNSMAL|BRNBIG|BRWINDOW|ZZWOLF).*"),
        new Look(DIRT, "(GRASS|FLAT10).*|MFLR8_4"),
        new Look(METAL, "(METAL|SUPPORT|DOOR|BIGDOOR|SPCDOOR|EXITDOOR|ZDOOR|PLAT|STEP|TEK|SILVER|SHAWN|PIPE|BROWNPIP|BRONZE|MIDBARS"
            + "|MIDGRATE|MIDBRONZ|CEIL|MFLR|CONS|MODWALL|STARTAN|STARBR|STARG|SW[12]|NUKE|SLAD).*")};

    private record Give(Item item, int least, int most, int weight) {
    }

    private record Look(LevelMaterial material, Pattern names) {
        Look(LevelMaterial material, String names) {
            this(material, Pattern.compile(names));
        }
    }

    private final BlockState block;
    private final Give base;
    private final Give[] finds;
    private final int total;

    LevelMaterial(BlockState block, Give base, Give... finds) {
        this.block = block;
        this.base = base;
        this.finds = finds;
        int sum = 0;
        for (Give g : finds) {
            sum += g.weight();
        }
        this.total = sum;
    }

    private static Give give(Item item, int least, int most) {
        return new Give(item, least, most, 0);
    }

    private static Give find(Item item, int least, int most, int weight) {
        return new Give(item, least, most, weight);
    }

    public BlockState block() {
        return block;
    }

    public List<ItemStack> roll(RandomSource r) {
        return roll(r, 0, false);
    }

    public List<ItemStack> roll(RandomSource r, int fortune, boolean twice) {
        final List<ItemStack> out = new ArrayList<>(List.of(stack(base, r)));
        if (r.nextInt(100) < FIND_CHANCE + 10 * fortune) {
            int at = r.nextInt(total);
            for (Give g : finds) {
                if ((at -= g.weight()) < 0) {
                    final ItemStack s = stack(g, r);
                    s.setCount(Math.min(s.getMaxStackSize(), s.getCount() * (Math.max(0, r.nextInt(fortune + 2) - 1) + 1) * (twice ? 2 : 1)));
                    out.add(s);
                    break;
                }
            }
        }
        return out;
    }

    private static ItemStack stack(Give g, RandomSource r) {
        return new ItemStack(g.item(), g.least() + r.nextInt(g.most() - g.least() + 1));
    }

    public static LevelMaterial of(String name) {
        final String n = name.toUpperCase(Locale.ROOT);
        if (n.isEmpty() || n.equals("-") || NONE.matcher(n).matches()) {
            return null;
        }
        for (Look look : LOOKS) {
            if (look.names().matcher(n).matches()) {
                return look.material();
            }
        }
        return STONE;
    }

    public void mined(ServerPlayer sp, BlockPos pos, double x, double y, double z) {
        sp.getMainHandItem().mineBlock(sp.level(), block, pos, sp);
        sp.causeFoodExhaustion(0.005f);
        final boolean bare = !sp.hasCorrectToolForDrops(block);
        for (ItemStack stack : bare ? List.of(new ItemStack(base.item(), 1))
            : roll(sp.getRandom(), SteveSpoils.level(sp, Enchantments.FORTUNE), SteveSpoils.finds())) {
            final ItemEntity e = new ItemEntity(sp.level(), x, y, z, stack);
            e.setDefaultPickUpDelay();
            sp.level().addFreshEntity(e);
        }
    }
}
