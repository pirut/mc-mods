package io.github.pirut.chunks3.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Pistons push at any cubic height. The cubic level's carrier is 16 blocks tall, and a piston
 * found every block outside it unmovable, even the air in front of it, so it never extended.
 */
@Mixin(PistonBaseBlock.class)
abstract class CubicPistonMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "isPushable", at = @At("HEAD"), cancellable = true)
    private static void chunks3$protectMove(net.minecraft.world.level.block.state.BlockState state, Level level,
            net.minecraft.core.BlockPos pos, net.minecraft.core.Direction move, boolean destroy,
            net.minecraft.core.Direction piston, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if (CubicLevel.readOnlyAt(level, pos) || CubicLevel.readOnlyAt(level, pos.relative(move))) info.setReturnValue(false);
    }

    @WrapOperation(method = "isPushable", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"))
    private static int chunks3$cubicBottom(Level level, Operation<Integer> original) {
        return CubicLevel.of(level) != null ? CubeWorld.MIN_Y : original.call(level);
    }

    @WrapOperation(method = "isPushable", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMaxBuildHeight()I"))
    private static int chunks3$cubicTop(Level level, Operation<Integer> original) {
        return CubicLevel.of(level) != null ? CubeWorld.MAX_Y + 1 : original.call(level);
    }
}
