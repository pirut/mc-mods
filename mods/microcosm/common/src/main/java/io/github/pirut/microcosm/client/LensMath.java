package io.github.pirut.microcosm.client;

/**
 * The sums behind {@link TinyLens}, with nothing of the game in them. Distances are in the player's own blocks: a small
 * player's block is a small block, whichever way the small world is drawn.
 */
public final class LensMath {
    private LensMath() {}

    /** How many times smaller a small player is. */
    static final double SMALLEST = 128;
    /** The view of a small eye is this much wider, and never wider than {@link #WIDEST} degrees. */
    static final double WIDER = 1.2, WIDEST = 112;
    /** Looking at nothing near, a small eye is sharp out to here; then it softens, and is as soft as it gets this many times further off. */
    static final double SHARP = 64, SOFTENS = 5;
    /** What a small eye looks at is sharp, and so is all up to this many times as far. */
    static final double PAST = 1.5;
    /** The block outline check stops here. A giant can be visible much farther away. */
    static final double FOCUS_REACH = 256;
    /** The air starts to show between a small eye and what is this far off, and is as thick as it gets by {@link #HAZE_FULL}. */
    static final double HAZE_START = 96, HAZE_FULL = 1400;
    /** How much of a far thing's colour the air takes at most. */
    static final double HAZE_MOST = 0.38;

    /**
     * How small the eye is, 0 (full size) to 1 (as small as it gets): it follows the shrinking evenly, each halving
     * counting the same, and eases in and out at the ends.
     *
     * @param scale the size of the eye, 1 for full size
     * @param moved whether the player has been moved into the small world, where they are full size among small blocks
     */
    public static float smallness(double scale, boolean moved) {
        if (moved) return 1;
        if (!(scale < 1)) return 0;
        double t = Math.min(1, Math.log(1 / Math.max(scale, 1.0E-9)) / Math.log(SMALLEST));
        return (float) (t * t * (3 - 2 * t));
    }

    /** The width of view of an eye that small, in degrees, for the game's own. It never narrows the view. */
    public static double fov(double fov, float smallness) {
        double wide = Math.max(fov, Math.min(fov * WIDER, WIDEST));
        return fov + (wide - fov) * Math.clamp(smallness, 0.0F, 1.0F);
    }

    /**
     * How far off the picture is still sharp.
     *
     * @param looked how far off the thing looked at is, in own blocks; not a number or less than nothing for nothing near
     */
    public static double sharpTo(double looked) {
        if (!(looked > 0)) return SHARP;
        return Math.max(SHARP, Math.min(looked, FOCUS_REACH) * PAST);
    }

    /** A block outline wins ties. */
    static boolean giantFirst(double block, double giant) {
        return giant > 0 && Double.isFinite(giant) && (!(block >= 0) || giant < block);
    }

    static double sharpTo(double block, double giant) {
        return giantFirst(block, giant) ? Math.max(SHARP, giant * PAST) : sharpTo(block);
    }

    /** How soft a thing this far off is drawn, 0 to 1, with the picture sharp out to {@code sharpTo}. The shader does the same sum. */
    public static double soft(double distance, double sharpTo) {
        double t = Math.clamp((distance - sharpTo) / (sharpTo * SOFTENS - sharpTo), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** One step of the eye's focus on its way to where it should be: quick, and never past it. */
    public static double refocus(double now, double wanted) {
        return now + (wanted - now) * 0.25;
    }
}
