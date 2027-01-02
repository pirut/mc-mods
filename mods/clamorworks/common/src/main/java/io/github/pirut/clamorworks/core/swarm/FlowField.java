package io.github.pirut.clamorworks.core.swarm;

import java.util.Arrays;

/**
 * The way to the nearest of some targets, from everywhere in a square of land at once. Hundreds can follow it for the price of one.
 *
 * <p>A wave runs out from the targets and gives each cell its walking distance; the way to go is straight down that slope, at
 * any angle, not only along the grid. Steps up and long drops cost extra by the {@link Rules}. Walls that can be broken are just dear
 * ground, so the way leads through a wall only when walking round it is longer.
 *
 * <p>Work is sliced: call {@link #work} every tick with a number of cells. Until it is done, cells keep the way they had. After a block
 * change call {@link #changed}: only the cells whose way led through there are worked out again.
 *
 * <pre>
 * FlowField f = new FlowField(ground, 400, 1, Rules.WALKER);
 * f.center(x, z);                     // the middle of the square
 * f.target(x, z, 0);                  // one or more
 * every tick: f.work(4000);           // about half a millisecond
 * for each walker: if (f.way(x, z, out)) go along out[0], out[1]; else go straight for the target
 * </pre>
 *
 * Not thread-safe. No allocation after the constructor.
 */
public final class FlowField {
    /** Dearer ground than this counts as this much. */
    public static final float MAX_COST = 500;
    /** {@link #distance} where there is no way, or not yet. */
    public static final float FAR = Float.POSITIVE_INFINITY;

    /**
     * What steps cost a walker.
     *
     * @param stepUp blocks it climbs in stride
     * @param drop blocks it falls without minding
     * @param climb cost of each block above stepUp (it has to dig a stair); infinite = cannot
     * @param fall cost of each block below drop; infinite = cannot
     */
    public record Rules(int stepUp, int drop, float climb, float fall) {
        /** Steps up one block, drops four, digs its way up anything higher. */
        public static final Rules WALKER = new Rules(1, 4, 14, 2);
        /** For the big ones: two blocks up. */
        public static final Rules GIANT = new Rules(2, 8, 8, 1);
    }

    private static final int BUCKETS = 4096, MASK = BUCKETS - 1;
    private static final float PER_BUCKET = 2;
    /** Differences smaller than this are let be. That is what keeps a change from rippling through half the field. */
    private static final float SLACK = 0.02f;

    private final Ground ground;
    private final Rules rules;
    private final int cell, side;
    private int originX, originZ;

    // One entry a cell. cost: NaN = not read yet, infinite = never.
    // dist: as last told to the neighbours. due: what the neighbours now make of it. Where the two differ the cell is waiting.
    private final float[] dist, due, cost;
    /** The last distance that was known, to show while a new one is worked out. */
    private final float[] shown;
    private final int[] height;
    private final byte[] wayX, wayZ;
    private final boolean[] isTarget;

    // The waiting cells, by distance. Lists inside arrays: links are index + 1.
    private final int[] head = new int[BUCKETS], next, prev;
    private final long[] filled = new long[BUCKETS / 64];
    private final short[] bucket;
    private long cursor;
    private int waiting;

    private int[] targets = new int[8];
    private float[] biases = new float[8];
    private int targetCount;

    /**
     * @param size the side of the square in blocks, 400 for instance
     * @param cell blocks per cell: 1, or 2 for a quarter of the work (a cell is then as dear and as high as its worst column)
     */
    public FlowField(Ground ground, int size, int cell, Rules rules) {
        this.ground = ground;
        this.rules = rules;
        this.cell = Math.max(1, cell);
        this.side = Math.max(1, (size + this.cell - 1) / this.cell);
        int n = side * side;
        dist = new float[n];
        due = new float[n];
        shown = new float[n];
        cost = new float[n];
        height = new int[n];
        wayX = new byte[n];
        wayZ = new byte[n];
        isTarget = new boolean[n];
        next = new int[n];
        prev = new int[n];
        bucket = new short[n];
        center(0, 0);
    }

