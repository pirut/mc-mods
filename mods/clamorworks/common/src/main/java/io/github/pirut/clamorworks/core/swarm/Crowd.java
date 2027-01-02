package io.github.pirut.clamorworks.core.swarm;

import java.util.Arrays;

/**
 * Keeps hundreds of bodies from standing in each other, in place of entity pushing. Each tick: {@link #clear}, {@link #add} everyone,
 * {@link #solve}, then move each by its push. Heavy ones shove light ones aside. No allocation once it has grown to size.
 */
public final class Crowd {
    /** Blocks per grid cell. */
    private static final float CELL = 2;
    /** Pairs looked at for one body; in a worse crush than this the rest waits for the next tick. */
    private static final int MOST = 40;
    /** Bodies whose feet are farther apart than this do not touch. */
    private static final float STOREY = 2.5f;

    private int size;
    private float[] x, y, z, r, mass, pushX, pushZ, crush;
    private double originX, originZ;
    private int[] cellX, cellZ, slot, order, start;
    /** How much of an overlap is undone in one tick. */
    private float firmness = 0.5f;

    public Crowd(int capacity) {
        allocate(Math.max(16, capacity));
    }

    private void allocate(int n) {
        x = x == null ? new float[n] : Arrays.copyOf(x, n);
        y = y == null ? new float[n] : Arrays.copyOf(y, n);
        z = z == null ? new float[n] : Arrays.copyOf(z, n);
        r = r == null ? new float[n] : Arrays.copyOf(r, n);
        mass = mass == null ? new float[n] : Arrays.copyOf(mass, n);
        pushX = new float[n];
        pushZ = new float[n];
        crush = new float[n];
        cellX = new int[n];
        cellZ = new int[n];
        slot = new int[n];
        order = new int[n];
        int t = 64;
        while (t < n * 2) t *= 2;
        start = new int[t + 1];
    }

    /** 0..1: how much of an overlap goes away in one tick. 0.5 to begin with; more is stiffer and jitters sooner. */
    public void firmness(float f) {
        firmness = Math.max(0, Math.min(1, f));
    }

    public void clear() {
        size = 0;
    }

    public int size() {
        return size;
    }

    /** Adds a body and returns its number: 0 for the first after {@link #clear}, then 1, ... Mass decides who gives way; 0 or less never moves (a player, a machine). */
    public int add(double px, double py, double pz, float radius, float weight) {
        if (size == x.length) allocate(size * 2);
        if (size == 0) {
            // Measured from the first one, so that floats are exact enough anywhere in the world.
            originX = Math.floor(px);
            originZ = Math.floor(pz);
        }
        x[size] = (float) (px - originX);
        y[size] = (float) py;
        z[size] = (float) (pz - originZ);
        r[size] = Math.max(0.01f, radius);
        mass[size] = Math.max(0, weight);
        return size++;
    }

    /** All of it in one call, for bodies kept in arrays: the first {@code n} of each, all on one level, heavier the wider they are. */
    public void solve(double[] xs, double[] zs, float[] radius, int n) {
        clear();
        for (int i = 0; i < n; i++) add(xs[i], 0, zs[i], radius[i], radius[i] * radius[i]);
        solve();
    }

    /** Works out the pushes. */
    public void solve() {
        int n = size, mask = start.length - 2;
        int[] start = this.start;
        Arrays.fill(start, 0);
        for (int i = 0; i < n; i++) {
            pushX[i] = pushZ[i] = crush[i] = 0;
            cellX[i] = floor(x[i] / CELL);
            cellZ[i] = floor(z[i] / CELL);
            slot[i] = hash(cellX[i], cellZ[i]) & mask;
            start[slot[i] + 1]++;
        }
        for (int i = 0; i <= mask; i++) start[i + 1] += start[i];
        // Filled from the back of each slot, so start[] ends up pointing at the front again.
        for (int i = n - 1; i >= 0; i--) order[--start[slot[i] + 1]] = i;
        // start[s + 1] is now where slot s begins; where it ends is where slot s + 1 begins, or n.
        for (int i = 0; i < n; i++) pairs(i, n, mask);
        for (int i = 0; i < n; i++) {
            float most = 0.5f * r[i] + 0.15f, p = (float) Math.sqrt(pushX[i] * pushX[i] + pushZ[i] * pushZ[i]);
            if (p > most) {
                pushX[i] *= most / p;
                pushZ[i] *= most / p;
            }
        }
    }

