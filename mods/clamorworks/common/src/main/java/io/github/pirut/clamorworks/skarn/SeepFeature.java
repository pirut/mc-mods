package io.github.pirut.clamorworks.skarn;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A few crude seeps within walking distance of each other, each in a dark stained ring, far enough apart for a seep jack each. */
public class SeepFeature extends Feature<NoneFeatureConfiguration> {
    private static final int SPREAD = 11, APART = 5;

    public SeepFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        BlockPos at = context.origin();
        if (context.level().getLevel() == null || Home.of(context.level().getLevel(), at.getX(), at.getZ()).near(at.getX(), at.getZ(), SPREAD + 2)) return false;
        return grow(context.level(), at, 2 + context.random().nextInt(4), context.random()) > 0;
    }

    /** Opens up to {@code count} seeps round a column and returns how many there are. Also for a live level. */
    public static int grow(WorldGenLevel level, BlockPos centre, int count, RandomSource random) {
        BlockPos[] placed = new BlockPos[count];
        int n = 0;
        for (int tries = 0; tries < count * 6 && n < count; tries++) {
            int x = centre.getX() + (n == 0 ? 0 : random.nextInt(SPREAD * 2 + 1) - SPREAD);
            int z = centre.getZ() + (n == 0 ? 0 : random.nextInt(SPREAD * 2 + 1) - SPREAD);
            int y = Ground.find(level, x, z);
            if (y == Ground.NONE) continue;
            BlockPos pos = new BlockPos(x, y, z);
            boolean close = false;
            for (int i = 0; i < n; i++) close |= Math.max(Math.abs(placed[i].getX() - x), Math.abs(placed[i].getZ() - z)) < APART;
            if (close) continue;
            Ground.surface(level, pos, SkarnContent.SEEP.get().defaultBlockState());
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
                if (p.equals(pos) || random.nextInt(4) == 0 || !Ground.isGround(level.getBlockState(p)) || !level.getBlockState(p.above()).canBeReplaced()) continue;
                Ground.surface(level, p.immutable(), (random.nextBoolean() ? Blocks.COARSE_DIRT : Blocks.COBBLED_DEEPSLATE).defaultBlockState());
            }
            BlockPos below = pos.below();
            if (Ground.isGround(level.getBlockState(below))) level.setBlock(below, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            placed[n++] = pos;
        }
        return n;
    }
}
