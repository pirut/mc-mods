package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.compat.PMWeatherCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Resolves Storm.getBlockPos() to the actual cubic terrain surface instead of hardcoded Y=60. */
@Pseudo
@Mixin(targets = "dev.protomanly.pmweather.weather.Storm", remap = false)
abstract class PMWeatherStormPosMixin implements PMWeatherCompat.StormLevel {
    @Shadow public Level level;

    @Override public Level chunks3$level() { return level; }

    @ModifyReturnValue(method = "getBlockPos", at = @At("RETURN"), require = 0)
    private BlockPos chunks3$cubicSurfacePos(BlockPos original) {
        if (level == null || original == null) return original;
        if (CubicLevel.at(level, original.getX(), original.getZ()) == null) return original;
        return original.atY(PMWeatherCompat.surfaceY(level, original.getX(), original.getZ()));
    }
}