    /** Moves the square so that (x, z) is its middle and forgets everything, targets too. */
    public void center(int x, int z) {
        originX = x - side * cell / 2;
        originZ = z - side * cell / 2;
        targetCount = 0;
        Arrays.fill(cost, Float.NaN);
        Arrays.fill(wayX, (byte) 0);
        Arrays.fill(wayZ, (byte) 0);
        Arrays.fill(shown, FAR);
        restart();
    }

    /** Takes the targets away and starts over. Ways and distances stay readable as they were until new ones are known. */
    public void clearTargets() {
        targetCount = 0;
        restart();
    }

    /** Adds a target. With {@code bias} above 0 it seems that many blocks farther than it is, so others are liked better. False if it lies outside. */
    public boolean target(int x, int z, float bias) {
        int c = index(x, z);
        if (c < 0) return false;
        if (targetCount == targets.length) {
            targets = Arrays.copyOf(targets, targetCount * 2);
            biases = Arrays.copyOf(biases, targetCount * 2);
        }
        targets[targetCount] = c;
        biases[targetCount++] = Math.max(0, bias);
        isTarget[c] = true;
        update(c);
        return true;
    }

    /** Reads all the land again. */
    public void reread() {
        Arrays.fill(cost, Float.NaN);
        restart();
    }

    private void restart() {
        Arrays.fill(dist, FAR);
        Arrays.fill(due, FAR);
        Arrays.fill(isTarget, false);
        Arrays.fill(head, 0);
        Arrays.fill(filled, 0);
        Arrays.fill(bucket, (short) -1);
        waiting = 0;
        cursor = 0;
        for (int i = 0; i < targetCount; i++) {
            isTarget[targets[i]] = true;
            update(targets[i]);
        }
    }

    /** A block changed in this column, so its height or cost may have. Cheap; the work is done in {@link #work}. */
    public void changed(int x, int z) {
        int c = index(x, z);
        if (c < 0 || cost[c] != cost[c]) return;
        float was = cost[c];
        int h = height[c];
        read(c);
        if (was == cost[c] && h == height[c]) return;
        update(c);
        around(c, 0);
    }

    /** The same for all columns from (x0, z0) to (x1, z1), for instance a chunk that was loaded. */
    public void changed(int x0, int z0, int x1, int z1) {
        for (int z = Math.floorDiv(z0 - originZ, cell); z <= Math.floorDiv(z1 - originZ, cell); z++) {
            for (int x = Math.floorDiv(x0 - originX, cell); x <= Math.floorDiv(x1 - originX, cell); x++) {
                changed(originX + x * cell, originZ + z * cell);
            }
        }
    }

    /** Works on up to {@code cells} cells. True when everything is up to date. */
    public boolean work(int cells) {
        while (waiting > 0 && cells-- > 0) {
            int c = pop();
            float had = dist[c], now = due[c];
            if (now < had) {
                dist[c] = shown[c] = now;
                around(c, now);
            } else {
                // It got farther. Until it is known how far, nobody may count on it.
                dist[c] = FAR;
                update(c);
                around(c, had);
            }
        }
        return waiting == 0;
    }

    /** Lets the neighbours know that something changed. Those nearer than {@code than} cannot depend on it. */
    private void around(int c, float than) {
        int x = c % side, z = c / side;
        if (x > 0 && due[c - 1] > than) update(c - 1);
        if (x < side - 1 && due[c + 1] > than) update(c + 1);
        if (z > 0 && due[c - side] > than) update(c - side);
        if (z < side - 1 && due[c + side] > than) update(c + side);
    }

    /** True while there is work left. */
    public boolean busy() {
        return waiting > 0;
    }

    // ---- asking ----

    public boolean inside(double x, double z) {
        return index((int) Math.floor(x), (int) Math.floor(z)) >= 0;
    }

