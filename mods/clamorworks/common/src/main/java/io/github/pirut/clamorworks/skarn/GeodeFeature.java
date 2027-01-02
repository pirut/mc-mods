package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.FillerBlock;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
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
        if (level.getLevel().dimension() == Level.NETHER) return under(level, cx, cz, context.random());
        NestFields.Plan plan = NestFields.round(level.getSeed(), cx * 16 + 8, cz * 16 + 8, Home.start(level.getLevel(), context.origin()));
        if (plan == null) return false;
        boolean any = false;
        for (int i = 0; i < plan.size(); i++) {
            int x = plan.geodes()[i * 2], z = plan.geodes()[i * 2 + 1];
            if (x >> 4 == cx && z >> 4 == cz) any |= put(level, x, z, 0, context.random()) != null;
        }
        return any;
    }

    /** A chunk of the Nether: the geodes that stand there, and its share of the lode in the middle of the field. */
    private static boolean under(WorldGenLevel level, int cx, int cz, RandomSource random) {
        NestFields.Plan plan = Under.round(level.getLevel(), cx * 16 + 8, cz * 16 + 8);
        if (plan == null) return false;
        boolean any = CaveLodeFeature.guarded(level, plan, cx, cz);
        for (Under.Den d : Under.dens(level.getLevel(), plan)) {
            if (d.x() >> 4 != cx || d.z() >> 4 != cz) continue;
            // Where the floor is level enough it stands on it as it is
            any |= den(level, d.x(), d.y(), d.z(), NEAR, random) != null || hew(level, d.x(), d.y(), d.z(), random) != null;
        }
        return any;
    }

    /** How far up and down geodes of the Nether look for a floor: those that spread, and those whose place was planned. */
    private static final int STOREYS = 22, NEAR = 4;

    /** Cuts the place for a geode out of the rock, or builds it up over a slope or a hole. Null if something stands there that somebody built. */
    @Nullable
    private static BlockPos hew(WorldGenLevel level, int x, int y, int z, RandomSource random) {
        for (BlockPos p : BlockPos.betweenClosed(x - 2, y - 1, z - 2, x + 2, y + GeodeBlock.HEIGHT + 1, z + 2)) if (!Ground.isWild(level.getBlockState(p))) return null;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) Ground.shelf(level, new BlockPos(x + dx, y - 1, z + dz), GeodeBlock.HEIGHT + 2, 4 - Math.max(Math.abs(dx), Math.abs(dz)));
        }
        BlockPos pos = new BlockPos(x, y, z);
        stand(level, pos, SkarnEntity.CINDERS, random, Blocks.BLACKSTONE, Blocks.SMOOTH_BASALT, Blocks.MAGMA_BLOCK);
        return pos;
    }

    /** {@link #put} for caves: on the floor nearest to a height, away from lava. Returns its bottom middle block, or null. Also for a live level. */
    @Nullable
    public static BlockPos den(WorldGenLevel level, int x, int y, int z, RandomSource random) {
        return den(level, x, y, z, STOREYS, random);
    }

    @Nullable
    private static BlockPos den(WorldGenLevel level, int x, int y, int z, int reach, RandomSource random) {
        int floor = Ground.cave(level, x, z, y - 1, reach, GeodeBlock.HEIGHT + 2);
        if (floor == Ground.NONE) return null;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean under = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                if (under && Ground.cave(level, x + dx, z + dz, floor, 2, GeodeBlock.HEIGHT + 1) == Ground.NONE) return null;
                for (int dy = -1; dy <= 2; dy++) if (!level.getBlockState(new BlockPos(x + dx, floor + dy, z + dz)).getFluidState().isEmpty()) return null;
            }
        }
        BlockPos pos = new BlockPos(x, floor + 1, z);
        stand(level, pos, SkarnEntity.CINDERS, random, Blocks.BLACKSTONE, Blocks.SMOOTH_BASALT, Blocks.MAGMA_BLOCK);
        return pos;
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
        stand(level, pos, Mth.clamp(grade, 0, 3), random, Blocks.STONE, Blocks.ANDESITE, Blocks.COBBLESTONE);
        return pos;
    }

    private static void stand(WorldGenLevel level, BlockPos pos, int grade, RandomSource random, Block rock, Block other, Block third) {
        BlockState geode = SkarnContent.GEODE.get().defaultBlockState().setValue(GeodeBlock.GRADE, grade)
                .setValue(GeodeBlock.FACING, Direction.Plane.HORIZONTAL.getRandomDirection(random));
        // A footing of stone, then the geode; the cells round its middle are fillers, as the block itself would place them
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, -1, 2))) {
            boolean under = Math.abs(p.getX() - pos.getX()) <= 1 && Math.abs(p.getZ() - pos.getZ()) <= 1;
            BlockState s = level.getBlockState(p);
            if (under ? !s.isSolidRender(level, p) || random.nextInt(3) > 0 : (Ground.isGround(s) || Ground.isNether(s)) && random.nextInt(2) == 0) {
                level.setBlock(p.immutable(), (random.nextInt(3) == 0 ? third : random.nextBoolean() ? other : rock).defaultBlockState(), Block.UPDATE_CLIENTS);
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
    }
}
