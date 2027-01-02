package io.github.pirut.clamorworks.core.choir;

/**
 * The order of work at the hall of a Mother Seam: first all of the land it would take is looked at, then it is dug. Nothing is touched before the whole of
 * it is known to be nobody's. While somebody is about nothing goes on at all, and since they may have built something in that time, it is looked at
 * from the start again afterwards. Plain sums: what a block says about who was there is for the caller.
 */
public final class Dig {
    public enum Now {
        /** Look at the next {@link #columns}; dig them; the hall is there, put in what stands in it. */
        LOOK, DIG, FURNISH,
        /** Somebody is about: leave everything as it is. */
        WAIT,
        /** Somebody lives here, or stays: the seam has to grow in another place. */
        LEAVE
    }

    /** What a block says: the land's own; something that people build with, and that may be left of older things; something only people put down. */
    public enum Sign { LAND, BUILT, HOME }

    /** Columns of the square a hall lies in, numbered row by row. */
    public static final int SIDE = Seams.REACH * 2 + 1, ALL = SIDE * SIDE;
    /** Columns in one tick. */
    public static final int LOOKS = 900, DIGS = 300;
    /** Blocks from the middle, flat: nobody may be nearer when it begins, and nobody nearer than the second as long as it goes on. Nothing of a hall is as far out as that. */
    public static final double BEGINS = 120, GOES_ON = Seams.REACH + 12;
    /**
     * Blocks from the middle from where the land of a hall is made ready for somebody who comes, and for somebody who knows where it lies and goes straight
     * there: it has to be done before they are as near as {@link #BEGINS}.
     */
    public static final double COMES = 330, COMES_KNOWN = 500;
    /** Ticks somebody may be about before it is taken for their home. */
    public static final int PATIENCE = 6000;
    /** Built blocks in the way of a hall that make a home. */
    public static final int ENOUGH = 8;
    /** So many blocks round the hall and under it are looked at as well. */
    public static final int ROUND = 3;

    private boolean looked;
    private int column, built, waited;

    /** What to do in this tick. {@code nearest}: blocks, flat, from the middle to whoever is nearest. */
    public Now now(double nearest) {
        if (built >= ENOUGH) return Now.LEAVE;
        if (nearest < (looked ? GOES_ON : BEGINS)) {
            looked = false;
            column = built = 0;
            return ++waited > PATIENCE ? Now.LEAVE : Now.WAIT;
        }
        if (!looked && column >= ALL) {
            looked = true;
            column = 0;
        }
        return !looked ? Now.LOOK : column < ALL ? Now.DIG : Now.FURNISH;
    }

    /** How many columns a tick of {@link Now#LOOK} or {@link Now#DIG} takes at most. */
    public int columns() {
        return Math.min(looked ? DIGS : LOOKS, ALL - column);
    }

    /** The column that is next, from the middle: x and z. */
    public int x() {
        return column % SIDE - Seams.REACH;
    }

    public int z() {
        return column / SIDE - Seams.REACH;
    }

    /** That one is done. */
    public void done() {
        column++;
    }

    /** Whether not one column has been looked at since it began, or began again. */
    public boolean first() {
        return !looked && column == 0;
    }

    public void sees(Sign s) {
        built += s == Sign.HOME ? ENOUGH : s == Sign.BUILT ? 1 : 0;
    }

    public boolean home() {
        return built >= ENOUGH;
    }
}
