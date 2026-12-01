package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Monsters in the Nether band spawn by the Nether's light rule (block light up to 15 allowed, raw light at most
 * 7), as in vanilla's Nether; elsewhere the carrier's Overworld rule stands (no block light, light 0..7).
 */
@Mixin(Monster.class)
abstract class AxisMonsterSpawnLightMixin {
    @WrapOperation(method = "isDarkEnoughToSpawn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;monsterSpawnBlockLightLimit()I"))
    private static int axismundi$blockLightLimitByBand(DimensionType type, Operation<Integer> original,
            @Local(argsOnly = true) ServerLevelAccessor level, @Local(argsOnly = true) BlockPos pos) {
        if (AxisRules.applies(level.getLevel()) && AxisRules.netherSpawnLight(pos.getY())) {
            return AxisRules.NETHER_SPAWN_BLOCK_LIGHT_LIMIT;
        }
        return original.call(type);
    }

    @WrapOperation(method = "isDarkEnoughToSpawn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;monsterSpawnLightTest()Lnet/minecraft/util/valueproviders/IntProvider;"))
    private static IntProvider axismundi$lightTestByBand(DimensionType type, Operation<IntProvider> original,
            @Local(argsOnly = true) ServerLevelAccessor level, @Local(argsOnly = true) BlockPos pos) {
        if (AxisRules.applies(level.getLevel()) && AxisRules.netherSpawnLight(pos.getY())) {
            return AxisRules.NETHER_SPAWN_LIGHT_TEST;
        }
        return original.call(type);
    }
}
