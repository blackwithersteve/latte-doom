package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.coop.Net;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;

// what a server does for DOOM, the one in a player's own world included
public final class LatteDoom implements ModInitializer {
    @Override
    public void onInitialize() {
        Net.register();
        SteveGuard.init();
        SteveVitals.listen();
        ServerPlayNetworking.registerGlobalReceiver(Net.Talk.TYPE, (talk, context) -> Games.heard(context.player(), talk));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer && entity.level().dimension().equals(LevelWorld.KEY) && (source.is(DamageTypes.FALL)
                || LevelWorld.shared(entity) && source.getEntity() instanceof ServerPlayer by && by != entity)));
        ServerLifecycleEvents.SERVER_STARTED.register(LevelBlocks::load);
        ServerLifecycleEvents.SERVER_STARTED.register(Games::started);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Games.stopping());
        ServerLifecycleEvents.SERVER_STOPPING.register(LevelWorld::stopping);
        ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> LevelBlocks.save(server));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            LevelWorld.sendBack(server, handler.player);
            Games.came(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Games.gone(handler.player));
        ServerTickEvents.END_SERVER_TICK.register(Games::tick);
    }
}
