package io.github.pirut.microcosm.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.microcosm.client.SailControls;
import io.github.pirut.microcosm.client.TinyReach;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A small player's clicks are for the small block they look at, when there is one, before the game's own blocks. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void microcosm$breakSmall(CallbackInfoReturnable<Boolean> info) {
        if (TinyReach.attack()) info.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void microcosm$leaveTheBigBlock(boolean down, CallbackInfo info) {
        if (TinyReach.mine(down)) info.cancel();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void microcosm$placeSmall(CallbackInfo info) {
        if (TinyReach.use()) info.cancel();
    }

    // Block and entity interactions have already run. Stop a held sail retry before vanilla lowers
    // the hand again or tries the other hand. Returning CONSUME in useItem bobs the sail every four ticks.
    @Inject(method = "startUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"),
            cancellable = true)
    private void microcosm$heldSail(CallbackInfo info, @Local InteractionHand hand) {
        if (!((SailControls.Input) Minecraft.getInstance().gameMode).microcosm$allowUse(hand)) info.cancel();
    }
}
