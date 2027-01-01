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

/** The nests: runs once in every chunk and puts down the geodes that {@link NestFields} has planned there. */
public class GeodeFeature extends Feature<NoneFeatureConfiguration> {
    /** No geode is closer to the start of the world than this. */
    public static final int CALM = 250;

    public GeodeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    /** True where the ground near the start of the world, or near its spawn point if that was moved, is kept free of geodes. */
    static boolean calm(WorldGenLevel level, BlockPos pos) {
        return near(pos, level.getLevelData().getSpawnPos()) || near(pos, Home.start(level.getLevel(), pos));
    }

    private static boolean near(BlockPos pos, BlockPos to) {
        return Mth.square((double) pos.getX() - to.getX()) + Mth.square((double) pos.getZ() - to.getZ()) < CALM * CALM;
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (!SkarnConfig.skarn() || level.getLevel() == null) return false;
        int cx = context.origin().getX() >> 4, cz = context.origin().getZ() >> 4;
        NestFields.Plan plan = NestFields.round(level.getSeed(), cx * 16 + 8, cz * 16 + 8, Home.start(level.getLevel(), context.origin()));
        if (plan == null) return false;
        boolean any = false;
        for (int i = 0; i < plan.size(); i++) {
            int x = plan.geodes()[i * 2], z = plan.geodes()[i * 2 + 1];
            if (x >> 4 == cx && z >> 4 == cz) any |= put(level, x, z, 0, context.random()) != null;
        }
        return any;
    }

    /**
     * Stands a geode on the ground at a column, if the ground there is level enough. Returns its bottom middle block, or
     * null. Also for a live level.
     */
    @Nullable
    public static BlockPos put(WorldGenLevel level, int x, int z, int grade, RandomSource random) {
        int ground = Ground.find(level, x, z);
        if (ground == Ground.NONE || ground + 4 >= Ground.high(level)) return null;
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
