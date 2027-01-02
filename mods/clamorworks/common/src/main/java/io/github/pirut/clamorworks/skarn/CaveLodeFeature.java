package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.nether.NetherContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

/**
 * A patch of a lode on the floor of a cave: the one nearest to where it is tried, if there is room for a drill. Besides these, which lie anywhere in
 * the Nether, every nest there has one in its middle: see {@link #guarded}.
 */
public class CaveLodeFeature extends Feature<LodeFeature.Config> {
    /** How far up and down a floor is looked for, and how many free blocks there have to be over it. */
    private static final int STOREYS = 12, ROOM = 4;
    /** So much of a patch there has to be, or it isn't laid at all. */
    private static final double WHOLE = 0.5;

    public CaveLodeFeature() {
        super(LodeFeature.Config.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<LodeFeature.Config> context) {
        LodeFeature.Config c = context.config();
        WorldGenLevel level = context.level();
        if (level.getLevel() == null) return false;
        BlockPos at = context.origin();
        // Nests have their own
        NestFields.Plan nest = Under.round(level.getLevel(), at.getX(), at.getZ());
        if (nest != null && Math.hypot(nest.x() - at.getX(), nest.z() - at.getZ()) < nest.lodeRadius() + c.maxRadius() + 6) return false;
        return grow(level, at, c.lode(), Mth.nextInt(context.random(), Math.min(c.minRadius(), c.maxRadius()), c.maxRadius()), c.richness(), context.random()) > 0;
    }

    /** Lays a patch on the floor nearest to a place and returns how many blocks it covers. Also for a live level. */
    public static int grow(WorldGenLevel level, BlockPos near, Block lode, int radius, int richness, RandomSource random) {
        int middle = Ground.cave(level, near.getX(), near.getZ(), near.getY() - 1, STOREYS, ROOM);
        if (middle == Ground.NONE || !lode.defaultBlockState().hasProperty(LodeBlock.RICHNESS)) return 0;
        int seen = 0, free = 0;
        for (int x = -radius; x <= radius; x += 2) {
            for (int z = -radius; z <= radius; z += 2) {
                if (x * x + z * z > radius * radius) continue;
                seen++;
                if (Ground.cave(level, near.getX() + x, near.getZ() + z, middle, 3, ROOM - 1) != Ground.NONE) free++;
            }
        }
        if (free < seen * WHOLE) return 0;
        float a = random.nextFloat() * Mth.TWO_PI, b = random.nextFloat() * Mth.TWO_PI;
        int placed = 0;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (lay(level, near.getX() + x, near.getZ() + z, middle, 3, lode, part(x, z, radius, a, b), richness, random.nextFloat())) placed++;
            }
        }
        return placed;
    }

    /** The share of a chunk in the lode that lies in the middle of a nest. Every chunk comes to the same patch by itself. */
    static boolean guarded(WorldGenLevel level, NestFields.Plan nest, int cx, int cz) {
        return patch(level, nest, cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15, false) > 0;
    }

    /**
     * Lays again what the world has poured over since: on basalt the game puts pools of lava on level floor, also across the border into a chunk that is
     * done already. For a level in which all of that land is loaded, once, when a nest is seen for the first time. What was built there stays. Returns how
     * many blocks were missing and are there now.
     */
    static int mend(ServerLevel level, NestFields.Plan nest) {
        int r = nest.lodeRadius();
        return patch(level, nest, nest.x() - r, nest.z() - r, nest.x() + r, nest.z() + r, true);
    }

    /** How much higher or lower than the middle a block of the lode may lie. */
    private static final int SLOPE = 2;

    /** @param missing only where no lode is. Returns how many blocks were laid. */
    private static int patch(WorldGenLevel level, NestFields.Plan nest, int fromX, int fromZ, int toX, int toZ, boolean missing) {
        int r = nest.lodeRadius(), laid = 0;
        if (r == 0) return 0;
        Block lode = switch (nest.lode()) {
            case NestFields.ANCIENT -> NetherContent.LODE_ANCIENT.get();
            case NestFields.QUARTZ -> NetherContent.LODE_QUARTZ.get();
            default -> NetherContent.LODE_GLOW.get();
        };
        for (int x = Math.max(fromX, nest.x() - r); x <= Math.min(toX, nest.x() + r); x++) {
            for (int z = Math.max(fromZ, nest.z() - r); z <= Math.min(toZ, nest.z() + r); z++) {
                // By the column alone: the same nest may lie at another height in another level
                long die = Mth.getSeed(x, 0, z) >> 20;
                double d = part(x - nest.x(), z - nest.z(), r, nest.x() & 7, nest.z() & 7);
                int rich = nest.lode() == NestFields.ANCIENT ? 4 : 6;
                float roll = (die & 1023) / 1024f;
                if (d > 1 || ragged(d, roll) || missing && has(level, x, nest.y() - 1, z)) continue;
                // This one is whole: where the cave has no level floor it gets one
                if (lay(level, x, z, nest.y() - 1, SLOPE, lode, d, rich, roll)
                        || level(level, x, nest.y() - 1, z, d) && lay(level, x, z, nest.y() - 1, 0, lode, d, rich, roll)) laid++;
            }
        }
        return laid;
    }

    private static boolean has(WorldGenLevel level, int x, int y, int z) {
        for (int dy = -SLOPE; dy <= SLOPE; dy++) if (level.getBlockState(new BlockPos(x, y + dy, z)).getBlock() instanceof LodeBlock) return true;
        return false;
    }

    /** Makes the floor of one column of a patch, unless something stands there that somebody built. */
    private static boolean level(WorldGenLevel level, int x, int y, int z, double d) {
        for (int dy = 0; dy <= ROOM; dy++) if (!Ground.isWild(level.getBlockState(new BlockPos(x, y + dy, z)))) return false;
        // Thickest in the middle where it hangs
        Ground.shelf(level, new BlockPos(x, y, z), ROOM, 2 + (int) Math.round(3 * (1 - d)));
        return true;
    }

    /** The last ring is ragged. */
    private static boolean ragged(double d, float die) {
        return d > 0.82 && die < 0.33f;
    }

    /** How far out a block lies in a patch, 0 to 1; more if it is outside. Two slow waves round the rim, so that none is a plain circle. */
    private static double part(int x, int z, int radius, float a, float b) {
        double angle = Mth.atan2(z, x), rim = radius * (0.86 + 0.09 * Math.sin(2 * angle + a) + 0.05 * Math.sin(5 * angle + b));
        return Math.sqrt(x * x + z * z) / Math.max(1, rim);
    }

    private static boolean lay(WorldGenLevel level, int x, int z, int middle, int slope, Block lode, double d, int richness, float die) {
        if (d > 1 || ragged(d, die)) return false;
        int y = Ground.cave(level, x, z, middle, slope, ROOM - 1);
        if (y == Ground.NONE) return false;
        int rich = Mth.clamp((int) Math.round(richness * (1.05 - 0.85 * d) + die * 1.6 - 0.8), 0, LodeBlock.MAX_RICHNESS);
        BlockPos pos = new BlockPos(x, y, z);
        if (level.getBlockState(pos.above()).getBlock() instanceof BushBlock) level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        Ground.surface(level, pos, lode.defaultBlockState().setValue(LodeBlock.RICHNESS, rich));
        // Firm ground under it, and nothing that runs out when it is dug
        if (Ground.isOpen(level.getBlockState(pos.below())) || level.getBlockState(pos.below()).is(Blocks.GRAVEL)) {
            level.setBlock(pos.below(), Blocks.BLACKSTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return true;
    }
}
