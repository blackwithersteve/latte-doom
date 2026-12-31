package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelShots;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// on a dedicated server; EntityMoveMixin has a player's own too
@Mixin(Entity.class)
public abstract class GroundMoveMixin {
    @Shadow
    private Vec3 collide(Vec3 movement) {
        throw new AssertionError();
    }

    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 lattedoom$levelFirst(Entity self, Vec3 movement) {
        return collide(LevelShots.clip(self, movement));
    }
}
