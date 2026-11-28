package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonDeathPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonLandingPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonTakeoffPhase;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Routes End podium heightmap queries in dragon tick phases to Axis Mundi's End band (S11). */
@Mixin({DragonDeathPhase.class, DragonLandingPhase.class, DragonTakeoffPhase.class})
abstract class DragonPhaseTickHeightMixin {
    @Redirect(
            method = "doServerTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$phaseTickHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }
}
