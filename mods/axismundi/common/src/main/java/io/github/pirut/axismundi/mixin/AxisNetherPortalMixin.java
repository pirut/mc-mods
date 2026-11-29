package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisNetherPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nether portals in {@code axismundi:world} are vertical shafts between the Overworld and Nether bands at the same X
 * and Z (see {@link AxisNetherPortals}). Chunks3's own portal hook only acts in {@code minecraft:the_nether}.
 */
@Mixin(NetherPortalBlock.class)
abstract class AxisNetherPortalMixin {
    @Inject(method = "entityInside", at = @At("HEAD"))
    private void axismundi$readyExit(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
        if (level instanceof ServerLevel axis && AxisWorlds.isAxisWorld(axis) && entity.canUsePortal(false) && !entity.isOnPortalCooldown()) {
            AxisNetherPortals.touch(axis, entity, pos);
        }
    }

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void axismundi$shaft(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (AxisWorlds.isAxisWorld(level)) {
            cir.setReturnValue(AxisNetherPortals.destination(level, entity, pos));
        } else if (AxisWorlds.isAxis(level.getServer())) {
            // S9: anywhere else in an Axis save (a datapack dimension, say) vanilla's exit is the hidden source
            // Nether or Overworld; refuse before vanilla searches or builds there.
            cir.setReturnValue(null);
        }
    }
}
