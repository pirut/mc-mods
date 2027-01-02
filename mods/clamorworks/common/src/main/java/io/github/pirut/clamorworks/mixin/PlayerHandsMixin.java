package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.machine.Hands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What a player's hands are making is saved in the same file as the pockets it was taken from, and is back in them before they are emptied by
 * death. The loaders' own events for that come after the things have dropped (Fabric), or not at all.
 */
@Mixin(ServerPlayer.class)
public abstract class PlayerHandsMixin {
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void clamorworks$save(CompoundTag tag, CallbackInfo ci) {
        Hands.save((ServerPlayer) (Object) this, tag);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void clamorworks$load(CompoundTag tag, CallbackInfo ci) {
        Hands.load((ServerPlayer) (Object) this, tag);
    }

    @Inject(method = "die", at = @At("HEAD"))
    private void clamorworks$died(DamageSource source, CallbackInfo ci) {
        Hands.died((ServerPlayer) (Object) this);
    }
}
