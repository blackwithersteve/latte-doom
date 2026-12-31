package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelShots;
import com.blackwithersteve.lattedoom.SteveMove;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Entity.class)
public abstract class EntityMoveMixin {
    @Shadow
    private Vec3 collide(Vec3 movement) {
        throw new AssertionError();
    }

    @Shadow
    private void restituteMovementAfterCollisions(BlockState state, boolean x, boolean z, Vec3 collided) {
        throw new AssertionError();
    }

    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 lattedoom$levelFirst(Entity self, Vec3 movement) {
        final Vec3 doom = SteveMove.clip(self, movement);
        return SteveMove.collided(self, doom, collide(LevelShots.clip(self, doom)));
    }

    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;restituteMovementAfterCollisions(Lnet/minecraft/world/level/block/state/BlockState;ZZLnet/minecraft/world/phys/Vec3;)V"))
    private void lattedoom$alongWalls(Entity self, BlockState state, boolean x, boolean z, Vec3 collided) {
        final Vec3 before = self.getDeltaMovement();
        restituteMovementAfterCollisions(state, x, z, collided);
        SteveMove.keepAlong(self, before, collided);
    }
}
