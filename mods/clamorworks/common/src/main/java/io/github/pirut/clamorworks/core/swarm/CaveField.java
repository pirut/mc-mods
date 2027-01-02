package io.github.pirut.clamorworks.core.swarm;

import java.util.Arrays;

/**
 * What {@link FlowField} is for open land, for caves: the way to the nearest of some targets from everywhere in a square, where one column may have
 * several floors. Each floor with room for two blocks over it is a place of its own. From the targets a wave runs out over them: steps of one
 * block up, drops of any depth (rock doesn't mind a fall), up cliffs hand over hand, round lava if that isn't too far about. Where there is no way
 * from one side it looks for the shortest hole that could be dug: level, or as a stair up or down.
 *
 * <p>Work is sliced: call {@link #work} every tick. After a change the land is read anew from the start, and until that is done the old answers
 * stand. In caves that is cheaper than it sounds: only what can be reached is ever read.
 *
 * <p>Not thread-safe. No allocation after the constructor.
 */
public final class CaveField {
    /** The answers of {@link #way}: none known; walk; dig on level ground, a stair up, a stair down; climb the rock ahead. */
    public static final int LOST = -1, WALK = 0, LEVEL = 1, UP = 2, DOWN = 3, CLIMB = 4;
    public static final float FAR = FlowField.FAR;
    /** Blocks per cell. */
    private static final int CELL = 2;
    /** How far above and below its middle a field looks, in blocks. */
    private static final int TALL = 88;
    /** Wading through lava or water costs so much more than walking. */
    private static final float WADE = 3, CLIMBING = 2, HOLD = 5;
    /** The longest hole it has them dig, in cells, and the dearest. */
    private static final int THROUGH = 7;
    private static final float DEAREST = 420;
    private static final int[] DX = {1, 0, -1, 0}, DZ = {0, 1, 0, -1};

    private final Cave cave;
    private final int side, most;
    private int originX, originZ, low, high;
    private Net shown, made;
    /** The land has changed since {@link #made} was begun. */
    private boolean stale, building;

    private int[] targets = new int[32];
    private float[] biases = new float[8];
    private int targetCount;

    /** All floors of the square with what is known of the way from them. */
    private static final class Net {
        /** For each cell its first floor, as index + 1; 0: none; -1: not read yet. */
        final int[] first;
        final int[] cell, next;
        /** goal: the height of the floor that comes next. */
        final short[] stand, roof, goal;
        final float[] dist;
        final byte[] wayX, wayZ, lead;
        /** hollow: no floor but a part of a hole that is yet to be dug. */
        final boolean[] wet, done, hollow;
        /** Reached through a hole that has to be dug: from which floor, which way it was looked, how many cells. */
        final int[] from;
        final byte[] dir, length, slope, axis;
        int size;
        // The floors that wait, nearest first. A floor that got nearer waits twice; the second time it is done already
        int[] heap;
        float[] key;
        int waiting;

        Net(int cells, int most) {
            first = new int[cells];
            cell = new int[most];
            next = new int[most];
            stand = new short[most];
            roof = new short[most];
            goal = new short[most];
            dist = new float[most];
            wayX = new byte[most];
            wayZ = new byte[most];
            lead = new byte[most];
            wet = new boolean[most];
            done = new boolean[most];
            hollow = new boolean[most];
            from = new int[most];
            dir = new byte[most];
            length = new byte[most];
            slope = new byte[most];
            axis = new byte[most];
            heap = new int[4096];
            key = new float[4096];
            clear();
        }

        void clear() {
            Arrays.fill(first, -1);
            size = waiting = 0;
        }

        int add(int c, int stand, int roof, boolean wet) {
            if (size == cell.length) return -1;
            int n = size++;
            cell[n] = c;
            this.stand[n] = (short) stand;
            this.roof[n] = (short) roof;
            this.wet[n] = wet;
            dist[n] = FAR;
            wayX[n] = wayZ[n] = lead[n] = 0;
            done[n] = hollow[n] = false;
            from[n] = -1;
            next[n] = Math.max(0, first[c]);
            first[c] = n + 1;
            return n;
        }

        void push(int n, float d) {
            if (waiting == heap.length) {
                heap = Arrays.copyOf(heap, waiting * 2);
                key = Arrays.copyOf(key, waiting * 2);
            }
            int i = waiting++;
            while (i > 0) {
                int up = i - 1 >> 1;
                if (key[up] <= d) break;
                heap[i] = heap[up];
                key[i] = key[up];
                i = up;
            }
            heap[i] = n;
            key[i] = d;
        }

