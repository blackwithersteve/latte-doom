package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelShots;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;

@Mixin(AbstractArrow.class)
public abstract class ArrowShotMixin {
    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult lattedoom$doomFaces(Level level, ClipContext clip, Operation<BlockHitResult> original) {
        return LevelShots.face((AbstractArrow) (Object) this, clip.getFrom(), clip.getTo(), original.call(level, clip));
    }

    @WrapOperation(method = "stepMoveAndHit", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;findHitEntities(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Ljava/util/Collection;"))
    private Collection<EntityHitResult> lattedoom$doomMonsters(AbstractArrow self, Vec3 from, Vec3 to,
                                                              Operation<Collection<EntityHitResult>> original) {
        return LevelShots.withMonsters(self, from, to, original.call(self, from, to));
    }
}
