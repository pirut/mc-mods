package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.compat.WeatherProfile;
import io.github.pirut.chunks3.compat.PMWeatherCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Enables PM Weather chunk moisture storage/sync in cubic worlds and initializes moisture from regional climate. */
@Pseudo
@Mixin(targets = "dev.protomanly.pmweather.seasons.MoistureHandler", remap = false)
abstract class PMWeatherMoistureMixin {
    @ModifyExpressionValue(method = "setMoistureOnChunk", require = 0,
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/Level;OVERWORLD:Lnet/minecraft/resources/ResourceKey;"))
    private static ResourceKey<Level> chunks3$earthSetMoisture(ResourceKey<Level> original,
                                                                     @Local(argsOnly = true) Level level) {
        return Cubic.isCubic(level.dimension()) ? level.dimension() : original;
    }

    @ModifyExpressionValue(method = "HandleChunkData", require = 0,
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/Level;OVERWORLD:Lnet/minecraft/resources/ResourceKey;"))
    private static ResourceKey<Level> chunks3$earthHandleChunkData(ResourceKey<Level> original,
                                                                         @Local Level level) {
        return level != null && Cubic.isCubic(level.dimension()) ? level.dimension() : original;
    }

    @ModifyReturnValue(method = "getStartMoisture", at = @At("RETURN"), require = 0)
    private static float chunks3$regionalStartMoisture(float original,
                                                             @Local(argsOnly = true) Level level,
                                                             @Local(argsOnly = true) ChunkAccess chunk) {
        BlockPos center = chunk.getPos().getMiddleBlockPosition(level == null ? 63 : PMWeatherCompat.seaLevel(level));
        int y = PMWeatherCompat.surfaceY(level, center.getX(), center.getZ());
        WeatherProfile profile = PMWeatherCompat.profile(level, center.getX() + 0.5, y, center.getZ() + 0.5);
        return profile != null ? (float) profile.moisture() : original;
    }
}
