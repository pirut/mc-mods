package io.github.pirut.clamorworks.core.plan;

import java.util.Arrays;
import java.util.function.IntUnaryOperator;

/**
 * A plan seen from above, turned the way it is to be pasted: for each column the state on top. Big machines are in a plan as one cell, and
 * reach out over its edge: so the picture may be wider than the plan.
 */
public final class TopView {
    /** Where the picture's corner lies, seen from the corner of the turned plan: 0 or less. */
    public final int x0, z0;
    public final int width, depth;
    /** By column, row by row from the north west: a state's place in the palette or -1, and its height over the plan's bottom. */
    private final int[] state, height;

    private TopView(int x0, int z0, int width, int depth) {
        this.x0 = x0;
        this.z0 = z0;
        this.width = width;
        this.depth = depth;
        state = new int[width * depth];
        height = new int[width * depth];
        Arrays.fill(state, -1);
        Arrays.fill(height, -1);
    }

    /**
     * @param radius by state: how many blocks it reaches to every side, 0 for most; -1 for one that can't be seen
     * @param tall   by state: how many blocks high it is
     */
    public static TopView of(PlanShape s, Turn turn, IntUnaryOperator radius, IntUnaryOperator tall) {
        int w = turn.width(s.sx, s.sz), d = turn.depth(s.sx, s.sz), x0 = 0, z0 = 0, x1 = w - 1, z1 = d - 1;
        for (int i = 0; i < s.size(); i++) {
            int r = radius.applyAsInt(s.state(i));
            if (r <= 0) continue;
            int x = turn.x(s.x(i), s.z(i), s.sx, s.sz), z = turn.z(s.x(i), s.z(i), s.sx, s.sz);
            x0 = Math.min(x0, x - r);
            z0 = Math.min(z0, z - r);
            x1 = Math.max(x1, x + r);
            z1 = Math.max(z1, z + r);
        }
        TopView v = new TopView(x0, z0, x1 - x0 + 1, z1 - z0 + 1);
        for (int i = 0; i < s.size(); i++) {
            int r = radius.applyAsInt(s.state(i));
            if (r < 0) continue;
            int x = turn.x(s.x(i), s.z(i), s.sx, s.sz) - x0, z = turn.z(s.x(i), s.z(i), s.sx, s.sz) - z0, y = s.y(i) + Math.max(1, tall.applyAsInt(s.state(i))) - 1;
            for (int b = z - r; b <= z + r; b++) {
                for (int a = x - r; a <= x + r; a++) {
                    int k = b * v.width + a;
                    if (v.height[k] >= y) continue;
                    v.height[k] = y;
                    v.state[k] = s.state(i);
                }
            }
        }
        return v;
    }

    /** -1 where there is nothing. */
    public int state(int x, int z) {
        return state[z * width + x];
    }

    public int height(int x, int z) {
        return height[z * width + x];
    }

    /** For the shade of a column: 1 if it stands higher than the one north of it, -1 if lower, else 0. */
    public int step(int x, int z) {
        if (z == 0 || state(x, z - 1) < 0) return 0;
        return Integer.compare(height(x, z), height(x, z - 1));
    }
}
