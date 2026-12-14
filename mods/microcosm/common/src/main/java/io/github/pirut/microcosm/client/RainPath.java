package io.github.pirut.microcosm.client;

import java.util.function.IntToDoubleFunction;

/** A vertical sweep in the small world's own blocks, including the several blocks crossed between frames. */
final class RainPath {
    private RainPath() {}

    static final double CLEAR = Double.NEGATIVE_INFINITY;

    /** The first surface reached, CLEAR for open air, NaN for a missing cube or a drop buried by a new roof. */
    static double first(double from, double to, IntToDoubleFunction surface) {
        for (int y = (int) Math.floor(from); y >= (int) Math.floor(to); y--) {
            double top = surface.applyAsDouble(y);
            if (Double.isNaN(top) || top > from) return Double.NaN;
            if (top >= to) return top;
        }
        return CLEAR;
    }

    /** A drop cannot pass through a roof on its way to the listener's head. */
    static boolean hits(double from, double to, double head, double surface) {
        return from >= head && to <= head && head > surface;
    }
}
