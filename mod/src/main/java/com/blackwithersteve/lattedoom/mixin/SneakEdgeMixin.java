package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMove;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Player.class)
public abstract class SneakEdgeMixin {
    @Shadow
    private boolean canFallAtLeast(double deltaX, double deltaZ, double minHeight) {
        throw new AssertionError();
    }

    // three calls in maybeBackOffFromEdge and one in isAboveGround
    @Redirect(method = {"maybeBackOffFromEdge(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/MoverType;)Lnet/minecraft/world/phys/Vec3;",
        "isAboveGround(F)Z"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;canFallAtLeast(DDD)Z"),
        require = 4, allow = 4)
    private boolean lattedoom$doomLedge(Player self, double deltaX, double deltaZ, double minHeight) {
        return !SteveMove.ledgeHolds(self, deltaX, deltaZ, minHeight) && canFallAtLeast(deltaX, deltaZ, minHeight);
    }
}
