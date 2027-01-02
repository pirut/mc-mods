package io.github.pirut.clamorworks.core.works;

import java.util.Arrays;

/**
 * Finds the x with the least cost·x of all that satisfy A·x ≥ b and x ≥ 0: how often everything has to run so that there is enough of everything.
 * Small and dense, which is all a works needs (some dozens of things, some dozens of ways to make them).
 */
final class Simplex {
    private static final double EPS = 1e-9;
    private static final int MOST = 20_000;

    private final int m, n;
    /** m rows over n columns and m slacks, and the right-hand side last. */
    private final double[][] t;
    private final int[] basis;
    private final double[] scale;

    /** What x is, and what a little more of each row's thing would cost. */
    record Answer(double[] x, double[] price) {}

    private Simplex(double[][] a, double[] b) {
        m = a.length;
        n = m == 0 ? 0 : a[0].length;
        t = new double[m][n + m + 1];
        basis = new int[m];
        scale = new double[m];
        for (int i = 0; i < m; i++) {
            double big = 0;
            for (double v : a[i]) big = Math.max(big, Math.abs(v));
            scale[i] = big == 0 ? 1 : 1 / big;
            for (int j = 0; j < n; j++) t[i][j] = -a[i][j] * scale[i];
            t[i][n + i] = 1;
            t[i][n + m] = -b[i] * scale[i];
            basis[i] = n + i;
        }
    }

    /**
     * @param cost of each column; none below zero
     * @param waste what it costs to have one too many of a row's thing, or null if that is free
     * @return null if nothing will do
     */
    static Answer solve(double[][] a, double[] b, double[] cost, double[] waste) {
        Simplex s = new Simplex(a, b);
        double[] r = s.reduced(cost, null);
        if (!s.dual(r)) return null;
        if (waste != null) s.primal(s.reduced(cost, waste));
        double[] x = new double[s.n], price = new double[s.m];
        for (int i = 0; i < s.m; i++) if (s.basis[i] < s.n) x[s.basis[i]] = Math.max(0, s.t[i][s.n + s.m]);
        double[] end = s.reduced(cost, null);
        for (int i = 0; i < s.m; i++) price[i] = Math.max(0, end[s.n + i] * s.scale[i]);
        return new Answer(x, price);
    }

    /** What each column would add to the cost, as things stand. */
    private double[] reduced(double[] cost, double[] waste) {
        double[] c = new double[n + m + 1];
        System.arraycopy(cost, 0, c, 0, n);
        if (waste != null) for (int i = 0; i < m; i++) c[n + i] = waste[i] / scale[i];
        double[] r = c.clone();
        for (int i = 0; i < m; i++) {
            double k = c[basis[i]];
            if (k != 0) for (int j = 0; j < r.length; j++) r[j] -= k * t[i][j];
        }
        return r;
    }

    /** From too little of everything to just enough. */
    private boolean dual(double[] r) {
        for (int step = 0; step < MOST; step++) {
            int row = -1;
            double worst = -EPS;
            for (int i = 0; i < m; i++) {
                double v = t[i][n + m];
                // After a while the first will do, so it can't go round in circles
                if (v < worst && (step < MOST / 2 || row < 0)) {
                    worst = v;
                    row = i;
                }
            }
            if (row < 0) return true;
            int col = -1;
            double best = Double.MAX_VALUE;
            for (int j = 0; j < n + m; j++) {
                double v = t[row][j];
                if (v >= -EPS) continue;
                double ratio = Math.max(0, r[j]) / -v;
                if (ratio < best - 1e-12) {
                    best = ratio;
                    col = j;
                }
            }
            if (col < 0) return false;
            pivot(row, col, r);
        }
        return false;
    }

    /** From enough to enough at less cost. */
    private void primal(double[] r) {
        for (int step = 0; step < MOST; step++) {
            int col = -1;
            double most = -1e-7;
            for (int j = 0; j < n + m; j++) {
                if (r[j] < most && (step < MOST / 2 || col < 0)) {
                    most = r[j];
                    col = j;
                }
            }
            if (col < 0) return;
            int row = -1;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < m; i++) {
                if (t[i][col] <= EPS) continue;
                double ratio = t[i][n + m] / t[i][col];
                if (ratio < best - 1e-12 || ratio < best + 1e-12 && row >= 0 && basis[i] < basis[row]) {
                    best = Math.min(best, ratio);
                    row = i;
                }
            }
            if (row < 0) return;
            pivot(row, col, r);
        }
    }

    private void pivot(int row, int col, double[] r) {
        double[] p = t[row];
        double k = p[col];
        for (int j = 0; j < p.length; j++) p[j] /= k;
        p[col] = 1;
        for (int i = 0; i < m; i++) if (i != row) take(t[i], p, col);
        take(r, p, col);
        basis[row] = col;
    }

    private static void take(double[] from, double[] p, int col) {
        double k = from[col];
        if (k == 0) return;
        for (int j = 0; j < from.length; j++) from[j] -= k * p[j];
        from[col] = 0;
    }

    @Override
    public String toString() {
        return Arrays.deepToString(t);
    }
}
