package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonTakeoffPhase;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Routes {@link DragonTakeoffPhase} podium heightmap lookup (S11) and shifts its {@code findClosestNode}
 * Y=105 query to Y=745 in Axis Mundi's End band (S1).
 */
@Mixin(DragonTakeoffPhase.class)
abstract class DragonTakeoffPhaseMixin extends AbstractDragonPhaseInstance {
    protected DragonTakeoffPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @Redirect(
            method = "doServerTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$takeoffHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @ModifyConstant(method = "findNewTarget", constant = @Constant(doubleValue = 105.0D))
    private double axismundi$shiftTakeoffNodeY(double vanillaY) {
        return AxisWorlds.isAxisWorld(this.dragon.level()) ? vanillaY + AxisBands.END_OFFSET : vanillaY;
    }
}
