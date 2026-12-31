package com.blackwithersteve.lattedoom.coop;

import net.minecraft.network.FriendlyByteBuf;

// a player's place in a game, as the server gives it. settings: empty for the one who starts it. args: Woof's words of the start
public record Seat(int game, String name, int index, int place, boolean steve, String args, WadList wads, byte[] settings,
                   GameConfig config) {
    void write(FriendlyByteBuf b) {
        b.writeUtf(name).writeByte(index).writeVarInt(place).writeBoolean(steve).writeUtf(args);
        wads.write(b);
        b.writeByteArray(settings);
        config.write(b);
    }

    public static Seat read(int game, FriendlyByteBuf b) {
        return new Seat(game, b.readUtf(), b.readByte(), b.readVarInt(), b.readBoolean(), b.readUtf(), WadList.read(b), b.readByteArray(),
            GameConfig.read(b));
    }

    public double x() {
        return place * (double) Games.APART;
    }
}
