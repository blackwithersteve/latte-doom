package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveBars;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class SteveBarsMixin {
    private static final String HEALTH = "extractPlayerHealth(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V";

    @Shadow
    @Final
    private static Identifier ARMOR_HALF_SPRITE;
    @Shadow
    @Final
    private static Identifier ARMOR_FULL_SPRITE;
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

    // every return: extractArmor leaves early when nothing is worn
    @Inject(method = "extractArmor(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;IIII)V",
        at = @At("RETURN"))
    private static void lattedoom$doomArmour(GuiGraphicsExtractor g, Player player, int y, int rows, int rowHeight, int x, CallbackInfo ci) {
        final int halves = SteveBars.armourHalves();
        if (halves == 0) {
            return;
        }
        final int bar = y - (rows - 1) * rowHeight - 10;
        final int top = player.getArmorValue() > 0 ? bar - 10 : bar;
        final int tint = SteveBars.armourTint();
        for (int i = 0; i * 2 < halves; i++) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, i * 2 + 1 == halves ? ARMOR_HALF_SPRITE : ARMOR_FULL_SPRITE, x + i * 8, top, 9, 9, tint);
        }
        final String count = SteveBars.armourCount();
        if (count != null) {
            g.text(Minecraft.getInstance().font, count, x + 82, top + 1, 0xFFFFFFFF, true);
        }
    }

    @ModifyExpressionValue(method = {"extractHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
        "extractSelectedItemName(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;canHurtPlayer()Z"), require = 2)
    private boolean lattedoom$canHurt(boolean minecraft) {
        return SteveBars.canHurt(minecraft);
    }
}
