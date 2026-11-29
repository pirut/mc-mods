package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The mounted rope launcher is two blocks tall: the lower half is placed by BlockItem and the upper half by
 * setPlacedBy. On Earth the height check uses the cubic bounds, and on the server placement is refused (null
 * state, so the item is kept) unless both halves are in bounds and in loaded cubes. Otherwise an unloaded cube's
 * VOID_AIR passes as replaceable, Earth rejects the write, and a half launcher is left behind.
 */
@Pseudo
@Mixin(targets = "net.sprocketgames.create_aeronautics_throwable_rope_connector.block.MountedRopeLauncherBlock", remap = false)
public abstract class ThrowableRopeLauncherMixin {
    @Inject(
        method = "getStateForPlacement(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$requireLoadedHalves(BlockPlaceContext context, CallbackInfoReturnable<BlockState> cir) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel) || !EarthCompat.isEarth(level)) {
            return;
        }
        BlockPos lower = context.getClickedPos();
        BlockPos upper = lower.above();
        for (BlockPos pos : new BlockPos[] {lower, upper}) {
            if (EarthCompat.isOutsideBuildHeight(level, pos) || !EarthCompat.isLoaded(level, pos)) {
                cir.setReturnValue(null);
                return;
            }
        }
    }

    @WrapOperation(
        method = "getStateForPlacement(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMaxBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$maxBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.maxY(level) : original.call(level);
    }
}
