package io.github.pirut.clamorworks.skarn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * Where the nests of a world lie, worked out from its seed alone: one place in each square of land or none, and round it 6 to 20
 * geodes. Every chunk asks for itself and puts down those that fall into it, so a field may be wider than what a feature can reach. Plain
 * arithmetic: safe on any thread.
 */
final class NestFields {
    /** The side of a square that holds at most one field, in chunks, and how far its middle stays from the edge. */
    private static final int SQUARE = 18, MARGIN = 4;
    private static final double SHARE = 0.75;
    /** The farthest a geode lies from the middle of its field, in blocks. */
    static final int WIDE = 44;
    /** Blocks between two geodes. */
    private static final int APART = 7;

    /** In the Nether fields are as near as anything can be to each other, larger, and only kept off the place under the start of the world. */
    static final int CINDER_CALM = 110;
    /** Heights between which the middle of a field lies there, over the lowest block. */
    private static final int LOW = 40, HIGH = 92;

    /** What lies in the middle of a field of the Nether, under guard; on open land there is nothing. */
    static final int BARE = -1, QUARTZ = 0, GLOW = 1, ANCIENT = 2;

    /**
     * @param x,z the middle. @param y about its height, in the Nether; else it lies on the ground. @param geodes x and z of each, in turn.
     * @param lode {@link #BARE}, {@link #QUARTZ}, ...
     */
    record Plan(int x, int y, int z, int[] geodes, int lode) {
        int size() {
            return geodes.length / 2;
        }

        /** How far the lode reaches from the middle. */
        int lodeRadius() {
            return lode == BARE ? 0 : lode == ANCIENT ? 4 : 7;
        }

        /** All of it moved aside, and its height known. */
        Plan at(int dx, int height, int dz) {
            int[] to = geodes.clone();
            for (int i = 0; i < to.length; i++) to[i] += (i & 1) == 0 ? dx : dz;
            return new Plan(x + dx, height, z + dz, to, lode);
        }
    }

    /** The field of a square, or null. {@code spawn}: the start of the world ({@link Home}); fields keep {@link GeodeFeature#CALM} blocks away from it and are larger farther out. */
    @Nullable
    static Plan at(long seed, int squareX, int squareZ, BlockPos spawn) {
        return at(seed, squareX, squareZ, spawn, false);
    }

    /**
     * {@code cinder}: that of the Nether, which keeps only a little way off {@code spawn}, then the place under the start of the world. Whether it really is
     * there is up to {@link Under}; its {@code y} counts from the lowest block of that land.
     */
    @Nullable
    static Plan at(long seed, int squareX, int squareZ, BlockPos spawn, boolean cinder) {
        if (cinder) seed = seed * 31 ^ 0xC1DE25L;
        SplittableRandom r = new SplittableRandom(seed * 0x9E3779B97F4A7C15L ^ squareX * 0x632BE59BD9B4E019L ^ squareZ * 0xD1B54A32D192ED03L ^ 0x5ca2L);
        boolean there = r.nextDouble() < SHARE;
        int x = (squareX * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN)) * 16 + r.nextInt(16);
        int z = (squareZ * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN)) * 16 + r.nextInt(16);
        if (cinder) {
            double off = Math.hypot(x - spawn.getX(), z - spawn.getZ());
            if (!there || off < CINDER_CALM + WIDE) return null;
            int many = Math.min(20, 8 + r.nextInt(6) + (int) Math.min(8, off / 200));
            int y = LOW + r.nextInt(HIGH - LOW), die = r.nextInt(10), lode = die < 4 ? ANCIENT : die < 7 ? QUARTZ : GLOW;
            return new Plan(x, y, z, scatter(x, z, many, 16 + many * 1.6, lode == ANCIENT ? 7 : 10, r), lode);
        }
        double far = Math.hypot(x - spawn.getX(), z - spawn.getZ());
        if (!there || far < GeodeFeature.CALM + WIDE) return null;
        int want = Math.min(20, 6 + r.nextInt(5) + (int) Math.min(10, (far - GeodeFeature.CALM) / 260));
        return new Plan(x, 64, z, scatter(x, z, want, 12 + want * 1.6, r), BARE);
    }

    /** Places for {@code want} geodes round a point, {@link #APART} blocks from each other. There may be fewer if it gets tight. */
    static int[] scatter(int x, int z, int want, double wide, SplittableRandom r) {
        return scatter(x, z, want, wide, 0, r);
    }

    /** {@code free}: none so near to the point itself. */
    private static int[] scatter(int x, int z, int want, double wide, double free, SplittableRandom r) {
        int[] out = new int[want * 2];
        int n = 0;
        for (int tries = 0; tries < want * 20 && n < want; tries++) {
            double a = r.nextDouble() * Math.PI * 2, d = free + Math.sqrt(r.nextDouble()) * (Math.min(wide, WIDE) - free);
            int gx = x + (int) Math.round(Math.cos(a) * d), gz = z + (int) Math.round(Math.sin(a) * d);
            boolean room = true;
            for (int i = 0; i < n; i++) room &= Math.max(Math.abs(out[i * 2] - gx), Math.abs(out[i * 2 + 1] - gz)) >= APART;
            if (!room) continue;
            out[n * 2] = gx;
            out[n * 2 + 1] = gz;
            n++;
        }
        return n == want ? out : Arrays.copyOf(out, n * 2);
    }

    /** The square a point lies in, as one number. */
    static long square(int x, int z) {
        int side = SQUARE * 16;
        return ChunkPos.asLong(Math.floorDiv(x, side), Math.floorDiv(z, side));
    }

    /** Every planned field whose middle lies within {@code blocks} of a point. */
    static List<Plan> around(long seed, int x, int z, int blocks, BlockPos spawn) {
        return around(seed, x, z, blocks, spawn, false);
    }

    static List<Plan> around(long seed, int x, int z, int blocks, BlockPos spawn, boolean cinder) {
        List<Plan> out = new ArrayList<>();
        int side = SQUARE * 16;
        for (int sx = Math.floorDiv(x - blocks, side); sx <= Math.floorDiv(x + blocks, side); sx++) {
            for (int sz = Math.floorDiv(z - blocks, side); sz <= Math.floorDiv(z + blocks, side); sz++) {
                Plan p = at(seed, sx, sz, spawn, cinder);
                if (p != null && Math.hypot(p.x - x, p.z - z) <= blocks) out.add(p);
            }
        }
        return out;
    }

    /** The field whose land a point lies on, or null. */
    @Nullable
    static Plan round(long seed, int x, int z, BlockPos spawn) {
        return round(seed, x, z, spawn, false);
    }

    @Nullable
    static Plan round(long seed, int x, int z, BlockPos spawn, boolean cinder) {
        int side = SQUARE * 16;
        // Fields keep so far from the edge of their square that only its own can reach a point
        Plan p = at(seed, Math.floorDiv(x, side), Math.floorDiv(z, side), spawn, cinder);
        return p != null && Math.hypot(p.x - x, p.z - z) <= WIDE + 12 ? p : null;
    }

    private NestFields() {}
}