    /**
     * Walking distance to the nearest target, in blocks of open ground; {@link #FAR} if there is no way or it is not known yet. While the field
     * is being worked out again this is the old distance wherever the new one is not there yet.
     */
    public float distance(double x, double z) {
        int c = index((int) Math.floor(x), (int) Math.floor(z));
        return c < 0 ? FAR : dist[c] < FAR || waiting == 0 ? dist[c] : shown[c];
    }

    /** The cost of a column as last read, 1 and up; infinite if it cannot be crossed; 0 if it was not read yet or lies outside. */
    public float costAt(double x, double z) {
        int c = index((int) Math.floor(x), (int) Math.floor(z));
        return c < 0 || cost[c] != cost[c] ? 0 : cost[c];
    }

    /**
     * The way to go from a point, blended from the cells around it: out[0], out[1] are x and z of a unit vector. False, with out at 0, when
     * there is none: outside the square, on a target, or nothing known here.
     */
    public boolean way(double x, double z, float[] out) {
        out[0] = out[1] = 0;
        int own = index((int) Math.floor(x), (int) Math.floor(z));
        // No way at all, and that is final.
        if (own < 0 || dist[own] == FAR && waiting == 0) return false;
        double gx = (x - originX) / cell - 0.5, gz = (z - originZ) / cell - 0.5;
        int x0 = (int) Math.floor(gx), z0 = (int) Math.floor(gz);
        float fx = (float) (gx - x0), fz = (float) (gz - z0), sx = 0, sz = 0;
        float limit = 3 + 3 * cost[own];
        for (int k = 0; k < 4; k++) {
            int cx = x0 + (k & 1), cz = z0 + (k >> 1);
            if (cx < 0 || cz < 0 || cx >= side || cz >= side) continue;
            int c = cz * side + cx;
            // What lies behind a wall or up a cliff has its own idea of the way.
            if (c != own && (!(cost[c] <= limit) || Math.abs(height[c] - height[own]) > rules.stepUp)) continue;
            float w = ((k & 1) == 0 ? 1 - fx : fx) * (k < 2 ? 1 - fz : fz);
            sx += w * wayX[c];
            sz += w * wayZ[c];
        }
        float n = (float) Math.sqrt(sx * sx + sz * sz);
        if (n < 12) {
            // The cells around pull against each other, or know nothing.
            sx = wayX[own];
            sz = wayZ[own];
            n = (float) Math.sqrt(sx * sx + sz * sz);
            if (n < 1) return false;
        }
        out[0] = sx / n;
        out[1] = sz / n;
        return true;
    }

    // ---- inside ----

    private int index(int x, int z) {
        int cx = Math.floorDiv(x - originX, cell), cz = Math.floorDiv(z - originZ, cell);
        return cx < 0 || cz < 0 || cx >= side || cz >= side ? -1 : cz * side + cx;
    }

    private void read(int c) {
        int x = originX + c % side * cell, z = originZ + c / side * cell;
        float worst = 1;
        int h = Ground.NONE;
        for (int dz = 0; dz < cell; dz++) for (int dx = 0; dx < cell; dx++) {
            int y = ground.height(x + dx, z + dz);
            float k = y == Ground.NONE ? 0 : ground.cost(x + dx, z + dz);
            worst = k > 0 && k < FAR ? Math.max(worst, Math.min(k, MAX_COST)) : FAR;
            h = Math.max(h, y);
        }
        cost[c] = worst;
        height[c] = h;
    }

    /** Extra cost of stepping from cell a to cell b. */
    private float step(int a, int b) {
        int up = height[b] - height[a];
        if (up == 0) return 0;
        if (up > 0) return 0.5f * Math.min(up, rules.stepUp) + (up > rules.stepUp ? (up - rules.stepUp) * rules.climb : 0);
        return -up > rules.drop ? (-up - rules.drop) * rules.fall : 0;
    }

