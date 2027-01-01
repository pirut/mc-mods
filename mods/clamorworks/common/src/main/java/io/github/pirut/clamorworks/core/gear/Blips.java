package io.github.pirut.clamorworks.core.gear;

import java.util.ArrayList;
import java.util.List;

/** Makes a few columns out of many dots: what the listening post tells. */
public final class Blips {
    /** A crowd: its middle, how many, and where it has moved since the last look (blocks per look). */
    public static final class Column {
        public double x, z, goX, goZ;
        public int size;
        /** Kept from look to look, so the same column is not told twice. */
        public int id;
        public int age;
    }

    private static final int CELL = 16;
    private int nextId = 1;
    private List<Column> last = List.of();

    public List<Column> last() {
        return last;
    }

    /** Sorts dots into columns: dots in touching squares of 16 blocks belong together. {@code xz}: x, z, x, z ... */
    public List<Column> look(double[] xz, int n) {
        java.util.Map<Long, Integer> cells = new java.util.HashMap<>();
        List<double[]> sums = new ArrayList<>();
        List<long[]> keys = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int cx = Math.floorDiv((int) Math.floor(xz[i * 2]), CELL), cz = Math.floorDiv((int) Math.floor(xz[i * 2 + 1]), CELL);
            long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
            Integer c = cells.get(key);
            if (c == null) {
                cells.put(key, c = sums.size());
                sums.add(new double[3]);
                keys.add(new long[]{cx, cz});
            }
            double[] s = sums.get(c);
            s[0] += xz[i * 2];
            s[1] += xz[i * 2 + 1];
            s[2]++;
        }
        boolean[] seen = new boolean[sums.size()];
        List<Column> out = new ArrayList<>();
        int[] queue = new int[sums.size()];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i]) continue;
            int head = 0, tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            double x = 0, z = 0, size = 0;
            while (head < tail) {
                int c = queue[head++];
                double[] s = sums.get(c);
                x += s[0];
                z += s[1];
                size += s[2];
                long[] k = keys.get(c);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    Integer o = cells.get(k[0] + dx << 32 | k[1] + dz & 0xFFFFFFFFL);
                    if (o == null || seen[o]) continue;
                    seen[o] = true;
                    queue[tail++] = o;
                }
            }
            Column col = new Column();
            col.x = x / size;
            col.z = z / size;
            col.size = (int) size;
            out.add(col);
        }
        out.sort((a, b) -> b.size - a.size);
        follow(out);
        last = out;
        return out;
    }

    /** Finds each column among those of the last look. */
    private void follow(List<Column> now) {
        List<Column> old = new ArrayList<>(last);
        for (Column c : now) {
            Column best = null;
            double bestD = 40 * 40;
            for (Column o : old) {
                double dx = c.x - o.x, dz = c.z - o.z, d = dx * dx + dz * dz;
                if (d >= bestD) continue;
                bestD = d;
                best = o;
            }
            if (best == null) {
                c.id = nextId++;
                continue;
            }
            old.remove(best);
            c.id = best.id;
            c.age = best.age + 1;
            c.goX = best.goX * 0.5 + (c.x - best.x) * 0.5;
            c.goZ = best.goZ * 0.5 + (c.z - best.z) * 0.5;
        }
    }
}
