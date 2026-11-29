package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Snow settles and water freezes between the build limits, which for the Axis world's 16-block carrier are
 * Y 0..15. In {@code axismundi:world} those limits are the Overworld band's ({@code -64..319}).
 */
@Mixin(Biome.class)
abstract class AxisSnowHeightMixin {
    @ModifyExpressionValue(method = {"shouldSnow", "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z"},
            require = 2, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getMinBuildHeight()I"))
    private int axismundi$overworldFloor(int min, @Local(argsOnly = true) LevelReader level) {
        return AxisRules.applies(level) ? AxisBands.OVERWORLD_MIN_Y : min;
    }

    @ModifyExpressionValue(method = {"shouldSnow", "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z"},
            require = 2, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getMaxBuildHeight()I"))
    private int axismundi$overworldCeiling(int max, @Local(argsOnly = true) LevelReader level) {
        return AxisRules.applies(level) ? AxisBands.OVERWORLD_MAX_Y + 1 : max;
    }
}