    /** Works out again what a cell's distance should be, and has it wait its turn if that is news. */
    private void update(int c) {
        float d = best(c), had = dist[c];
        due[c] = d;
        if (d == had || Math.abs(d - had) <= SLACK) {
            if (bucket[c] >= 0) unlink(c);
        } else {
            push(c, Math.min(d, had));
        }
    }

    /**
     * The distance that fits the neighbours, noting the way down too. With a way down both along x and along z the slope is taken to be a
     * plane, which is what makes ways run at any angle.
     */
    private float best(int c) {
        if (cost[c] != cost[c]) read(c);
        if (isTarget[c]) {
            // A target may be a machine: not to be crossed, but to be reached.
            if (height[c] == Ground.NONE) return FAR;
            float bias = FAR;
            for (int i = 0; i < targetCount; i++) if (targets[i] == c) bias = Math.min(bias, biases[i]);
            wayX[c] = wayZ[c] = 0;
            return bias;
        }
        float f = cost[c] * cell;
        if (f == FAR) return FAR;
        int x = c % side, z = c / side;
        float a = FAR, b = FAR;
        boolean west = true, north = true;
        if (x > 0 && dist[c - 1] < FAR) a = dist[c - 1] + step(c, c - 1);
        if (x < side - 1 && dist[c + 1] < FAR) {
            float e = dist[c + 1] + step(c, c + 1);
            if (e < a) {
                a = e;
                west = false;
            }
        }
        if (z > 0 && dist[c - side] < FAR) b = dist[c - side] + step(c, c - side);
        if (z < side - 1 && dist[c + side] < FAR) {
            float e = dist[c + side] + step(c, c + side);
            if (e < b) {
                b = e;
                north = false;
            }
        }
        if (a == FAR && b == FAR) return FAR;
        float d, dx = 0, dz = 0;
        if (a == FAR || a - b >= f) {
            d = b + f;
            dz = 1;
        } else if (b == FAR || b - a >= f) {
            d = a + f;
            dx = 1;
        } else {
            d = 0.5f * (a + b + (float) Math.sqrt(2 * f * f - (a - b) * (a - b)));
            // (d - a, d - b) has length f: see the line above.
            dx = (d - a) / f;
            dz = (d - b) / f;
        }
        wayX[c] = (byte) Math.round(west ? -127 * dx : 127 * dx);
        wayZ[c] = (byte) Math.round(north ? -127 * dz : 127 * dz);
        return d;
    }

    private void push(int c, float key) {
        long at = (long) (key * PER_BUCKET);
        int b = (int) at & MASK;
        if (bucket[c] >= 0 && bucket[c] != b) unlink(c);
        if (waiting == 0 || at < cursor) cursor = at;
        if (bucket[c] == b) return;
        bucket[c] = (short) b;
        next[c] = head[b];
        prev[c] = 0;
        if (head[b] != 0) prev[head[b] - 1] = c + 1;
        head[b] = c + 1;
        filled[b >> 6] |= 1L << b;
        waiting++;
    }

    private void unlink(int c) {
        int b = bucket[c];
        if (prev[c] != 0) next[prev[c] - 1] = next[c];
        else head[b] = next[c];
        if (next[c] != 0) prev[next[c] - 1] = prev[c];
        if (head[b] == 0) filled[b >> 6] &= ~(1L << b);
        bucket[c] = -1;
        waiting--;
    }

    /** The nearest waiting cell. (Cells more than 2048 blocks apart may come out of turn; they are then done twice, which is harmless.) */
    private int pop() {
        int b = (int) cursor & MASK, w = b >> 6;
        long bits = filled[w] & -1L << b;
        int words = 0;
        while (bits == 0) {
            w = w + 1 & filled.length - 1;
            bits = filled[w];
            words++;
        }
        int found = (w << 6) + Long.numberOfTrailingZeros(bits);
        cursor += words == 0 || found > b ? found - b : found - b + BUCKETS;
        int c = head[found] - 1;
        unlink(c);
        return c;
    }
}
