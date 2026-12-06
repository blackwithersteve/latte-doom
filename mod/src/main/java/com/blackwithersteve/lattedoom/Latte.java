package com.blackwithersteve.lattedoom;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class Latte {
    static final Logger LOG = LoggerFactory.getLogger("latte-doom");

    static void chat(String s) {
        if (Launch.quiet()) {
            LOG.info("[quiet] {}", s);
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(s));
        } else {
            System.out.println("[latte-doom] " + s);
        }
    }

    private Latte() {
    }
}
