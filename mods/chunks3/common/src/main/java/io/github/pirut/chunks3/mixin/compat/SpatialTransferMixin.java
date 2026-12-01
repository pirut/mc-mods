package io.github.pirut.chunks3.mixin.compat;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AE2 has a boolean refusal path before it allocates the storage plot and starts exchanging sections. */
@Pseudo
@Mixin(targets = "appeng.items.storage.SpatialStorageCellItem", remap = false)
abstract class SpatialTransferMixin {
    @Inject(method = "doSpatialTransition", at = @At("HEAD"), cancellable = true, require = 0)
    private void chunks3$checkTransfer(ItemStack cell, ServerLevel level, BlockPos min, BlockPos max, int playerId,
            CallbackInfoReturnable<Boolean> info) {
        if (CubicLevel.of(level) instanceof ServerCubeWorld world
                && !world.writableTransfer(min.offset(1, 1, 1), max.offset(-1, -1, -1))) info.setReturnValue(false);
    }
}
