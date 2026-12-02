package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.scene.BodyPuppet;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PuppetMoveMixin {
    private static final String MOVE = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V";

    // no "moved wrongly"
    @ModifyExpressionValue(method = MOVE, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isCreative()Z"))
    private boolean lattedoom$noMoveCheck(boolean creative) {
        return creative || BodyPuppet.puppet(((ServerGamePacketListenerImpl) (Object) this).player.getUUID());
    }

    // no "colliding anew"
    @ModifyExpressionValue(method = MOVE, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/server/level/ServerPlayer;noPhysics:Z"))
    private boolean lattedoom$accepted(boolean noPhysics) {
        return noPhysics || BodyPuppet.puppet(((ServerGamePacketListenerImpl) (Object) this).player.getUUID());
    }
}
