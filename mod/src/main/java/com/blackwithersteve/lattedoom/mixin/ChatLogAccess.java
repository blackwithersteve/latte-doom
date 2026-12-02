package com.blackwithersteve.lattedoom.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(ChatComponent.class)
public interface ChatLogAccess {
    @Accessor("allMessages")
    List<GuiMessage> lattedoom$allMessages();
}
