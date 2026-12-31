package com.blackwithersteve.lattedoom.coop;

import com.blackwithersteve.lattedoom.LevelWorld;
import com.blackwithersteve.lattedoom.SteveAltar;
import com.blackwithersteve.lattedoom.SteveGuard;
import com.blackwithersteve.lattedoom.SteveSpoils;
import com.blackwithersteve.lattedoom.SteveStrike;
import com.blackwithersteve.lattedoom.SteveVitals;
import com.blackwithersteve.lattedoom.config.SteveLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

// what a Steve's client asks of the server
public final class SteveDeeds {
    // WoofNative.HOST_EVENT_*
    private static final int PICKUP = 1, KILL = 2, BLOCKED = 3, STRUCK = 6, FELLED = 7;

    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");

    private SteveDeeds() {
    }

    static void hear(ServerPlayer p, int what, FriendlyByteBuf b) {
        if (!p.level().dimension().equals(LevelWorld.KEY)) {
            return;
        }
        switch (what) {
            case Net.SNAP -> {
                final double x = b.readDouble(), y = b.readDouble(), z = b.readDouble();
                if (Games.place(x) == Games.place(p.getX()) && Double.isFinite(y) && Double.isFinite(z)) {
                    p.absSnapTo(x, y, z, b.readFloat(), b.readFloat());
                    p.connection.resetPosition();
                    p.resetFallDistance();
                }
            }
            case Net.STRIKE -> {
                final SteveStrike.Kind kind = b.readEnum(SteveStrike.Kind.class);
                final int damage = SteveStrike.swing(p, kind, b.readDouble(), b.readDouble(), b.readDouble()).doom();
                final int[] aim = b.readVarIntArray(4);
                if (damage > 0) {
                    Games.send(p, Net.talk(Net.STRUCK, 0, o -> o.writeVarInt(damage).writeVarIntArray(aim)));
                }
            }
            case Net.EVENT -> event(p, b);
            case Net.VITALS -> SteveVitals.mirror(p, b.readVarInt(), b.readVarInt(), (epoch, kind, amount) ->
                Games.send(p, Net.talk(Net.MEND, 0, o -> o.writeVarInt(epoch).writeVarInt(kind).writeVarInt(amount))));
            case Net.MINED -> {
                final String texture = b.readUtf();
                final int surface = b.readVarInt();
                final BlockState block = SteveSpoils.block(SteveSpoils.rules(p), texture, surface);
                if (block != null) {
                    SteveSpoils.mined(p, texture, surface, block, BlockPos.of(b.readLong()), b.readDouble(), b.readDouble(), b.readDouble());
                }
            }
            case Net.TALLY -> tally(p, b, -1);
            case Net.BUY -> {
                final int slot = b.readVarInt();
                final String key = b.readUtf(), no = SteveAltar.buy(p, slot, key);
                if (no != null) {
                    LOG.info("the altar did not sell {} for slot {}: {}", key, slot, no);
                }
            }
            default -> {
            }
        }
    }

    // paid: the lines paid so far, -1 when played alone
    static int tally(ServerPlayer p, FriendlyByteBuf b, int paid) {
        final int run = b.readVarInt(), told = b.readByte(), before = paid < 0 ? told : paid, landed = before | b.readByte() & 15;
        final List<ItemStack> items = SteveSpoils.tally(p, before, landed, b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean());
        if (!items.isEmpty()) {
            Games.send(p, Net.talk(Net.PAID, 0, o -> ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(
                new RegistryFriendlyByteBuf(o.writeVarInt(run), p.registryAccess()), items)));
        }
        return landed;
    }

    private static void event(ServerPlayer p, FriendlyByteBuf b) {
        final int kind = b.readVarInt(), v = b.readVarInt(), w = b.readVarInt();
        final double x = b.readDouble(), y = b.readDouble(), z = b.readDouble();
        switch (kind) {
            case PICKUP -> SteveSpoils.salvage(p, v, (w & 1) != 0, (w & 2) != 0, x, y, z);
            case KILL -> SteveSpoils.killed(p, new SteveLevel.Monster(b.readNullable(FriendlyByteBuf::readUtf), b.readVarInt(), b.readVarInt(),
                b.readNullable(FriendlyByteBuf::readUtf)), x, y, z);
            case BLOCKED -> SteveSpoils.blocked(p, v);
            case STRUCK -> SteveGuard.wear(p, v, w);
            case FELLED -> SteveSpoils.felled(p, v, x, y, z);
            default -> {
            }
        }
    }
}
