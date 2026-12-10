package io.github.pirut.microcosm;

/**
 * What the game throws up round a small thing is as small as it is. The game makes its splashes, bubbles, crumbs and
 * puffs at the size they are for a full-size player, set out round them in full-size blocks: round a player 1/128 of
 * that size each one is a slab many of their blocks wide, a block or more from where it belongs. While a small thing's
 * own tick runs on the client, what it throws up is made at its size: as far from it in its own lengths as the game
 * put it from a full-size one, as big beside it, and moving as fast for its size.
 *
 * <p>Only the client's own thread sets and reads this.
 */
public final class SmallParticles {
    private SmallParticles() {}

    /** The size of what is made now: one when nothing small is making anything. */
    public static float size = 1.0F;
    /** The box of the thing that makes them: how far from it something is made is made small, not where in it. */
    public static double x0, y0, z0, x1, y1, z1;

    /** From here on what is made is of this size, set out round this box. */
    public static void round(float small, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        size = small;
        x0 = minX;
        y0 = minY;
        z0 = minZ;
        x1 = maxX;
        y1 = maxY;
        z1 = maxZ;
    }

    /** From here on what is made is of this size, set out round this spot. */
    public static void round(float small, double x, double y, double z) { round(small, x, y, z, x, y, z); }

    public static void done() { size = 1.0F; }

    /** Where something asked for at a place is made: as far from the box as asked, in the small thing's own lengths. */
    public static double place(double at, double low, double high) {
        double near = Math.max(low, Math.min(high, at));
        return near + (at - near) * size;
    }
}
