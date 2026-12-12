package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelGrid;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class LevelGridMixin {
    @Inject(method = "setServerVerifiedBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)V",
        at = @At("HEAD"))
    private void lattedoom$changed(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        LevelGrid.blockChanged((ClientLevel) (Object) this, pos, state);
    }
}
