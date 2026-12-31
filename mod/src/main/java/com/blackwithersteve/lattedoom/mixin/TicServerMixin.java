package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.coop.Net;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// on the connection's thread, before Fabric's hook: Minecraft ticks 20 times a second, DOOM 35
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 500)
public abstract class TicServerMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
    private void lattedoom$tic(ServerboundCustomPayloadPacket packet, CallbackInfo ci) {
        if (packet.payload() instanceof Net.Tic t) {
            Games.heard(player, t);
            ci.cancel();
        }
    }
}
