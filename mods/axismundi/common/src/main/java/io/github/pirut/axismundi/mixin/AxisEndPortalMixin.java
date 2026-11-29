package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * End portals in {@code axismundi:world}: below the End band they lead up to the End platform, in it they are the
 * exit fountain, with the real credits first (see {@link AxisEndPortals}). Vanilla keys both on
 * {@code level.dimension() == Level.END}, which is never true here.
 */
@Mixin(EndPortalBlock.class)
abstract class AxisEndPortalMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void axismundi$enter(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
        if (!(level instanceof ServerLevel axis) || !AxisWorlds.isAxisWorld(axis) || !entity.canUsePortal(false)) return;
        // Vanilla's own test that the entity reaches the portal's slab.
        if (!Shapes.joinIsNotEmpty(Shapes.create(entity.getBoundingBox().move(-pos.getX(), -pos.getY(), -pos.getZ())),
                state.getShape(level, pos), BooleanOp.AND)) return;
        if (AxisEndPortals.isExit(pos.getY()) && entity instanceof ServerPlayer player && !player.seenCredits) {
            AxisEndPortals.showCredits(axis, player);
            ci.cancel();
            return;
        }
        if (!entity.isOnPortalCooldown()) AxisEndPortals.touch(axis, entity, pos);
    }

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void axismundi$destination(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (AxisWorlds.isAxisWorld(level)) {
            cir.setReturnValue(AxisEndPortals.destination(level, entity, pos));
        } else if (AxisWorlds.isAxis(level.getServer())) {
            // S9: anywhere else in an Axis save vanilla's exit is the hidden source End (and its platform) or
            // Overworld; refuse before vanilla builds there.
            cir.setReturnValue(null);
        }
    }
}