        int pop() {
            int out = heap[0], n = heap[--waiting];
            float d = key[waiting];
            int i = 0;
            while (true) {
                int k = i * 2 + 1;
                if (k >= waiting) break;
                if (k + 1 < waiting && key[k + 1] < key[k]) k++;
                if (key[k] >= d) break;
                heap[i] = heap[k];
                key[i] = key[k];
                i = k;
            }
            heap[i] = n;
            key[i] = d;
            return out;
        }
    }

    /**
     * @param size the side of the square in blocks
     * @param most floors it can hold; what lies beyond is not found. Three for each four blocks of the square are plenty
     */
    public CaveField(Cave cave, int size, int most) {
        this.cave = cave;
        this.side = Math.max(1, (size + CELL - 1) / CELL);
        this.most = most;
        shown = new Net(side * side, most);
        made = new Net(side * side, most);
    }

    /** Moves the square so that (x, y, z) is its middle and forgets everything, targets too. */
    public void center(int x, int y, int z) {
        originX = x - side;
        originZ = z - side;
        low = Math.max(cave.lowest(), y - TALL);
        high = Math.min(cave.highest() + 3, y + TALL);
        targetCount = 0;
        shown.clear();
        made.clear();
        building = false;
        stale = true;
    }

    public void clearTargets() {
        targetCount = 0;
        stale = true;
    }

    /** Adds a target; with {@code bias} above 0 it seems that many blocks farther than it is. False if it lies outside. */
    public boolean target(int x, int y, int z, float bias) {
        if (index(x, z) < 0 || y < low || y >= high) return false;
        if (targetCount == biases.length) {
            biases = Arrays.copyOf(biases, targetCount * 2);
            targets = Arrays.copyOf(targets, targetCount * 8);
        }
        targets[targetCount * 4] = x;
        targets[targetCount * 4 + 1] = y;
        targets[targetCount * 4 + 2] = z;
        biases[targetCount++] = Math.max(0, bias);
        stale = true;
        return true;
    }

    /** The land is no longer what it was: it is read again, as soon as the last reading is done. */
    public void reread() {
        stale = true;
    }

    /** True while there is something to do. */
    public boolean busy() {
        return stale || building;
    }

    /** Works on up to so many floors. True when everything is up to date. */
    public boolean work(int floors) {
        if (!building) {
            if (!stale) return true;
            begin();
        }
        Net n = made;
        while (n.waiting > 0 && floors > 0) {
            int u = n.pop();
            if (n.done[u]) continue;
            n.done[u] = true;
            floors--;
            if (n.lead[u] == LEVEL || n.lead[u] == UP || n.lead[u] == DOWN) hole(u);
            spread(u);
        }
        if (n.waiting > 0) return false;
        building = false;
        made = shown;
        shown = n;
        return !stale;
    }

    private void begin() {
        stale = false;
        building = true;
        Net n = made;
        n.clear();
        for (int i = 0; i < targetCount; i++) {
            int x = targets[i * 4], y = targets[i * 4 + 1], z = targets[i * 4 + 2], c = index(x, z);
            read(c);
            // The thing itself, whatever it is in, and the floor under it, from which it may be out of reach all the same
            int under = -1;
            for (int k = n.first[c]; k > 0; k = n.next[k - 1]) {
                int f = k - 1;
                if (n.stand[f] <= y + 1 && (under < 0 || n.stand[f] > n.stand[under])) under = f;
            }
            if (under >= 0) start(under, biases[i] + Math.abs(y - n.stand[under]) * 0.5f);
            if (under < 0 || n.stand[under] < y) start(n.add(c, y, y + 2, false), biases[i]);
        }
    }

    private void start(int f, float d) {
        if (f < 0 || made.dist[f] <= d) return;
        made.dist[f] = d;
        made.push(f, d);
    }

    // ---- asking ----

