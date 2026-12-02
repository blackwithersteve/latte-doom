package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.MarineView;
import com.blackwithersteve.lattedoom.ReplayView;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MarineCameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "update(Lnet/minecraft/client/DeltaTracker;)V", at = @At("HEAD"))
    private void lattedoom$newFrame(DeltaTracker deltaTracker, CallbackInfo ci) {
        MarineView.newFrame();
        ReplayView.newFrame();
    }

    @Inject(method = "alignWithEntity(F)V", at = @At("HEAD"), cancellable = true)
    private void lattedoom$marinesEye(float partialTicks, CallbackInfo ci) {
        double[] eye = MarineView.place();
        if (eye == null) {
            eye = ReplayView.place();
        }
        if (eye != null) {
            setRotation((float) eye[3], (float) eye[4]);
            setPosition(eye[0], eye[1], eye[2]);
            detached = false;
            ci.cancel();
        }
    }

    @Inject(method = "calculateFov(F)F", at = @At("RETURN"), cancellable = true)
    private void lattedoom$marinesFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        if (MarineView.frame()) {
            cir.setReturnValue(MarineView.cullFov());
        }
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/renderer/state/level/CameraRenderState;F)V", at = @At("TAIL"))
    private void lattedoom$marinesLens(CameraRenderState state, float partialTicks, CallbackInfo ci) {
        MarineView.lens(state.projectionMatrix);
    }
}
