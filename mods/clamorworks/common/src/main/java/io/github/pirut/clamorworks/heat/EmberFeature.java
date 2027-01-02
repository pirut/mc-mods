package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.LodeFeature;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Lands;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A small ember lode, scorched into the ground, with basalt and magma at its rim. Never near the spawn; richer farther out. */
public final class EmberFeature extends Feature<NoneFeatureConfiguration> {
    /** Blocks from the spawn to the nearest one there can be. */
    private static final int FAR = 700;

    public EmberFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (level.getLevel() == null) return false;
        BlockPos at = context.origin(), spawn = Lands.cubic(level.getLevel()) ? SkarnWorld.start(level.getLevel(), at) : level.getLevelData().getSpawnPos();
        double far = Math.sqrt(Mth.square((double) at.getX() - spawn.getX()) + Mth.square((double) at.getZ() - spawn.getZ()));
        return far >= FAR && grow(level, at, 3 + context.random().nextInt(3), Math.min(LodeBlock.MAX_RICHNESS, 3 + (int) (far / 1500)), context.random()) > 0;
    }

    /** Lays one round a column and returns how many blocks of ember it has. Also for a live level (demo world). */
    public static int grow(WorldGenLevel level, BlockPos centre, int radius, int richness, RandomSource random) {
        int placed = LodeFeature.grow(level, centre, HeatContent.LODE_EMBER.get(), radius, richness, random);
        if (placed == 0) return 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int rim = radius + 2;
        for (int x = -rim; x <= rim; x++) {
            for (int z = -rim; z <= rim; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > rim || random.nextInt(3) == 0) continue;
                // Only what lies open at the height of the lode: no digging about under hills
                for (int y = 3; y >= -3; y--) {
                    p.setWithOffset(centre, x, y, z);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir() || s.canBeReplaced()) continue;
                    if (s.getBlock() instanceof LodeBlock || !s.isSolidRender(level, p) || !level.getBlockState(p.above()).canBeReplaced() || !s.getFluidState().isEmpty()) break;
                    level.setBlock(p, (random.nextInt(7) == 0 ? Blocks.MAGMA_BLOCK : random.nextBoolean() ? Blocks.SMOOTH_BASALT : Blocks.BLACKSTONE).defaultBlockState(), Block.UPDATE_CLIENTS);
                    break;
                }
            }
        }
        return placed;
    }
}
