package com.blackwithersteve.lattedoom.mixin;

import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ThrownTrident.class)
public interface TridentAccess {
    @Accessor("dealtDamage")
    boolean lattedoom$dealtDamage();
}
