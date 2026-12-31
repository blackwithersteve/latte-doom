package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelWorld;
import com.blackwithersteve.lattedoom.scene.BodyPuppet;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

// in DOOM's level the server sees no ground: the player is where the client says
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PuppetMoveMixin {
    private static final String MOVE = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V";

    @Shadow
    public ServerPlayer player;

    @Unique
    private boolean lattedoom$placed() {
        return LevelWorld.clientPlaced(player) || BodyPuppet.puppet(player.getUUID());
    }

    // no "moved too quickly"
    @ModifyExpressionValue(method = MOVE, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;shouldCheckPlayerMovement(Z)Z"))
    private boolean lattedoom$anySpeed(boolean check) {
        return check && !lattedoom$placed();
    }

    // no "moved wrongly"
    @ModifyExpressionValue(method = MOVE, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isCreative()Z"))
    private boolean lattedoom$noMoveCheck(boolean creative) {
        return creative || lattedoom$placed();
    }

    // no "colliding anew"
    @ModifyExpressionValue(method = MOVE, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/server/level/ServerPlayer;noPhysics:Z"))
    private boolean lattedoom$accepted(boolean noPhysics) {
        return noPhysics || lattedoom$placed();
    }

    // no kick for flying
    @ModifyExpressionValue(method = MOVE, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;allowFlight()Z"))
    private boolean lattedoom$stands(boolean allowed) {
        return allowed || lattedoom$placed();
    }
}