    /** Body i against all that are no larger: those are within twice its own radius, so small ones search little. */
    private void pairs(int i, int n, int mask) {
        float xi = x[i], zi = z[i], ri = r[i], reach = 2 * ri;
        int x0 = floor((xi - reach) / CELL), x1 = floor((xi + reach) / CELL), z0 = floor((zi - reach) / CELL), z1 = floor((zi + reach) / CELL);
        int left = MOST;
        for (int cz = z0; cz <= z1; cz++) for (int cx = x0; cx <= x1; cx++) {
            int s = hash(cx, cz) & mask, end = s == mask ? n : start[s + 2];
            for (int k = start[s + 1]; k < end; k++) {
                int j = order[k];
                float rj = r[j];
                if (rj > ri || rj == ri && j <= i || cellX[j] != cx || cellZ[j] != cz) continue;
                float dx = x[j] - xi, dz = z[j] - zi, sum = ri + rj, d2 = dx * dx + dz * dz;
                if (d2 >= sum * sum || Math.abs(y[j] - y[i]) > STOREY) continue;
                float mi = mass[i], mj = mass[j];
                if (mi == 0 && mj == 0) continue;
                // Each takes the other's part of the way; one that never moves leaves it all to the other.
                float mine = mi == 0 ? 0 : mj == 0 ? 1 : mj / (mi + mj);
                float d = (float) Math.sqrt(d2);
                if (d < 1e-3f) {
                    // In the very same place: any direction will do, as long as it differs from pair to pair.
                    double a = (i * 0.754877 + j * 0.569840) * 2 * Math.PI;
                    dx = (float) Math.cos(a);
                    dz = (float) Math.sin(a);
                    d = 1;
                }
                float deep = d2 < 1e-6f ? sum : sum - d, by = deep * firmness / d;
                pushX[i] -= dx * by * mine;
                pushZ[i] -= dz * by * mine;
                pushX[j] += dx * by * (1 - mine);
                pushZ[j] += dz * by * (1 - mine);
                crush[i] += deep / ri;
                crush[j] += deep / rj;
                if (--left == 0) return;
            }
        }
    }

    /** How far body i should be moved this tick. */
    public float pushX(int i) {
        return pushX[i];
    }

    public float pushZ(int i) {
        return pushZ[i];
    }

    /** How hard it is squeezed: 0 is free, 1 is about one neighbour standing right in it. Those at the back of a jam can slow down by it. */
    public float crush(int i) {
        return crush[i];
    }

    /** The bodies that touch a circle, as of the last {@link #solve}. Fills {@code out} and returns how many; stops when it is full. */
    public int near(double px, double pz, double radius, int[] out) {
        return near(px, pz, radius, out, out.length);
    }

    /** The same, and never more than {@code most}, however long {@code out} is. */
    public int near(double px, double pz, double radius, int[] out, int most) {
        most = Math.min(most, out.length);
        if (size == 0 || most <= 0) return 0;
        float cx = (float) (px - originX), cz = (float) (pz - originZ), rad = (float) radius;
        int found = 0, mask = start.length - 2;
        float big = 0;
        for (int i = 0; i < size; i++) big = Math.max(big, r[i]);
        float reach = rad + big;
        int x0 = floor((cx - reach) / CELL), x1 = floor((cx + reach) / CELL), z0 = floor((cz - reach) / CELL), z1 = floor((cz + reach) / CELL);
        boolean all = (long) (x1 - x0 + 1) * (z1 - z0 + 1) > size;
        if (all) {
            for (int i = 0; i < size && found < most; i++) if (touches(i, cx, cz, rad)) out[found++] = i;
            return found;
        }
        for (int gz = z0; gz <= z1; gz++) for (int gx = x0; gx <= x1; gx++) {
            int s = hash(gx, gz) & mask, end = s == mask ? size : start[s + 2];
            for (int k = start[s + 1]; k < end; k++) {
                int j = order[k];
                if (cellX[j] != gx || cellZ[j] != gz || !touches(j, cx, cz, rad)) continue;
                if (found == most) return found;
                out[found++] = j;
            }
        }
        return found;
    }

    private boolean touches(int i, float cx, float cz, float rad) {
        float dx = x[i] - cx, dz = z[i] - cz, sum = rad + r[i];
        return dx * dx + dz * dz < sum * sum;
    }

    private static int floor(float v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static int hash(int a, int b) {
        int h = a * 0x9E3779B1 ^ b * 0x85EBCA6B;
        return h ^ h >>> 15;
    }
}
