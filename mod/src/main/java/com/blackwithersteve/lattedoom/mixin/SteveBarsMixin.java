package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveBars;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class SteveBarsMixin {
    private static final String HEALTH = "extractPlayerHealth(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V";

    @Shadow
    private int lastHealth;
    @Shadow
    private int displayHealth;

    // first read in extractPlayerHealth, ahead of its blink compare
    @ModifyExpressionValue(method = HEALTH, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getHealth()F"))
    private float lattedoom$health(float minecraft) {
        final float h = SteveBars.health(minecraft);
        if (SteveBars.reseed()) {
            lastHealth = displayHealth = Mth.ceil(h);
        }
        return h;
    }

    @ModifyExpressionValue(method = HEALTH, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;getAbsorptionAmount()F"))
    private float lattedoom$absorption(float minecraft) {
        return SteveBars.absorption(minecraft);
    }

    @ModifyExpressionValue(method = HEALTH, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;getAttributeValue(Lnet/minecraft/core/Holder;)D"))
    private double lattedoom$maxHealth(double minecraft) {
        return SteveBars.maxHealth(minecraft);
    }

    @ModifyExpressionValue(method = HEALTH, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/world/entity/player/Player;invulnerableTime:I"), require = 2, allow = 2)
    private int lattedoom$blink(int minecraft) {
        return SteveBars.blink(minecraft);
    }

    @ModifyExpressionValue(method = "extractArmor(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;IIII)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getArmorValue()I"))
    private static int lattedoom$armour(int minecraft) {
        return SteveBars.armour(minecraft);
    }

    // after the armour bar's last icon
    @Inject(method = "extractArmor(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;IIII)V",
        at = @At("TAIL"))
    private static void lattedoom$armourCount(GuiGraphicsExtractor g, Player player, int y, int rows, int rowHeight, int x, CallbackInfo ci) {
        final String count = SteveBars.armourCount();
        if (count != null) {
            g.text(Minecraft.getInstance().font, count, x + 82, y - (rows - 1) * rowHeight - 10, 0xFFFFFFFF, true);
        }
    }

    @ModifyExpressionValue(method = {"extractHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
        "extractSelectedItemName(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;canHurtPlayer()Z"), require = 2)
    private boolean lattedoom$canHurt(boolean minecraft) {
        return SteveBars.canHurt(minecraft);
    }
}
