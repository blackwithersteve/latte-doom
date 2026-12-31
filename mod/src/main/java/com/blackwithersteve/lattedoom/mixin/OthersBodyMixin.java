package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.Coop;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

// Minecraft draws the name alone, over DOOM's body
@Mixin(EntityRenderDispatcher.class)
public abstract class OthersBodyMixin {
    @ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    private boolean lattedoom$notThereYet(boolean drawn, Entity entity) {
        return drawn && Coop.shown(entity) != Coop.Shown.NOT;
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void lattedoom$nameAlone(EntityRenderer<?, ?> renderer, EntityRenderState state, PoseStack pose, SubmitNodeCollector to,
                                     CameraRenderState camera, Operation<Void> original) {
        final var level = Minecraft.getInstance().level;
        final Entity e = state instanceof AvatarRenderState a && level != null ? level.getEntity(a.id) : null;
        if (e == null || Coop.shown(e) != Coop.Shown.NAME) {
            original.call(renderer, state, pose, to, camera);
            return;
        }
        ((NameAccess) renderer).lattedoom$name(state, pose, to, camera);
        state.shadowPieces.clear();
        state.displayFireAnimation = false;
    }
}
