package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Steam 'n' Rails assembles a handcar by placing a temporary bogey at (x, maxBuildHeight - 5, z) and a seat one
 * block beside it in the assembly direction, then sets both back to air. On Earth the carrier height is meaningless,
 * so this picks a Y where both of those real positions are loaded, empty air, and aborts makeTrain (the handcar is
 * refused and not consumed) when there is no such pair. Existing blocks are never overwritten.
 */
@Pseudo
@Mixin(targets = "com.railwayteam.railways.content.handcar.HandcarItem", remap = false)
public abstract class RailwaysHandcarMixin {
    /** Chosen temporary bogey Y for the makeTrain call in progress (server thread only). */
    @Unique
    private static int pirutcompat$assemblyY = Integer.MIN_VALUE;

    @Inject(
        method = "makeTrain",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$pickEarthAssemblyY(
        CallbackInfoReturnable<Object> cir,
        @Local(argsOnly = true) ServerLevel level,
        @Local(argsOnly = true) BlockPos referencePos,
        @Local(argsOnly = true) Direction assemblyDirection
    ) {
        pirutcompat$assemblyY = Integer.MIN_VALUE;
        if (!EarthCompat.isEarth(level)) {
            return;
        }
        Direction dir = assemblyDirection.getAxis().isVertical() ? Direction.EAST : assemblyDirection;
        Integer y = pirutcompat$findPair(level, referencePos, dir);
        if (y == null) {
            // Nothing loaded and empty nearby: load once around the track, then check the real positions again.
            EarthCompat.loadAround(level, referencePos.above(2));
            y = pirutcompat$findPair(level, referencePos, dir);
        }
        if (y == null) {
            cir.setReturnValue(null);
            return;
        }
        pirutcompat$assemblyY = y;
    }

    @WrapOperation(
        method = "makeTrain",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$loadedAssemblyHeight(ServerLevel level, Operation<Integer> original) {
        if (!EarthCompat.isEarth(level) || pirutcompat$assemblyY == Integer.MIN_VALUE) {
            return original.call(level);
        }
        // makeTrain uses (returned - 5) as the bogey Y.
        return pirutcompat$assemblyY + 5;
    }

    /** A Y near the track where the bogey and seat positions are both loaded, in bounds, and air (never void air). */
    @Unique
    private static Integer pirutcompat$findPair(ServerLevel level, BlockPos track, Direction dir) {
        int maxY = EarthCompat.maxY(level) - 1;
        int minY = EarthCompat.minY(level);
        for (int dy = 2; dy <= 64; dy++) {
            int y = track.getY() + dy;
            if (y > maxY) {
                break;
            }
            if (pirutcompat$emptyPair(level, track.atY(y), dir)) {
                return y;
            }
        }
        for (int dy = 3; dy <= 32; dy++) {
            int y = track.getY() - dy;
            if (y < minY) {
                break;
            }
            if (pirutcompat$emptyPair(level, track.atY(y), dir)) {
                return y;
            }
        }
        return null;
    }

    @Unique
    private static boolean pirutcompat$emptyPair(ServerLevel level, BlockPos bogey, Direction dir) {
        return pirutcompat$empty(level, bogey) && pirutcompat$empty(level, bogey.relative(dir));
    }

    @Unique
    private static boolean pirutcompat$empty(ServerLevel level, BlockPos pos) {
        if (EarthCompat.isOutsideBuildHeight(level, pos) || !EarthCompat.isLoaded(level, pos)) {
            return false;
        }
        var state = level.getBlockState(pos);
        return state.isAir() && !state.is(Blocks.VOID_AIR) && level.getBlockEntity(pos) == null;
    }
}
