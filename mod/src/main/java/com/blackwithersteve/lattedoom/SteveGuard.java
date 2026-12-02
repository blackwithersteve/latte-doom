package com.blackwithersteve.lattedoom;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;

public final class SteveGuard {
    public static final int MOST_RANK = 6;
    // LATTE_GUARD_* kinds
    public static final int PROJECTILE = 1, BLAST = 2, FIRE = 4;
    public static final AttachmentType<Integer> VITALITY = rank("vitality"), PLATING = rank("plating");
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static AttachmentType<Integer> rank(String name) {
        return AttachmentRegistry.create(Identifier.fromNamespaceAndPath("lattedoom", name),
            b -> b.persistent(Codec.INT).copyOnDeath().syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));
    }

    // loading the class registers the ranks
    static void init() {
    }

    public static int[] guard(Player p) {
        final HolderLookup.RegistryLookup<Enchantment> reg = p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        int any = 0, projectile = 0, blast = 0, fire = 0;
        for (EquipmentSlot slot : ARMOUR) {
            final ItemStack s = p.getItemBySlot(slot);
            any += level(reg, Enchantments.PROTECTION, s);
            projectile += 2 * level(reg, Enchantments.PROJECTILE_PROTECTION, s);
            blast += 2 * level(reg, Enchantments.BLAST_PROTECTION, s);
            fire += 2 * level(reg, Enchantments.FIRE_PROTECTION, s);
        }
        final MobEffectInstance resistance = p.getEffect(MobEffects.RESISTANCE);
        return new int[]{p.getArmorValue(), (int) Math.round(p.getAttributeValue(Attributes.ARMOR_TOUGHNESS)), any, projectile, blast, fire,
            resistance == null ? 0 : resistance.getAmplifier() + 1};
    }

    private static int level(HolderLookup.RegistryLookup<Enchantment> reg, ResourceKey<Enchantment> key, ItemStack s) {
        return s.isEmpty() ? 0 : reg.get(key).map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, s)).orElse(0);
    }

    public static void wear(ServerPlayer sp, int doomDamage, int kind) {
        final DamageSource source = (kind & FIRE) != 0 ? sp.damageSources().inFire()
            : (kind & BLAST) != 0 ? sp.damageSources().explosion(null, null) : sp.damageSources().generic();
        final int by = Math.max(1, (int) (doomDamage / 5f / 4f));
        for (EquipmentSlot slot : ARMOUR) {
            final ItemStack s = sp.getItemBySlot(slot);
            final Equippable e = s.get(DataComponents.EQUIPPABLE);
            if (e != null && e.damageOnHurt() && s.isDamageableItem() && s.canBeHurtBy(source)) {
                s.hurtAndBreak(by, sp, slot);
            }
        }
    }

    private SteveGuard() {
    }
}
