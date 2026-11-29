package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import io.github.pirut.compat.EarthWarps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Defers a Warp Scroll used on Earth until the cubes round its destination are loaded: the use is held (scroll
 * kept), Earth Platform's workers are asked for the cubes, and {@link EarthWarps} uses the scroll again once they
 * are ready, or tells the player it failed after {@link EarthCompat#LANDING_TIMEOUT_SECONDS}.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.items.WarpScroll", remap = false)
public abstract class ArsNouveauWarpScrollMixin {
    @Inject(
        method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$deferUntilLanded(
        Level world,
        Player player,
        InteractionHand hand,
        CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir
    ) {
        if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)
            || hand != InteractionHand.MAIN_HAND || !EarthCompat.isEarth(level)) {
            return;
        }
        ItemStack stack = player.getItemInHand(hand);
        BlockPos dest = EarthCompat.warpScrollPos(stack);
        if (dest == null || !EarthCompat.EARTH_DIMENSION.toString().equals(EarthCompat.warpScrollDimension(stack))) {
            return;
        }
        if (EarthWarps.pending(serverPlayer)) {
            cir.setReturnValue(InteractionResultHolder.fail(stack));
            return;
        }
        switch (EarthCompat.landingState(level, dest, serverPlayer.getUUID(), EarthCompat.WarpKind.SCROLL)) {
            case READY, HELD -> {
            }
            case WAITING -> {
                serverPlayer.displayClientMessage(EarthCompat.landingWaitMessage(), true);
                EarthWarps.deferScroll(serverPlayer, level, hand, stack, dest);
                cir.setReturnValue(InteractionResultHolder.fail(stack));
            }
            case FAILED -> {
                serverPlayer.displayClientMessage(EarthCompat.landingFailedMessage("Warp Scroll"), false);
                cir.setReturnValue(InteractionResultHolder.fail(stack));
            }
        }
    }
}