    /**
     * The way to go for somebody whose feet are at a place: out[0], out[1] are x and z of a unit vector, and the answer says how. {@link #LOST}, with
     * out at 0: nothing is known here, or it is there. With {@link #CLIMB}, out[2] is the height of the edge to climb to, and out[3], out[4] are the x
     * and z where there is room to go straight up; from up there it goes on along out[0], out[1].
     */
    public int way(double x, double y, double z, float[] out) {
        out[0] = out[1] = 0;
        Net n = net();
        int own = find(n, x, y, z);
        if (own < 0) return LOST;
        float sx = n.wayX[own], sz = n.wayZ[own];
        int lead = n.lead[own];
        // A cell goes by one of its columns. Who stands too low in another one to go on from there goes to that one first
        if (!n.hollow[own] && (y < n.stand[own] - 0.6 && lead != CLIMB && lead != DOWN && (lead != WALK || n.goal[own] > y + 1.05) || n.cell[own] != index((int) Math.floor(x), (int) Math.floor(z)))) {
            double dx = originX + n.cell[own] % side * CELL + 0.5 - x, dz = originZ + n.cell[own] / side * CELL + 0.5 - z, d = Math.sqrt(dx * dx + dz * dz);
            if (d > 0.45) {
                out[0] = (float) (dx / d);
                out[1] = (float) (dz / d);
                return WALK;
            }
        }
        if (lead == WALK) {
            double gx = (x - originX) / CELL - 0.5, gz = (z - originZ) / CELL - 0.5;
            int x0 = (int) Math.floor(gx), z0 = (int) Math.floor(gz);
            float fx = (float) (gx - x0), fz = (float) (gz - z0), bx = 0, bz = 0;
            for (int k = 0; k < 4; k++) {
                int cx = x0 + (k & 1), cz = z0 + (k >> 1);
                if (cx < 0 || cz < 0 || cx >= side || cz >= side) continue;
                float w = ((k & 1) == 0 ? 1 - fx : fx) * (k < 2 ? 1 - fz : fz);
                for (int f = n.first[cz * side + cx]; f > 0; f = n.next[f - 1]) {
                    int c = f - 1;
                    if (!n.done[c] || n.lead[c] != WALK || Math.abs(n.stand[c] - n.stand[own]) > 1) continue;
                    bx += w * n.wayX[c];
                    bz += w * n.wayZ[c];
                    break;
                }
            }
            if (bx * bx + bz * bz > 400) {
                sx = bx;
                sz = bz;
            }
        }
        float d = (float) Math.sqrt(sx * sx + sz * sz);
        if (d < 1) return LOST;
        out[0] = sx / d;
        out[1] = sz / d;
        if (lead == CLIMB) {
            out[2] = n.from[own];
            out[3] = originX + n.cell[own] % side * CELL + 0.5f;
            out[4] = originZ + n.cell[own] / side * CELL + 0.5f;
        }
        return lead;
    }

    /**
     * For one that is stuck on a {@link #WALK}: the same way, but block by block along the columns that were looked at, where there is room for
     * sure. False if it isn't on a floor to walk on.
     */
    public boolean careful(double x, double y, double z, float[] out) {
        Net n = net();
        int own = find(n, x, y, z);
        if (own < 0 || n.hollow[own] || n.lead[own] != WALK || n.wayX[own] == 0 && n.wayZ[own] == 0) return false;
        double dx = originX + n.cell[own] % side * CELL + 0.5 - x, dz = originZ + n.cell[own] / side * CELL + 0.5 - z;
        int d = n.axis[own];
        // Onto the line first, then along it
        double off = DX[d] == 0 ? dx : dz;
        if (Math.abs(off) > 0.12 || y < n.stand[own] - 0.6) {
            double along = Math.hypot(dx, dz);
            if (y < n.stand[own] - 0.6 && along > 0.1) {
                out[0] = (float) (dx / along);
                out[1] = (float) (dz / along);
                return true;
            }
            out[0] = DX[d] == 0 ? (float) Math.signum(off) : 0;
            out[1] = DX[d] == 0 ? 0 : (float) Math.signum(off);
            return true;
        }
        out[0] = DX[d];
        out[1] = DZ[d];
        return true;
    }

    /** Walking distance to the nearest target from where somebody's feet are, in blocks; {@link #FAR} if there is no way or none is known. */
    public float distance(double x, double y, double z) {
        Net n = net();
        int f = find(n, x, y, z);
        return f < 0 ? FAR : n.dist[f];
    }

