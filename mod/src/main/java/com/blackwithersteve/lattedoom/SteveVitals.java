package com.blackwithersteve.lattedoom;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

public final class SteveVitals {
    // the engine's LATTE_MEND_* values
    public static final int HEAL = 1, OVER = 2, HARM = 3;
    public static final int ALL = 100000;
    public static final AttachmentType<Float> OWN = AttachmentRegistry.create(Identifier.fromNamespaceAndPath("lattedoom", "own_health"),
        b -> b.persistent(Codec.FLOAT));
    private static final int IDLE = 20;
    private static final float LEAST = 1f / SteveStrike.SCALE;

    public interface Doom {
        void mend(int epoch, int kind, int amount);
    }

    private static MinecraftServer host;
    private static UUID who;
    private static Doom doom;
    private static int epoch, stamp;
    private static float seeded = Float.NaN, heal, harm;

    public static void listen() {
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> allowDeath(entity, source));
        ServerTickEvents.END_SERVER_TICK.register(SteveVitals::idle);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            if (server == host) {
                host = null;
                who = null;
                doom = null;
            }
        });
    }

    public static void mirror(ServerPlayer sp, int doomEpoch, int doomHealth, Doom out) {
        if (!sp.isAlive()) {
            return;
        }
        final MinecraftServer server = sp.level().getServer();
        final boolean fresh = !mirrored(sp) || doomEpoch != epoch;
        if (!sp.hasAttached(OWN)) {
            sp.setAttached(OWN, sp.getHealth());
        }
        if (fresh || doomHealth <= 0) {
            seeded = Float.NaN;
            heal = harm = 0;
        }
        host = server;
        who = sp.getUUID();
        doom = out;
        epoch = doomEpoch;
        stamp = server.getTickCount();
        if (!Float.isNaN(seeded)) {
            final float delta = sp.getHealth() - seeded, soak = sp.getAbsorptionAmount();
            heal += Math.max(delta, 0) * SteveStrike.SCALE;
            harm += Math.max(-delta, 0) * SteveStrike.SCALE;
            if (soak > 0) {
                out.mend(epoch, OVER, Math.round(soak * SteveStrike.SCALE));
                sp.setAbsorptionAmount(0);
            }
            final int up = (int) (heal + 1e-3f), down = (int) (harm + 1e-3f);
            if (up > 0) {
                out.mend(epoch, HEAL, up);
                heal = Math.max(heal - up, 0);
            }
            if (down > 0) {
                out.mend(epoch, HARM, down);
                harm = Math.max(harm - down, 0);
            }
        }
        if (doomHealth > 0) {
            seeded = Mth.clamp(doomHealth / (float) SteveStrike.SCALE, LEAST, sp.getMaxHealth());
            sp.setHealth(seeded);
        }
    }

    private static boolean mirrored(ServerPlayer sp) {
        final MinecraftServer server = sp.level().getServer();
        return server == host && sp.getUUID().equals(who) && sp.hasAttached(OWN) && sp.level().dimension().equals(LevelWorld.KEY)
            && server.getTickCount() - stamp <= IDLE;
    }

    public static boolean allowDeath(LivingEntity e, DamageSource source) {
        if (!(e instanceof ServerPlayer sp) || doom == null || !mirrored(sp)) {
            return true;
        }
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            for (InteractionHand hand : InteractionHand.values()) {
                if (sp.getItemInHand(hand).has(DataComponents.DEATH_PROTECTION)) {
                    return true;
                }
            }
        }
        doom.mend(epoch, HARM, ALL);
        sp.setHealth(LEAST);
        seeded = Float.NaN;
        return false;
    }

    public static void idle(MinecraftServer server) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (sp.hasAttached(OWN) && !mirrored(sp)) {
                final Float own = sp.removeAttached(OWN);
                if (own != null && sp.isAlive()) {
                    sp.setHealth(Mth.clamp(own, LEAST, sp.getMaxHealth()));
                }
            }
        }
    }

    private SteveVitals() {
    }
}
