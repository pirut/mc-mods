package io.github.pirut.chunks3.zoom;

import java.util.function.IntFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Hides what a zoom patch could show through the ground (Paper's anti-xray, mode 1): a block whose six neighbours all
 * fully occlude it can never be seen, so before a tile leaves the server its id is replaced by a neutral one (stone, or
 * deepslate below Y 0). A block beside a slab, stair, plant, leaf, fence, torch, fluid or air keeps its own id. A
 * neighbour below the bottom or outside the lateral edges of the box served counts as solid, while above the top
 * counts as open sky (exposed). Every choice is made from the blocks as they were, so replacing
 * one never hides the next.
 */
public final class ZoomAntiXray {
    private ZoomAntiXray() {}

    /** A box of blocks, {@code width} by {@code height} by {@code depth}, read and written by place; null outside it. */
    public interface Box<T> {
        int width();
        int height();
        int depth();
        @Nullable T get(int x, int y, int z);
        void set(int x, int y, int z, T value);
    }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /**
     * Replaces every block of the box that all six neighbours occlude, and that {@code hidable} allows, with
     * {@code neutral} for its box Y; returns how many were replaced. Above the top of the box ({@code ny >= height})
     * counts as open sky (exposed), while the bottom and lateral edges count as occluding.
     */
    public static <T> int filter(Box<T> box, Predicate<T> occludes, Predicate<T> hidable, IntFunction<T> neutral) {
        int w = box.width(), h = box.height(), d = box.depth();
        boolean[] hidden = new boolean[w * h * d];
        int count = 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
            T state = box.get(x, y, z);
            if (state == null || !hidable.test(state) || state.equals(neutral.apply(y))) continue;
            boolean enclosed = true;
            for (int[] side : SIDES) {
                int nx = x + side[0], ny = y + side[1], nz = z + side[2];
                if (ny >= h) { enclosed = false; break; }
                if (nx < 0 || ny < 0 || nz < 0 || nx >= w || nz >= d) continue;
                T near = box.get(nx, ny, nz);
                if (near != null && !occludes.test(near)) { enclosed = false; break; }
            }
            if (enclosed) { hidden[(y * d + z) * w + x] = true; count++; }
        }
        if (count == 0) return 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
            if (hidden[(y * d + z) * w + x]) box.set(x, y, z, neutral.apply(y));
        }
        return count;
    }
}
