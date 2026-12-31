package com.blackwithersteve.lattedoom.coop;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

public final class Net {
    private static final int MOST = 64 << 20;
    // another version's engine or default config would go its own way
    public static final String VERSION = FabricLoader.getInstance().getModContainer("lattedoom").orElseThrow().getMetadata().getVersion()
        .getFriendlyString();

    // on the connection's own thread
    public record Tic(int game, int kind, byte[] bytes) implements CustomPacketPayload {
        public static final int TIC = 0, GAME = 1;
        public static final Type<Tic> TYPE = new Type<>(Identifier.fromNamespaceAndPath("lattedoom", "tic"));
        static final StreamCodec<RegistryFriendlyByteBuf, Tic> CODEC = StreamCodec.of((b, t) -> b.writeVarInt(t.game).writeByte(t.kind)
            .writeBytes(t.bytes), b -> new Tic(b.readVarInt(), b.readByte(), rest(b)));

        @Override
        public Type<Tic> type() {
            return TYPE;
        }
    }

    // on the main threads
    public record Talk(int what, int game, byte[] body) implements CustomPacketPayload {
        public static final Type<Talk> TYPE = new Type<>(Identifier.fromNamespaceAndPath("lattedoom", "talk"));
        static final StreamCodec<RegistryFriendlyByteBuf, Talk> CODEC = StreamCodec.of((b, t) -> b.writeByte(t.what).writeVarInt(t.game)
            .writeBytes(t.body), b -> new Talk(b.readByte(), b.readVarInt(), rest(b)));

        public FriendlyByteBuf read() {
            return new FriendlyByteBuf(Unpooled.wrappedBuffer(body));
        }

        @Override
        public Type<Talk> type() {
            return TYPE;
        }
    }

    // to the server
    public static final int START = 1, JOIN = 2, UP = 3, CAUGHT_UP = 4, HASH = 5, LEVEL = 6, LEAVE = 7, ENTER = 8, SNAP = 9, STRIKE = 10,
        EVENT = 11, VITALS = 12, MINED = 13, GROUND = 14, HELLO = 15,
        TALLY = 16, BUY = 17;
    // to a client
    public static final int GAMES = 1, SEAT = 2, OUT = 3, STRUCK = 4, MEND = 5, WHO = 6, EYES = 7, SHOT = 8, PAID = 9;

    public static void register() {
        for (PayloadTypeRegistry<RegistryFriendlyByteBuf> way : java.util.List.of(PayloadTypeRegistry.serverboundPlay(),
            PayloadTypeRegistry.clientboundPlay())) {
            way.registerLarge(Tic.TYPE, Tic.CODEC, MOST);
            way.registerLarge(Talk.TYPE, Talk.CODEC, MOST);
        }
    }

    public static Talk talk(int what, int game, Consumer<FriendlyByteBuf> body) {
        final FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        body.accept(b);
        return new Talk(what, game, rest(b));
    }

    static byte[] rest(FriendlyByteBuf b) {
        final byte[] all = new byte[b.readableBytes()];
        b.readBytes(all);
        return all;
    }

    private Net() {
    }
}
