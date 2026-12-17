package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.SailItem;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.client.SailControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
abstract class SailControlsMixin implements SailControls.Input {
    @Shadow @Final private Minecraft minecraft;
    @Unique private final SailControls microcosm$sail = new SailControls();
    @Unique private InteractionHand microcosm$pressedHand = InteractionHand.MAIN_HAND;

    @Override public boolean microcosm$allowUse(InteractionHand hand) {
        var player = minecraft.player;
        var stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof SailItem)) return true;
        if (!microcosm$sail.press(minecraft.options.keyUse.isDown(), SailItem.clearDescent(player), stack)) return false;
        microcosm$pressedHand = hand;
        if (player.onGround()) microcosm$sail.prepareWake(hand);
        return true;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void microcosm$release(CallbackInfo info) {
        var player = minecraft.player;
        boolean using = player != null && player.getUseItem().getItem() instanceof SailItem;
        var current = player == null ? null : player.getItemInHand(microcosm$pressedHand);
        // Travel ends a gesture, even if the same sail is still in the hand after the transfer.
        if (current != null && current.getItem() instanceof SailItem
                && player.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Shrinking.HOLD)) current = null;
        if (microcosm$sail.release(minecraft.options.keyUse.isDown(), using, player != null && player.onGround(), current))
            ((MultiPlayerGameMode) (Object) this).releaseUsingItem(player);
        microcosm$sail.tickWake(player);
    }
}
