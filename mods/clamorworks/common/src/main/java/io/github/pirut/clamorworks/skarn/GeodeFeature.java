package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.FillerBlock;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** One to three geodes standing together, never near the world's spawn. */
public class GeodeFeature extends Feature<NoneFeatureConfiguration> {
    /** No geode is closer to the world's spawn than this. */
    public static final int CALM = 250;
    private static final int SPREAD = 11, APART = 6;

    public GeodeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    /** True where the ground near spawn is kept free of geodes. */
    static boolean calm(WorldGenLevel level, BlockPos pos) {
        BlockPos spawn = level.getLevelData().getSpawnPos();
        return Mth.square((double) pos.getX() - spawn.getX()) + Mth.square((double) pos.getZ() - spawn.getZ()) < CALM * CALM;
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos centre = context.origin();
        if (!SkarnConfig.skarn() || calm(level, centre)) return false;
        RandomSource random = context.random();
        int count = 1 + random.nextInt(3), n = 0;
        BlockPos[] placed = new BlockPos[count];
        for (int tries = 0; tries < 12 && n < count; tries++) {
            int x = centre.getX() + (tries == 0 ? 0 : random.nextInt(SPREAD * 2 + 1) - SPREAD);
            int z = centre.getZ() + (tries == 0 ? 0 : random.nextInt(SPREAD * 2 + 1) - SPREAD);
            boolean close = false;
            for (int i = 0; i < n; i++) close |= Math.max(Math.abs(placed[i].getX() - x), Math.abs(placed[i].getZ() - z)) < APART;
            if (close) continue;
            BlockPos pos = put(level, x, z, 0, random);
            if (pos != null) placed[n++] = pos;
        }
        return n > 0;
    }

    /**
     * Stands a geode on the ground at a column, if the ground there is level enough. Returns its bottom middle block, or
     * null. Also for a live level.
     */
    @Nullable
    public static BlockPos put(WorldGenLevel level, int x, int z, int grade, RandomSource random) {
        int ground = Ground.find(level, x, z);
        if (ground == Ground.NONE || ground + 4 >= level.getMaxBuildHeight()) return null;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int y = Ground.find(level, x + dx, z + dz);
                if (y == Ground.NONE || Math.abs(y - ground) > 2) return null;
            }
        }
        BlockPos pos = new BlockPos(x, ground + 1, z);
        BlockState geode = SkarnContent.GEODE.get().defaultBlockState().setValue(GeodeBlock.GRADE, Mth.clamp(grade, 0, 3))
                .setValue(GeodeBlock.FACING, Direction.Plane.HORIZONTAL.getRandomDirection(random));
        // A footing of stone, then the geode; the cells round its middle are fillers, as the block itself would place them
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, -1, 2))) {
            boolean under = Math.abs(p.getX() - x) <= 1 && Math.abs(p.getZ() - z) <= 1;
            BlockState s = level.getBlockState(p);
            if (under ? !s.isSolidRender(level, p) || random.nextInt(3) > 0 : Ground.isGround(s) && random.nextInt(2) == 0) {
                level.setBlock(p.immutable(), (random.nextInt(3) == 0 ? Blocks.COBBLESTONE : random.nextBoolean() ? Blocks.ANDESITE : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        level.setBlock(pos, geode, Block.UPDATE_ALL);
        for (int dy = 0; dy < GeodeBlock.HEIGHT; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) level.setBlock(pos.offset(dx, dy, dz), FillerBlock.at(dx, dy, dz), Block.UPDATE_CLIENTS);
                }
            }
        }
        return pos;
    }
}
