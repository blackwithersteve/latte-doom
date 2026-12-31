package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelWorld;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

// in a shared game a hit or a shot at a player is at his DOOM body
@Mixin(Player.class)
public abstract class SharedBodyMixin {
    @ModifyReturnValue(method = "isPickable", at = @At("RETURN"))
    private boolean lattedoom$doomsAlone(boolean pickable) {
        return pickable && !LevelWorld.shared((Player) (Object) this);
    }
}
