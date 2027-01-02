package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Aboard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Which Skyship a player was on is written into their own file, next to the vehicle that the game itself keeps there for who rides alone. */
@Mixin(ServerPlayer.class)
public abstract class AboardMixin {
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void clamorworks$saveShip(CompoundTag tag, CallbackInfo ci) {
        Aboard.save((ServerPlayer) (Object) this, tag);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void clamorworks$loadShip(CompoundTag tag, CallbackInfo ci) {
        Aboard.load((ServerPlayer) (Object) this, tag);
    }
}
