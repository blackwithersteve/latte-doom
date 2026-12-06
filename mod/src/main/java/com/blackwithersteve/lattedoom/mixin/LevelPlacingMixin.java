package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelPlacing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
public abstract class LevelPlacingMixin {
    // StandingAndWallBlockItem never asks canPlace
    @WrapOperation(method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/BlockItem;getPlacementState(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState lattedoom$monsterRoom(BlockItem self, BlockPlaceContext context, Operation<BlockState> original) {
        final BlockState state = original.call(self, context);
        return state != null && LevelPlacing.refused(context.getLevel(), context.getClickedPos(), state) ? null : state;
    }
}