    /** The floor in a column from which a target can be reached and that is nearest to a height; {@link Ground#NONE} if there is none. */
    public int floor(double x, double z, double near) {
        Net n = net();
        int c = index((int) Math.floor(x), (int) Math.floor(z)), best = Ground.NONE;
        if (c < 0) return best;
        for (int f = n.first[c]; f > 0; f = n.next[f - 1]) {
            if (!n.done[f - 1] || n.hollow[f - 1]) continue;
            int y = n.stand[f - 1];
            if (best == Ground.NONE || Math.abs(y - near) < Math.abs(best - near)) best = y;
        }
        return best;
    }

    /** How many floors are known. */
    public int size() {
        return net().size;
    }

    /** The first time there is nothing old to show: then what is known already is shown. */
    private Net net() {
        return shown.size > 0 ? shown : made;
    }

    private int find(Net n, double x, double y, double z) {
        int c = index((int) Math.floor(x), (int) Math.floor(z)), best = -1;
        if (c < 0) return -1;
        double bestD = Double.MAX_VALUE;
        int hole = -1;
        for (int f = n.first[c]; f > 0; f = n.next[f - 1]) {
            int k = f - 1;
            double over = y - n.stand[k], off = Math.abs(over);
            if (!n.done[k]) continue;
            if (n.hollow[k]) {
                // Two blocks up or down for each cell: who comes into one is not yet at its height
                if (off < 1.3 || off < 2.4 && (n.lead[k] == DOWN ? over > 0 : n.lead[k] == UP && over < 0)) hole = hole < 0 || n.dist[k] < n.dist[hole] ? k : hole;
                continue;
            }
            // In the air over a floor: that is where it will land
            if (over < -2.2 || y >= n.roof[k] || off >= bestD) continue;
            bestD = off;
            best = k;
        }
        // A hole that is being dug goes on, whatever floor it cuts
        if (hole >= 0 && (best < 0 || n.dist[hole] < n.dist[best])) return hole;
        if (best >= 0) return best;
        // The floors of a cell are those of one of its columns; on the others there may be a step or a hole. Then by way of next door
        bestD = Double.MAX_VALUE;
        for (int d = 0; d < 4; d++) {
            int b = beside(c, d, side);
            if (b < 0) continue;
            for (int f = n.first[b]; f > 0; f = n.next[f - 1]) {
                int k = f - 1;
                if (!n.done[k] || n.hollow[k] || n.stand[k] > y + 1.1 || y >= n.roof[k] || y - n.stand[k] > 4 || n.dist[k] >= bestD) continue;
                bestD = n.dist[k];
                best = k;
            }
        }
        return best;
    }

    // ---- inside ----

    private int index(int x, int z) {
        int cx = Math.floorDiv(x - originX, CELL), cz = Math.floorDiv(z - originZ, CELL);
        return cx < 0 || cz < 0 || cx >= side || cz >= side ? -1 : cz * side + cx;
    }

    /** Looks for the floors of a cell, in one of its columns. What stands between two cells is seen when somebody steps across. */
    private void read(int c) {
        Net n = made;
        if (n.first[c] >= 0) return;
        n.first[c] = 0;
        int x = originX + c % side * CELL, z = originZ + c / side * CELL, start = Integer.MIN_VALUE, stand = 0;
        boolean wet = false;
        int under = low > cave.lowest() ? cave.at(x, low - 1, z) : Cave.OPEN;
        for (int y = low; y < high; y++) {
            int t = cave.at(x, y, z);
            if (t == Cave.NONE) return;
            if (t == Cave.ROCK || t == Cave.LOW && under == Cave.OPEN) {
                if (start != Integer.MIN_VALUE && y - stand >= 2) n.add(c, stand, y, wet);
                start = Integer.MIN_VALUE;
            }
            if (t != Cave.ROCK && start == Integer.MIN_VALUE && (t != Cave.OPEN || under == Cave.ROCK)) {
                start = stand = y;
                wet = false;
            }
            if (t == Cave.LIQUID) {
                stand = y;
                wet = true;
            }
            under = t;
        }
        if (start != Integer.MIN_VALUE && high - stand >= 2) n.add(c, stand, high, wet);
    }

    /** What lies between two cells. */
    private int midX(int c, int d) {
        return originX + c % side * CELL + (d == 0 ? 1 : d == 2 ? -1 : 0);
    }

    private int midZ(int c, int d) {
        return originZ + c / side * CELL + (d == 1 ? 1 : d == 3 ? -1 : 0);
    }

