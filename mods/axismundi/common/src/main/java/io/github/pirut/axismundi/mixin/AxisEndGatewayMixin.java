package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisGateways;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * End gateways in {@code axismundi:world} work in the End band only, reading End cubes rather than carrier chunks
 * (see {@link AxisGateways}); vanilla only searches for a new exit when {@code level.dimension() == Level.END}.
 */
@Mixin(EndGatewayBlock.class)
abstract class AxisEndGatewayMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void axismundi$destination(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (AxisWorlds.isAxisWorld(level)) {
            cir.setReturnValue(AxisGateways.destination(level, entity, pos));
        } else if (AxisWorlds.isAxis(level.getServer())) {
            // N10 (with S9): anywhere else in an Axis save, the hidden source End included, vanilla's gateway lookup
            // would read or generate an exit there; it leads nowhere instead.
            cir.setReturnValue(null);
        }
    }
}
