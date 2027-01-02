package io.github.pirut.clamorworks.core.plan;

/**
 * How a plan is turned when it is pasted: mirrored first (left and right swapped, along x) and then turned clockwise by some quarters,
 * as seen from above.
 */
public record Turn(int quarter, boolean mirror) {
    public static final Turn NONE = new Turn(0, false);

    public Turn {
        quarter = Math.floorMod(quarter, 4);
    }

    /** As one number 0..7, for messages. */
    public int code() {
        return quarter | (mirror ? 4 : 0);
    }

    public static Turn of(int code) {
        return new Turn(code & 3, (code & 4) != 0);
    }

    public Turn clockwise() {
        return new Turn(quarter + 1, mirror);
    }

    public Turn counterClockwise() {
        return new Turn(quarter + 3, mirror);
    }

    /** Mirrored once more, as it lies there now: along x (true) or along z. */
    public Turn flipped(boolean alongX) {
        // Flipping what has been turned is turning back what has been flipped
        return new Turn((alongX ? 4 : 6) - quarter, !mirror);
    }

    /** Width along x of a box that was {@code sx} by {@code sz}. */
    public int width(int sx, int sz) {
        return (quarter & 1) == 0 ? sx : sz;
    }

    public int depth(int sx, int sz) {
        return (quarter & 1) == 0 ? sz : sx;
    }

    /** Where a cell of a box ends up, counted from the corner of the turned box. */
    public int x(int x, int z, int sx, int sz) {
        if (mirror) x = sx - 1 - x;
        return switch (quarter) {
            case 0 -> x;
            case 1 -> sz - 1 - z;
            case 2 -> sx - 1 - x;
            default -> z;
        };
    }

    public int z(int x, int z, int sx, int sz) {
        if (mirror) x = sx - 1 - x;
        return switch (quarter) {
            case 0 -> z;
            case 1 -> x;
            case 2 -> sz - 1 - z;
            default -> sx - 1 - x;
        };
    }
}
