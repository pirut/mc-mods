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

    /** @param x,z the middle. @param geodes x and z of each, in turn */
    record Plan(int x, int z, int[] geodes) {
        int size() {
            return geodes.length / 2;
        }
    }

    /** The field of a square, or null. {@code spawn}: the start of the world ({@link Home}); fields keep {@link GeodeFeature#CALM} blocks away from it and are larger farther out. */
    @Nullable
    static Plan at(long seed, int squareX, int squareZ, BlockPos spawn) {
        SplittableRandom r = new SplittableRandom(seed * 0x9E3779B97F4A7C15L ^ squareX * 0x632BE59BD9B4E019L ^ squareZ * 0xD1B54A32D192ED03L ^ 0x5ca2L);
        boolean there = r.nextDouble() < SHARE;
        int x = (squareX * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN)) * 16 + r.nextInt(16);
        int z = (squareZ * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN)) * 16 + r.nextInt(16);
        double far = Math.hypot(x - spawn.getX(), z - spawn.getZ());
        if (!there || far < GeodeFeature.CALM + WIDE) return null;
        int want = Math.min(20, 6 + r.nextInt(5) + (int) Math.min(10, (far - GeodeFeature.CALM) / 260));
        return new Plan(x, z, scatter(x, z, want, 12 + want * 1.6, r));
    }

    /** Places for {@code want} geodes round a point, {@link #APART} blocks from each other. There may be fewer if it gets tight. */
    static int[] scatter(int x, int z, int want, double wide, SplittableRandom r) {
        int[] out = new int[want * 2];
        int n = 0;
        for (int tries = 0; tries < want * 20 && n < want; tries++) {
            double a = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * Math.min(wide, WIDE);
            int gx = x + (int) Math.round(Math.cos(a) * d), gz = z + (int) Math.round(Math.sin(a) * d);
            boolean free = true;
            for (int i = 0; i < n; i++) free &= Math.max(Math.abs(out[i * 2] - gx), Math.abs(out[i * 2 + 1] - gz)) >= APART;
            if (!free) continue;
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
        List<Plan> out = new ArrayList<>();
        int side = SQUARE * 16;
        for (int sx = Math.floorDiv(x - blocks, side); sx <= Math.floorDiv(x + blocks, side); sx++) {
            for (int sz = Math.floorDiv(z - blocks, side); sz <= Math.floorDiv(z + blocks, side); sz++) {
                Plan p = at(seed, sx, sz, spawn);
                if (p != null && Math.hypot(p.x - x, p.z - z) <= blocks) out.add(p);
            }
        }
        return out;
    }

    /** The field whose land a point lies on, or null. */
    @Nullable
    static Plan round(long seed, int x, int z, BlockPos spawn) {
        int side = SQUARE * 16;
        // Fields keep so far from the edge of their square that only its own can reach a point
        Plan p = at(seed, Math.floorDiv(x, side), Math.floorDiv(z, side), spawn);
        return p != null && Math.hypot(p.x - x, p.z - z) <= WIDE + 12 ? p : null;
    }

    private NestFields() {}
}
