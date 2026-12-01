package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonLandingApproachPhase;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Routes {@link DragonLandingApproachPhase#findNewTarget} podium heightmap lookup (S11) and shifts its
 * {@code findClosestNode} Y=105 query to Y=745 in Axis Mundi's End band (S1).
 */
@Mixin(DragonLandingApproachPhase.class)
abstract class DragonLandingApproachPhaseMixin extends AbstractDragonPhaseInstance {
    protected DragonLandingApproachPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @Redirect(
            method = "findNewTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$landingApproachHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @ModifyConstant(method = "findNewTarget", constant = @Constant(doubleValue = 105.0D))
    private double axismundi$shiftLandingApproachNodeY(double vanillaY) {
        return AxisWorlds.isAxisWorld(this.dragon.level()) ? vanillaY + AxisBands.END_OFFSET : vanillaY;
    }
}
