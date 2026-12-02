package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LatteDoomClient;
import com.blackwithersteve.lattedoom.MarineView;
import com.blackwithersteve.lattedoom.ReplayView;
import com.blackwithersteve.lattedoom.SteveHud;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class HandMixin {
    @Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V", at = @At("HEAD"),
        cancellable = true)
    private void lattedoom$doomHands(CameraRenderState camera, float partialTick, Matrix4fc projection, CallbackInfo ci) {
        if (SteveHud.hidesHand() || MarineView.frame() || ReplayView.frame()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V", at = @At("TAIL"))
    private void lattedoom$handInDoomLight(CameraRenderState camera, float partialTick, Matrix4fc projection, CallbackInfo ci) {
        LatteDoomClient.relightHand();
    }
}
