package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonLandingApproachPhase;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Routes End podium heightmap queries in {@link DragonLandingApproachPhase#findNewTarget} to the End band (S11). */
@Mixin(DragonLandingApproachPhase.class)
abstract class DragonLandingApproachPhaseMixin {
    @Redirect(
            method = "findNewTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$landingApproachHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }
}
