package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No snow layers and no rain or snow into cauldrons outside the Overworld band. */
@Mixin(ServerLevel.class)
abstract class AxisPrecipitationMixin {
    @WrapOperation(method = "tickPrecipitation",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean axismundi$snowOnlyInOverworldBand(Biome biome, LevelReader level, BlockPos pos, Operation<Boolean> original) {
        if (AxisWorlds.isAxisWorld((ServerLevel) (Object) this) && !AxisBands.hasWeather(pos.getY())) return false;
        return original.call(biome, level, pos);
    }

    @WrapOperation(method = "tickPrecipitation",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation axismundi$precipitationOnlyInOverworldBand(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        if (AxisWorlds.isAxisWorld((ServerLevel) (Object) this) && !AxisBands.hasWeather(pos.getY())) {
            return Biome.Precipitation.NONE;
        }
        return original.call(biome, pos);
    }
}
