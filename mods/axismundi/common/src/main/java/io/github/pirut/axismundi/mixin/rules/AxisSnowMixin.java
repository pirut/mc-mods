package io.github.pirut.axismundi.mixin.rules;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.CubicWeather;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chunks3 turns vanilla's altitude snow into rain for Earth-scale heights. Axis Mundi's Overworld band has
 * vanilla heights, so it keeps vanilla's snow: snow layers, falling snow and cauldrons then agree.
 */
@Mixin(value = CubicWeather.class, remap = false)
abstract class AxisSnowMixin {
    @Inject(method = "precipitation", at = @At("HEAD"), cancellable = true)
    private static void axismundi$vanillaSnow(Level level, Biome biome, Biome.Precipitation vanilla,
            CallbackInfoReturnable<Biome.Precipitation> cir) {
        if (AxisWorlds.isAxisWorld(level)) cir.setReturnValue(vanilla);
    }

    @Inject(method = "warmEnoughToRain", at = @At("HEAD"), cancellable = true)
    private static void axismundi$vanillaWarmEnoughToRain(LevelReader level, Biome biome, boolean vanilla,
            CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof Level l && AxisWorlds.isAxisWorld(l)) cir.setReturnValue(vanilla);
    }
}
