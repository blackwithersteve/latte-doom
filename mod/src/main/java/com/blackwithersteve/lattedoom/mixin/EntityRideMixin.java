package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMove;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntityRenderer.class)
public abstract class EntityRideMixin {
    @Redirect(method = "extractRenderState", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;yOld:D", ordinal = 0))
    private double lattedoom$oldEnd(Entity self) {
        return SteveMove.modelOld(self, self.yOld);
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getY()D", ordinal = 0))
    private double lattedoom$newEnd(Entity self) {
        return SteveMove.modelNew(self, self.getY());
    }
}
