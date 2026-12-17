package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.SailItem;
import io.github.pirut.microcosm.client.SailControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class SailControlsMixin {
    @Shadow @Final private Minecraft minecraft;
    @Unique private final SailControls microcosm$sail = new SailControls();
    @Unique private InteractionHand microcosm$pressedHand = InteractionHand.MAIN_HAND;

    // Minecraft retries Use every four ticks after stopUsingItem, including the tick after landing.
    // Catch the retry before prediction sends a second use packet. Leave block and other item uses alone.
    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void microcosm$press(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> info) {
        var stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof SailItem)) return;
        // A Sun Sail impulse can arrive before the server's use flag. Never retry on the ascent.
        boolean falling = !player.onGround() && player.getDeltaMovement().y <= 0;
        if (!microcosm$sail.press(minecraft.options.keyUse.isDown(), falling, stack)) {
            info.setReturnValue(InteractionResult.CONSUME);
            return;
        }
        microcosm$pressedHand = hand;
        if (player.onGround()) microcosm$sail.prepareWake(hand);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void microcosm$release(CallbackInfo info) {
        var player = minecraft.player;
        boolean using = player != null && player.getUseItem().getItem() instanceof SailItem;
        var current = player == null ? null : player.getItemInHand(microcosm$pressedHand);
        if (microcosm$sail.release(minecraft.options.keyUse.isDown(), using, player != null && player.onGround(), current))
            ((MultiPlayerGameMode) (Object) this).releaseUsingItem(player);
        microcosm$sail.tickWake(player);
    }
}
