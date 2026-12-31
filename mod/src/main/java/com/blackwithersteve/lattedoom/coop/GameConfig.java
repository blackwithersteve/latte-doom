package com.blackwithersteve.lattedoom.coop;

import com.blackwithersteve.lattedoom.SteveSpoils;
import com.blackwithersteve.lattedoom.config.SteveConfig;
import com.blackwithersteve.lattedoom.config.SteveFolder;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

// the server's config, its texts sent along: every engine has the same rules
public record GameConfig(String name, Map<String, String> texts) {
    static GameConfig of(SteveFolder folder, List<String> wads) {
        final Map<String, String> read = new TreeMap<>();
        final String name = folder.active(wads, false);
        SteveConfig.load(n -> {
            final String text = SteveConfig.DEFAULT.equalsIgnoreCase(n) ? SteveConfig.shipped() : folder.text(n);
            if (text != null && !SteveConfig.DEFAULT.equalsIgnoreCase(n)) {
                read.put(n.toLowerCase(Locale.ROOT), text);
            }
            return text;
        }, name, SteveSpoils::itemKnown);
        return new GameConfig(name, read);
    }

    public SteveConfig load() {
        return SteveConfig.load(n -> SteveConfig.DEFAULT.equalsIgnoreCase(n) ? SteveConfig.shipped() : texts.get(n.toLowerCase(Locale.ROOT)),
            name, SteveSpoils::itemKnown);
    }

    void write(FriendlyByteBuf b) {
        b.writeUtf(name).writeVarInt(texts.size());
        texts.forEach((n, text) -> b.writeUtf(n).writeByteArray(text.getBytes(StandardCharsets.UTF_8)));
    }

    static GameConfig read(FriendlyByteBuf b) {
        final String name = b.readUtf();
        final Map<String, String> texts = new TreeMap<>();
        for (int n = b.readVarInt(); n > 0; n--) {
            texts.put(b.readUtf(), new String(b.readByteArray(), StandardCharsets.UTF_8));
        }
        return new GameConfig(name, texts);
    }
}
