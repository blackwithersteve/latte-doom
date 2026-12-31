package com.blackwithersteve.lattedoom;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.Level;

public final class SteveStrike {
    public static final int SCALE = 5;

    public enum Kind { PLAIN, UNDEAD, SPIDER }

    // doom: in DOOM's health
    public record Hit(float damage, int fireTicks, int doom) {
    }

    // on the client a hurt is Minecraft's guess at a hit and carries no damage
    public interface Hurt {
        void hurt(boolean server, float amount);
    }

    private SteveStrike() {
    }

    public static int doom(Player by, float damage) {
        final double dealt = SteveSpoils.rules(by).damageDealt;
        return damage <= 0 || dealt <= 0 ? 0 : Math.max(1, (int) Math.round(damage * SCALE * dealt));
    }

    public static Kind kind(int doomType) {
        return switch (doomType) {
            case 1, 2, 5, 10, 18 -> Kind.UNDEAD;
            case 19, 20 -> Kind.SPIDER;
            default -> Kind.PLAIN;
        };
    }

    public static Hit swing(ServerPlayer player, Kind kind, double x, double y, double z) {
        final float[] hurt = {0};
        final LivingEntity standIn = standIn(player.level(), kind, x, y, z, (server, amount) -> hurt[0] += amount);
        final LivingEntity before = player.getLastHurtMob();
        player.attack(standIn);
        player.setLastHurtMob(before);
        return new Hit(hurt[0], standIn.getRemainingFireTicks(), doom(player, hurt[0]));
    }

    public static LivingEntity standIn(Level level, Kind kind, double x, double y, double z, Hurt hurt) {
        final LivingEntity standIn = switch (kind) {
            case UNDEAD -> new Zombie(EntityTypes.ZOMBIE, level) {
                @Override
                public boolean hurtServer(ServerLevel at, DamageSource source, float amount) {
                    return took(this, hurt, amount);
                }

                @Override
                public boolean hurtClient(DamageSource source) {
                    return guessed(hurt);
                }
            };
            case SPIDER -> new Spider(EntityTypes.SPIDER, level) {
                @Override
                public boolean hurtServer(ServerLevel at, DamageSource source, float amount) {
                    return took(this, hurt, amount);
                }

                @Override
                public boolean hurtClient(DamageSource source) {
                    return guessed(hurt);
                }
            };
            case PLAIN -> new Pig(EntityTypes.PIG, level) {
                @Override
                public boolean hurtServer(ServerLevel at, DamageSource source, float amount) {
                    return took(this, hurt, amount);
                }

                @Override
                public boolean hurtClient(DamageSource source) {
                    return guessed(hurt);
                }
            };
        };
        standIn.getAttribute(Attributes.MAX_HEALTH).setBaseValue(Double.MAX_VALUE);
        standIn.setHealth(standIn.getMaxHealth());
        standIn.setPos(x, y, z);
        return standIn;
    }

    private static boolean took(LivingEntity standIn, Hurt hurt, float amount) {
        hurt.hurt(true, amount);
        standIn.setHealth(standIn.getHealth() - amount);
        return true;
    }

    private static boolean guessed(Hurt hurt) {
        hurt.hurt(false, 0);
        return true;
    }
}
