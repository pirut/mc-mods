package io.github.pirut.clamorworks.core.gear;

/** Finds what something big would stand on in one column of blocks, seen from where it is: a roof over its head is no floor. */
public final class Floor {
    public interface Column {
        /** How high something fills the block at height {@code y}, in blocks; below 0 if nothing does. */
        double top(int y);
    }

    /** How far up it looks for a way over something, and how far down for a floor. */
    public static final int CLIMBS = 48, DROPS = 40;

    /**
     * Where there is room for something {@code tall} blocks high at height {@code from}, the first thing below. Where there isn't, because that is
     * inside a hill, a house or a tree, the top of whatever is in the way that has room above it. NaN if there is neither: a wall without an end, a
     * ceiling, or a deep hole.
     */
    public static double find(Column c, double from, int tall) {
        int y = (int) Math.floor(from), hit = -1;
        for (int i = 0; i < tall; i++) if (c.top(y + i) >= 0) hit = i;
        if (hit < 0) {
            for (int i = 1; i <= DROPS; i++) {
                double top = c.top(y - i);
                if (top >= 0) return y - i + top;
            }
            return Double.NaN;
        }
        int room = 0, base = y + hit;
        for (int i = 1; i <= CLIMBS; i++) {
            if (c.top(y + hit + i) >= 0) {
                room = 0;
                base = y + hit + i;
            } else if (++room >= tall) {
                return base + c.top(base);
            }
        }
        return Double.NaN;
    }

    private Floor() {}
}
