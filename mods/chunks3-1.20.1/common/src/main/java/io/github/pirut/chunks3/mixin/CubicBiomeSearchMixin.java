package io.github.pirut.chunks3.mixin;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.chunks3.compat.CubicBiomes;
import io.github.pirut.chunks3.gen.CubeGenerator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * /locate biome (and anything else searching the level's biomes, such as biome compasses) finds the cubic world's
 * biomes, not the carrier's fixed plains. The world's generator searches first, as it knows its own layout (Earth's
 * ground and caves, a stacked world's layers at their real heights). Only a generator with no search of its own, or
 * one that found nothing, falls back to vanilla's 3D spiral against the generator's biomes.
 *
 * <p>This used to be two injections at the head of the same method; the spiral one ran first and always answered,
 * so a generator's own search was never reached (a stacked world could not find its upper layer's biomes at all).
 */
@Mixin(ServerLevel.class)
abstract class CubicBiomeSearchMixin {
    @Inject(method = "findClosestBiome3d", at = @At("HEAD"), cancellable = true)
    private void chunks3$cubicBiomes(Predicate<Holder<Biome>> filter, BlockPos origin, int radius, int horizontalStep, int verticalStep,
            CallbackInfoReturnable<Pair<BlockPos, Holder<Biome>>> result) {
        CubeGenerator generator = CubicBiomes.generator((ServerLevel) (Object) this);
        if (generator == null) return;
        Pair<BlockPos, Holder<Biome>> own = generator.findBiome(filter, origin, radius, Math.max(1, horizontalStep));
        result.setReturnValue(own != null ? own : CubicBiomes.closest(generator, filter, origin, radius, horizontalStep, verticalStep));
    }
}
