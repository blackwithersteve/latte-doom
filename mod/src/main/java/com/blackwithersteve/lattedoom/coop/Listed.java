package com.blackwithersteve.lattedoom.coop;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

// level empty, skill 0 and no wads before the first player has come; args names them then
public record Listed(int id, String name, String level, int skill, List<String> players, int most, ServerRules.As as, String args, WadList wads) {
    static void write(FriendlyByteBuf b, List<Listed> all) {
        b.writeVarInt(all.size());
        for (Listed l : all) {
            b.writeVarInt(l.id).writeUtf(l.name).writeUtf(l.level).writeByte(l.skill).writeByte(l.most).writeEnum(l.as).writeUtf(l.args);
            b.writeCollection(l.players, FriendlyByteBuf::writeUtf);
            l.wads.write(b);
        }
    }

    public static List<Listed> read(FriendlyByteBuf b) {
        final List<Listed> all = new ArrayList<>();
        for (int n = b.readVarInt(); n > 0; n--) {
            final int id = b.readVarInt();
            final String name = b.readUtf(), level = b.readUtf();
            final int skill = b.readByte(), most = b.readByte();
            final ServerRules.As as = b.readEnum(ServerRules.As.class);
            final String args = b.readUtf();
            all.add(new Listed(id, name, level, skill, b.readList(FriendlyByteBuf::readUtf), most, as, args, WadList.read(b)));
        }
        return List.copyOf(all);
    }
}
