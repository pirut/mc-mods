package io.github.pirut.clamorworks.core.choir;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Where the Mother Seams of a world lie, and the shape of the hall round one. Places come from the world's seed alone, one in each square of land; after
 * one has fallen the next of its square is somewhere else. The hall is a round dome with three side halls, and as many galleries that lead out of it.
 */
public final class Seams {
    /** The side of a square that has one, in blocks, and how far from where the Nether begins for people the nearest can be. */
    public static final int SQUARE = 1200, CALM = 420;
    private static final int MARGIN = 90;

    /** @param turn how many have fallen in this square before it */
    public record Place(int squareX, int squareZ, int turn, int x, int z) {}

    /** The place in a square, or null if it has none far enough from ({@code homeX}, {@code homeZ}). */
    public static Place at(long seed, int squareX, int squareZ, int turn, int homeX, int homeZ) {
        SplittableRandom r = new SplittableRandom(seed * 0x9E3779B97F4A7C15L ^ squareX * 0x632BE59BD9B4E019L ^ squareZ * 0xD1B54A32D192ED03L ^ turn * 0x2545F4914F6CDD1DL ^ 0x5ea3L);
        for (int tries = 0; tries < 12; tries++) {
            int x = squareX * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN), z = squareZ * SQUARE + MARGIN + r.nextInt(SQUARE - 2 * MARGIN);
            if (Math.hypot(x - homeX, z - homeZ) >= CALM) return new Place(squareX, squareZ, turn, x, z);
        }
        return null;
    }

    public static int square(int v) {
        return Math.floorDiv(v, SQUARE);
    }

    // ------------------------------------------------------------------ the hall

    /** The dome, the side halls and how far their middles are from that of the dome, the galleries. All in blocks. */
    public static final int DOME = 24, HIGH = 22, SIDE = 14, SIDE_HIGH = 13, SIDE_OUT = 44;
    private static final int PASSAGE = 6, PASSAGE_HIGH = 9, GALLERY = 4, GALLERY_HIGH = 7, GALLERY_OUT = 72;
    /** No part of it is farther from its middle than this, flat; how deep its floor goes. */
    public static final int REACH = GALLERY_OUT + GALLERY + 2, FLOOR = 3;

    /** What becomes of a block: nothing, air, one of the floor, or one of the wall that only matters where there is lava. */
    public enum Part { KEEP, OPEN, GROUND, WALL }

    private final double[] cos = new double[3], sin = new double[3];

    /** @param seed the same hall for the same number */
    public Seams(long seed) {
        double turn = new SplittableRandom(seed ^ 0x4a11L).nextDouble() * Math.PI * 2;
        for (int i = 0; i < 3; i++) {
            cos[i] = Math.cos(turn + i * Math.PI * 2 / 3);
            sin[i] = Math.sin(turn + i * Math.PI * 2 / 3);
        }
    }

    /**
     * How high it is open over a place on its floor, seen from the middle; -1 where it isn't. {@code more}: with everything so many blocks wider and
     * higher, for the wall round it.
     */
    public double roof(int x, int z, int more) {
        double best = dome(x * (double) x + z * (double) z, DOME + more, HIGH + more);
        for (int i = 0; i < 3; i++) {
            double dx = x - cos[i] * SIDE_OUT, dz = z - sin[i] * SIDE_OUT;
            best = Math.max(best, dome(dx * dx + dz * dz, SIDE + more, SIDE_HIGH + more));
            double along = x * cos[i] + z * sin[i], across = z * cos[i] - x * sin[i];
            if (along > 0 && along < SIDE_OUT) best = Math.max(best, dome(across * across, PASSAGE + more, PASSAGE_HIGH + more));
            // The gallery goes out on the other side, between two side halls
            if (along < 0 && -along < GALLERY_OUT + more) best = Math.max(best, dome(across * across, GALLERY + more, GALLERY_HIGH + more));
        }
        return best;
    }

    private static double dome(double square, double wide, double high) {
        double left = 1 - square / (wide * wide);
        return left < 0 ? -1 : high * Math.sqrt(left);
    }

    /** What is at a block, seen from the middle of the floor: y 0 is the lowest open one. {@code inner} and {@code outer}: the {@link #roof} with 0 and with 2 more. */
    public static Part part(int y, double inner, double outer) {
        if (y >= 0) return y <= inner ? Part.OPEN : y <= outer ? Part.WALL : Part.KEEP;
        return y >= -FLOOR && (y == -1 ? outer : inner) >= 0 ? Part.GROUND : Part.KEEP;
    }

    public Part part(int x, int y, int z) {
        return part(y, roof(x, z, 0), roof(x, z, 2));
    }

    /** Geodes in one side hall at most, and blocks between two of them. Halls are so far apart that each is a field of nests of its own. */
    public static final int GEODES = 14, APART = 6;

    /** Where the geodes stand: x and z of each, from the middle of the hall, those of one side hall after the other. */
    public List<int[]> geodes(long seed) {
        SplittableRandom r = new SplittableRandom(seed ^ 0x6e0deL);
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            double cx = cos[i] * SIDE_OUT, cz = sin[i] * SIDE_OUT;
            int first = out.size();
            for (int tries = 0; tries < 900 && out.size() - first < GEODES; tries++) {
                double a = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * (SIDE - 2);
                int x = (int) Math.round(cx + Math.cos(a) * d), z = (int) Math.round(cz + Math.sin(a) * d);
                boolean free = true;
                for (int k = first; k < out.size(); k++) free &= Math.max(Math.abs(out.get(k)[0] - x), Math.abs(out.get(k)[1] - z)) >= APART;
                // Not in the way through
                free &= Math.hypot(x, z) > SIDE_OUT - SIDE + 3;
                if (free) out.add(new int[] {x, z});
            }
        }
        return out;
    }

    /** How good a floor is for a hall: room over it counts, lava at its height doesn't do. {@code room}: open blocks over it. */
    public static double worth(int room, boolean lava) {
        return Math.min(room, HIGH) - (lava ? 30 : 0);
    }
}