    /** What it costs somebody on floor {@code v} to step over to {@code u}, on top of the walk itself. {@code d}: the way from u to v. */
    private float step(int v, int u, int d) {
        Net n = made;
        int up = n.stand[u] - n.stand[v], over = Math.max(n.stand[u], n.stand[v]);
        if (up > 1 || n.roof[v] - over < 2 || n.roof[u] - over < 2) return FAR;
        float more = up > 0 ? 0.5f : -up > 4 ? (-up - 4) * 0.25f : 0;
        int x = midX(n.cell[u], d), z = midZ(n.cell[u], d);
        boolean feet = cave.at(x, over, z) == Cave.ROCK, head = cave.at(x, over + 1, z) == Cave.ROCK;
        if (!feet && !head) return more;
        // A ridge one block high is stepped over
        if (!head && n.roof[v] - over >= 3 && n.roof[u] - over >= 3 && cave.at(x, over + 2, z) != Cave.ROCK && n.stand[v] == over) return more + 1;
        if (feet) more += cave.breaking(x, over, z);
        if (head) more += cave.breaking(x, over + 1, z);
        return more < DEAREST ? more : FAR;
    }

    /** What it costs to climb from floor {@code v} to {@code u}, whose edge stands over it: two and more blocks of natural rock. */
    private float climb(int v, int u, int d) {
        Net n = made;
        int foot = n.stand[v], top = n.stand[u];
        if (n.roof[v] - top < 2) return FAR;
        int x = midX(n.cell[u], d), z = midZ(n.cell[u], d);
        if (cave.at(x, top, z) == Cave.ROCK || cave.at(x, top + 1, z) == Cave.ROCK) return FAR;
        // The face is between the two or right under the edge. Under one that hangs over there is nothing to hold on to
        if (!hold(x, foot, z)) {
            x = originX + n.cell[u] % side * CELL;
            z = originZ + n.cell[u] / side * CELL;
            if (!hold(x, foot, z)) return FAR;
        }
        return HOLD + CLIMBING * (top - foot);
    }

    private boolean hold(int x, int y, int z) {
        if (cave.at(x, y, z) != Cave.ROCK) y++;
        return cave.at(x, y, z) == Cave.ROCK && cave.grown(x, y, z);
    }

    private static int beside(int c, int d, int side) {
        int x = c % side + DX[d], z = c / side + DZ[d];
        return x < 0 || z < 0 || x >= side || z >= side ? -1 : z * side + x;
    }

    private void spread(int u) {
        Net n = made;
        for (int d = 0; d < 4; d++) {
            int c = beside(n.cell[u], d, side);
            if (c < 0) continue;
            read(c);
            boolean joined = false;
            for (int f = n.first[c]; f > 0; f = n.next[f - 1]) {
                int v = f - 1;
                if (n.hollow[v]) continue;
                boolean climb = n.stand[u] - n.stand[v] > 1;
                float more = climb ? climb(v, u, d) : step(v, u, d);
                if (more == FAR) continue;
                joined |= climb || more < 8;
                if (n.done[v]) continue;
                if (climb) straight(v, u, d, n.dist[u] + more + CELL, CLIMB);
                else relax(v, u, d, more);
            }
            if (!joined) burrow(u, d);
        }
    }

    /** A nearer way for v, by way of u or between u and a floor to one side of it: that is what makes ways run at any angle. */
    private void relax(int v, int u, int d, float more) {
        Net n = made;
        float f = CELL * (n.wet[v] ? WADE : 1), a = n.dist[u] + more, b = FAR;
        int side1 = -1, other = -1;
        if (more < 8) {
            for (int k = 1; k <= 3; k += 2) {
                int e = d + k & 3, c = beside(n.cell[v], e, side);
                if (c < 0) continue;
                for (int g = n.first[c]; g > 0; g = n.next[g - 1]) {
                    int w = g - 1;
                    if (!n.done[w] || n.hollow[w] || n.dist[w] >= b || Math.abs(n.stand[w] - n.stand[v]) > 1) continue;
                    // Seen from w, v lies the other way
                    float s = step(v, w, e + 2 & 3);
                    if (s >= 8 || n.dist[w] + s >= b) continue;
                    b = n.dist[w] + s;
                    side1 = e;
                    other = w;
                }
            }
        }
        float dist = a + f, to = 1, across = 0;
        if (b < FAR && Math.abs(a - b) < f) {
            dist = 0.5f * (a + b + (float) Math.sqrt(2 * f * f - (a - b) * (a - b)));
            to = (dist - a) / f;
            across = (dist - b) / f;
        }
        if (dist >= n.dist[v]) return;
        n.dist[v] = dist;
        boolean turns = across > to;
        n.goal[v] = n.stand[turns ? other : u];
        n.axis[v] = (byte) (turns ? side1 : d + 2 & 3);
        n.lead[v] = WALK;
        // To u is back along d
        float x = -DX[d] * to, z = -DZ[d] * to;
        if (side1 >= 0) {
            x += DX[side1] * across;
            z += DZ[side1] * across;
        }
        n.wayX[v] = (byte) Math.round(x * 127);
        n.wayZ[v] = (byte) Math.round(z * 127);
        n.push(v, dist);
    }

