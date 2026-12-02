package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Phantoms only for players in the Overworld band or the upper transition, and only into those bands (never the
 * End, as in vanilla). Vanilla's own night, insomnia and open-sky checks still decide; the sky check reads the
 * Overworld sky tops. The Axis world runs its own spawner ({@link AxisPhantomSpawnerMixin}).
 */
@Mixin(PhantomSpawner.class)
abstract class AxisPhantomMixin {
    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/NaturalSpawner;isValidEmptySpawnBlock(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/entity/EntityType;)Z"))
    private boolean axismundi$phantomsByBand(BlockGetter getter, BlockPos pos, BlockState state, FluidState fluid,
            EntityType<?> type, Operation<Boolean> original,
            @Local(argsOnly = true) ServerLevel level, @Local ServerPlayer player) {
        if (AxisRules.applies(level) && !AxisRules.phantomsSpawn(player.getBlockY(), pos.getY())) return false;
        return original.call(getter, pos, state, fluid, type);
    }
}
