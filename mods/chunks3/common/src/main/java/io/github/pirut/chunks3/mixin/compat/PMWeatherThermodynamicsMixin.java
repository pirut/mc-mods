package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.compat.WeatherProfile;
import io.github.pirut.chunks3.compat.PMWeatherCompat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Feeds real-world Earth climatology, standard tropospheric lapse rate (6.5 C/km instead of
 * 50 C/km), Southern Hemisphere seasonal inversion, and regional ocean SST into PM Weather's
 * thermodynamic sounding engine.
 */
@Pseudo
@Mixin(targets = "dev.protomanly.pmweather.weather.ThermodynamicEngine", remap = false)
abstract class PMWeatherThermodynamicsMixin {
    private static final String SAMPLE_POINT =
            "samplePoint(Ldev/protomanly/pmweather/weather/WeatherHandler;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/Level;Ldev/protomanly/pmweather/block/entity/RadarBlockEntity;ILjava/lang/Integer;ZZ)Ldev/protomanly/pmweather/weather/ThermodynamicEngine$AtmosphericDataPoint;";

    @ModifyConstant(method = SAMPLE_POINT, constant = @Constant(floatValue = 20.0f, ordinal = 1), require = 0)
    private static float chunks3$standardLapseRate(float original, @Local(argsOnly = true) Level level) {
        return CubicLevel.of(level) != null ? PMWeatherCompat.STANDARD_LAPSE_DENOMINATOR : original;
    }

    @ModifyExpressionValue(method = SAMPLE_POINT, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;getBaseTemperature()F", ordinal = 0))
    private static float chunks3$regionalBiomeTemp(float original,
                                                         @Local(argsOnly = true) Vec3 pos,
                                                         @Local(argsOnly = true) Level level) {
        WeatherProfile profile = PMWeatherCompat.profile(level, pos.x, pos.y, pos.z);
        return profile != null ? PMWeatherCompat.biomeTemperature(profile) : original;
    }

    @ModifyExpressionValue(method = SAMPLE_POINT, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome$ClimateSettings;downfall()F", ordinal = 0))
    private static float chunks3$regionalBiomeDownfall(float original,
                                                             @Local(argsOnly = true) Vec3 pos,
                                                             @Local(argsOnly = true) Level level) {
        WeatherProfile profile = PMWeatherCompat.profile(level, pos.x, pos.y, pos.z);
        return profile != null ? PMWeatherCompat.biomeDownfall(profile) : original;
    }

    @ModifyExpressionValue(method = {SAMPLE_POINT, "GetSST"}, require = 0,
            at = @At(value = "INVOKE", target = "Ldev/protomanly/pmweather/seasons/SeasonHandler;getSeasonEffectSine(Lnet/minecraft/world/level/Level;F)F"))
    private static float chunks3$hemisphereSeason(float original,
                                                        @Local(argsOnly = true) Vec3 pos,
                                                        @Local(argsOnly = true) Level level) {
        return original * PMWeatherCompat.seasonSign(level, pos.x, pos.z);
    }

    @ModifyExpressionValue(method = "GetSST", require = 0,
            at = @At(value = "INVOKE", target = "Ljava/lang/Float;valueOf(F)Ljava/lang/Float;"))
    private static Float chunks3$regionalSST(Float original,
                                                   @Local(argsOnly = true) Vec3 pos,
                                                   @Local(argsOnly = true) Level level) {
        WeatherProfile profile = PMWeatherCompat.profile(level, pos.x, PMWeatherCompat.seaLevel(level), pos.z);
        return profile != null ? PMWeatherCompat.seaSurfaceTemp(profile) : original;
    }
}
