package io.github.pirut.microcosm.gen;

/**
 * How the small ground on one block's top lies, column by column, and how it meets what is beside the block, so that
 * the land runs on from block to block with no seam at a block's edge. Plain arithmetic, no Minecraft classes.
 *
 * <p>A column knows the three blocks nearest it (the one beside it along x, the one along z and the one cornerwise)
 * by what each is to it, and how far it is toward each: 0 at the block's middle, a half at its edge.
 * <ul>
 * <li>{@link #PEER}: ground like its own at the same height. Hills are one sheet of noise over the whole world, and
 * how deep and how hilly the ground is blends from block to block.
 * <li>{@link #BRINK}: nothing at this height (a step down, or a block with no ground). The ground rounds off down to
 * the block's own top at the edge, so the land ends in a shoulder and not in a flat wall of earth.
 * <li>{@link #WALL}: a block standing higher. The ground banks up a little against its foot.
 * <li>{@link #WATER}: the sea. The ground runs down to a beach.
 * </ul>
 * Every rule is worked out from the same blocks by the columns on both sides of an edge, so they agree there.
 */
public final class GroundShape {
    private GroundShape() {}

    public static final int NONE = 0, PEER = 1, WATER = 2, WALL = 3, BRINK = 4;
    private static final long HILLS = 0x48494C4CL, FINE = 0x46494E45L, SEAM = 0x5345414DL;

    /** How far a column is toward the nearest block of one kind: 0 for none near, a half at that block's edge. */
    public static double toward(int kind, int besideX, int besideZ, int corner, double wx, double wz) {
        return Math.max(Math.max(besideX == kind ? wx : 0, besideZ == kind ? wz : 0), corner == kind ? Math.min(wx, wz) : 0);
    }

    /**
     * A measure of the ground (how deep, how hilly) blended between a block and those of the three beside it that have
     * ground too: each counts by how near it is, and one with no ground does not count at all. The columns either side
     * of an edge weigh the same blocks the same, whichever of them is missing.
     */
    public static double blend(double own, boolean hasX, double besideX, boolean hasZ, double besideZ, boolean hasCorner, double corner, double wx, double wz) {
        double weight = (1 - wx) * (1 - wz), sum = own * weight;
        if (hasX) { double w = wx * (1 - wz); weight += w; sum += besideX * w; }
        if (hasZ) { double w = (1 - wx) * wz; weight += w; sum += besideZ * w; }
        if (hasCorner) { double w = wx * wz; weight += w; sum += corner * w; }
        return sum / weight;
    }

    /**
     * From 0 to 1 as {@code toward} goes from {@code from} to a half (the block's edge), easing in and out, along a
     * line that wanders with smooth noise in between but is exact at both ends.
     */
    private static double ease(long seed, double x, double z, double scale, double from, double toward) {
        double t = (toward - from) / (0.5 - from);
        if (t <= 0) return 0;
        if (t < 1) t = Math.clamp(t + (Noise.smooth(seed, x / scale, z / scale) - 0.5) * 1.0 * t * (1 - t), 0, 1);
        else t = 1;
        return t * t * (3 - 2 * t);
    }

    /** How much of a beach a column is, 0 to 1, for how far it is toward water. */
    public static double beach(long seed, double x, double z, double strand) {
        return ease(seed ^ SEAM ^ 2, x, z, 16.0, 0.2, strand);
    }

    /**
     * How far under the highest the ground can stand a column's ground lies, 0 to {@code deepest}.
     *
     * @param depth  how deep the ground lies on average here, already blended with the blocks beside
     * @param relief how much it rises and falls here, already blended
     */
    public static double sunk(long seed, double x, double z, double wx, double wz, double depth, double relief, int besideX, int besideZ, int corner, int deepest) {
        // Long, easy slopes with a little unevenness on them: ground to walk over, not to climb.
        double hills = Noise.smooth(seed ^ HILLS, x / 60.0, z / 60.0) * 0.86 + Noise.smooth(seed ^ FINE, x / 17.0, z / 17.0) * 0.14;
        double sunk = Math.clamp(depth + relief * hills, 0, deepest);
        // Against the foot of a higher block the ground banks up, as scree lies against a cliff.
        double foot = ease(seed ^ SEAM ^ 4, x, z, 16.0, 0.3, toward(WALL, besideX, besideZ, corner, wx, wz));
        sunk *= 1 - 0.45 * foot;
        // Where the land stops, it rounds off down to the top of the block it stands on.
        double brink = ease(seed ^ SEAM ^ 3, x, z, 20.0, 0.12, toward(BRINK, besideX, besideZ, corner, wx, wz));
        sunk += (deepest - 1 - sunk) * brink;
        // Toward water the land runs down to a beach level with the block's top, where the sea's own beach takes over.
        double beach = beach(seed, x, z, toward(WATER, besideX, besideZ, corner, wx, wz));
        sunk += (deepest - 1 - sunk) * beach;
        return sunk;
    }
}
