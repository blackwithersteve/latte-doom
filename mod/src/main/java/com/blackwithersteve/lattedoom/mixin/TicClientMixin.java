package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.Coop;
import com.blackwithersteve.lattedoom.coop.Net;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// as TicServerMixin
@Mixin(value = ClientCommonPacketListenerImpl.class, priority = 500)
public abstract class TicClientMixin {
    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V", at = @At("HEAD"),
        cancellable = true)
    private void lattedoom$tic(ClientboundCustomPayloadPacket packet, CallbackInfo ci) {
        if (packet.payload() instanceof Net.Tic t) {
            Coop.heard(t);
            ci.cancel();
        }
    }
}