    /**
     * Nobody can come from that side, so how about digging? Looks through the rock level, and along a stair down and up, for a floor on the other
     * side.
     */
    private void burrow(int u, int d) {
        for (int slope = -1; slope <= 1; slope++) bore(u, d, slope);
    }

    private void bore(int u, int d, int slope) {
        Net n = made;
        int c = n.cell[u], y = n.stand[u];
        float cost = n.dist[u];
        for (int k = 1; k <= THROUGH; k++) {
            int x = midX(c, d), z = midZ(c, d);
            c = beside(c, d, side);
            if (c < 0) return;
            y += slope;
            cost = dig(x, y, z, slope, cost);
            if (cost == FAR) return;
            y += slope;
            read(c);
            for (int f = n.first[c]; f > 0; f = n.next[f - 1]) {
                int v = f - 1;
                if (n.hollow[v] || Math.abs(n.stand[v] - y) > 1 || n.roof[v] - Math.max(y, n.stand[v]) < 2) continue;
                if (!n.done[v]) straight(v, u, d, cost + CELL, slope == 0 ? LEVEL : slope < 0 ? UP : DOWN);
                if (n.from[v] == u) {
                    n.dir[v] = (byte) d;
                    n.length[v] = (byte) k;
                    n.slope[v] = (byte) slope;
                }
                return;
            }
            cost = dig(originX + c % side * CELL, y, originZ + c / side * CELL, slope, cost);
            if (cost == FAR || cost - n.dist[u] > DEAREST) return;
        }
    }

    /** A nearer way for v, along one axis and in a way of its own. */
    private void straight(int v, int u, int d, float dist, int lead) {
        Net n = made;
        if (dist >= n.dist[v]) return;
        n.dist[v] = dist;
        n.lead[v] = (byte) lead;
        // For a climb it is enough to know how high
        n.from[v] = lead == CLIMB ? n.stand[u] : u;
        n.wayX[v] = (byte) (-DX[d] * 127);
        n.wayZ[v] = (byte) (-DZ[d] * 127);
        n.push(v, dist);
    }

    /** What a column of a hole costs; infinite if there is no digging there: too hard, or nothing to stand on. */
    private float dig(int x, int y, int z, int slope, float cost) {
        if (y - 2 < low || y + 3 >= high) return FAR;
        int floor = cave.at(x, y - 1, z);
        // Somebody may have dug here already, one lower
        if (floor == Cave.OPEN) floor = cave.at(x, y - 2, z);
        if (floor == Cave.OPEN || floor == Cave.NONE) return FAR;
        for (int i = 0; i < (slope == 0 ? 2 : 3); i++) {
            int t = cave.at(x, y + i, z);
            if (t == Cave.NONE) return FAR;
            if (t == Cave.ROCK) cost += cave.breaking(x, y + i, z);
        }
        return cost + 1;
    }

    /** Somebody will have to dig to get on from a floor: marks where the hole goes, so that those in it know as well. */
    private void hole(int v) {
        Net n = made;
        int u = n.from[v], d = n.dir[v], k = n.length[v], c = n.cell[u], y = n.stand[u];
        for (int i = 1; i < k; i++) {
            c = beside(c, d, side);
            y += 2 * n.slope[v];
            int t = n.add(c, y, y + 3, false);
            if (t < 0) return;
            n.dist[t] = n.dist[u] + (n.dist[v] - n.dist[u]) * i / k;
            n.wayX[t] = n.wayX[v];
            n.wayZ[t] = n.wayZ[v];
            n.lead[t] = n.lead[v];
            n.done[t] = n.hollow[t] = true;
        }
    }
}
