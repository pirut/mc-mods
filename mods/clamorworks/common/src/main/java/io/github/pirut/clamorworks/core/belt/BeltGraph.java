package io.github.pirut.clamorworks.core.belt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Every belt of one level, and the items on them.
 *
 * <p>Cells find their own neighbours: put() and remove() are all there is to building. A cell is one block long
 * ({@link #UNIT} units) and has two lanes; items on a lane keep {@link #SPACING} units apart, across block edges too.
 *
 * <ul>
 * <li>A belt feeds the cell in front of it. Slope UP starts at y and feeds the cell in front at y+1. Slope DOWN takes from the
 *     cell behind at y+1 and feeds the one in front at y.
 * <li>Fed from behind it is straight. Fed by exactly one side and not from behind it is a curve. Any other side feeder
 *     side-loads: both its lanes drop on the near lane, at {@link #MERGE}, when there is a gap. Slopes, dives and dividers are only fed
 *     from behind.
 * <li>A DIVE_IN goes to the nearest DIVE_OUT of the same speed and direction, at most {@code reach} blocks between them. The hidden
 *     way is as long as the belt would be. <b>Items on the hidden way belong to the DIVE_IN cell and have pos 256 and up</b>: save and sync
 *     them like the others, but do not draw them.
 * <li>A DIVIDER hands items to the cells in front, left and right in turn, for each lane on its own, or to one of them first. Belts that
 *     run into its sides feed it too (unless another divider does from behind): in turn as well, or one of them first. See {@link Cell#rule}.
 * </ul>
 *
 * <p>Ticks run from the far end back, so a packed belt moves as one. Loops are cut at one place and the cell there looks ahead to
 * see how far the item in front will go, so a packed loop runs too. Cells where nothing moves go to sleep until a neighbour
 * changes. The result only depends on the cells and their contents, not on the order they were put in.
 *
 * <p>In one step an item moves {@link #SPACING} units at most, so that it can't jump over another. A cell that is faster than that takes a
 * second step each tick, with the rest of its speed, while all others stand still.
 *
 * <p>Not thread-safe.
 */
public final class BeltGraph<T> {
    public static final int UNIT = 256, SPACING = 64, PER_LANE = 4, LEFT = 0, RIGHT = 1;
    /** Where side-loaded items land on the near lane. */
    public static final int MERGE = 128;

    private static final int BACK = 0, FROM_LEFT = 1, FROM_RIGHT = 2;
    /** Entry value of a link that carries both lanes on. 0 and 1 mean: side-loads onto that lane. */
    private static final int THROUGH = -1;
    private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};
    private static final int MAX_LOOK_DEPTH = 64;

    public enum Kind { BELT, DIVE_IN, DIVE_OUT, DIVIDER }

    public enum Slope { FLAT, UP, DOWN }

    public enum Shape { STRAIGHT, LEFT, RIGHT }

    /**
     * @param dir where it runs to: 0 north (-z), 1 east (+x), 2 south (+z), 3 west (-x)
     * @param speed units per tick, at most 128
     * @param reach for dives: how many blocks may lie between the two ends
     */
    public record Spec(Kind kind, int dir, Slope slope, int speed, int reach) {
        public Spec {
            dir &= 3;
        }

        public static Spec belt(int dir, int speed) {
            return new Spec(Kind.BELT, dir, Slope.FLAT, speed, 0);
        }

        private boolean dive() {
            return kind == Kind.DIVE_IN || kind == Kind.DIVE_OUT;
        }

        private boolean flatBelt() {
            return kind == Kind.BELT && slope == Slope.FLAT;
        }

        /** Takes items that come in at its own level, travelling in direction a. */
        private boolean accepts(int a) {
            if (flatBelt() || kind == Kind.DIVIDER) return a != ((dir + 2) & 3);
            return kind != Kind.DIVE_OUT && slope != Slope.DOWN && a == dir;
        }
    }

    /** One belt block. */
    public static final class Cell<T> {
        public final int x, y, z;
        /** Read only: change it with {@link BeltGraph#put}. */
        public Spec spec;
        /** Dividers: items that match only go to one exit (the front, see {@link #rule}), and the rest only to the others if there are any. Null = no filter. */
        public Predicate<T> filter;

        private BeltGraph<T> graph;
        private int slot, ord = -1, version;
        private boolean dirty;

        private Cell<T> back, left, right;
        private Shape shape = Shape.STRAIGHT;
        private Cell<T> next;
        private int entry = THROUGH;
        private Cell<T>[] exits;
        private int[] entries;
        private int length = UNIT;
        /** How far items go in the first and in the second step of a tick. */
        private int speed, more;
        /** Takes the second step too. */
        private boolean fast;
        private boolean stopped;

        // Dividers: the exit served first and the feeder let in first (-1 = in turn), the exit for what the filter lets through
        private int firstOut = -1, filterOut, firstIn = -1;
        /** How many cells feed a divider. */
        private int fed;
        /** With more than one: who may hand an item to each lane this tick, worked out by the first one that asks. */
        private long passAt0 = -1, passAt1 = -1, steppedAt = -1;
        private int pass0, pass1;

        // at = positions of both lanes, then the positions before the last step, and for fast cells those at the start of the tick. Index 0 of a
        // lane is the item furthest along.
        private int cap = PER_LANE, n0, n1;
        private int[] at = new int[4 * PER_LANE];
        private Object[] items = new Object[2 * PER_LANE];
        private boolean moved0 = true, moved1 = true;
        /** Whose turn it is: bit 0 the lane that side-loads first, bits 1-2 and 3-4 the next exit of each divider lane; for the rest see lastIn. */
        private int turn;
        /** Loops only: bit 0/1 = the last item of the lane came in before this cell's turn this tick; bits 8.. same for item i of a lane. */
        private int held;

        // for working out the tick order
        private int open, seen, low, walk;
        private boolean cut, placed, stacked;
        private Ring<T> ring;

        private Cell(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** Dividers: exits are 0 front, 1 left, 2 right; feeders 0 behind, 1 left, 2 right; -1 = all in turn. */
        public void rule(int firstOut, int filterOut, int firstIn) {
            if (this.firstOut == firstOut && this.filterOut == filterOut && this.firstIn == firstIn) return;
            this.firstOut = Math.max(-1, Math.min(2, firstOut));
            this.filterOut = Math.max(0, Math.min(2, filterOut));
            this.firstIn = Math.max(-1, Math.min(2, firstIn));
            touch();
        }

        public int firstOut() {
            return firstOut;
        }

        public int filterOut() {
            return filterOut;
        }

        public int firstIn() {
            return firstIn;
        }

        /** True for a divider that takes items in at its sides. */
        public boolean sideFed() {
            settle();
            return exits != null && (left != null || right != null);
        }

        /** Holds everything on this cell where it is, or lets it go again. Items still come in from behind while there is room. */
        public void stop(boolean stopped) {
            if (this.stopped == stopped) return;
            this.stopped = stopped;
            pace();
            touch();
        }

        public boolean stopped() {
            return stopped;
        }

        private void pace() {
            speed = stopped ? 0 : Math.max(0, Math.min(SPACING, spec.speed));
            more = stopped ? 0 : Math.max(0, Math.min(SPACING, spec.speed - SPACING));
            if (fast == spec.speed > SPACING) return;
            fast = !fast;
            at = Arrays.copyOf(at, (fast ? 6 : 4) * cap);
            if (fast) System.arraycopy(at, 2 * cap, at, 4 * cap, 2 * cap);
        }

        /** STRAIGHT, or the side a curve is fed from. */
        public Shape shape() {
            settle();
            return shape;
        }

        /** The cell this one feeds, or null. For dividers the one in front. */
        public Cell<T> next() {
            settle();
            return exits != null ? exits[0] : next;
        }

        /** 256, or more for a DIVE_IN with its other end: 256 for every block from one end to the other. */
        public int length() {
            settle();
            return length;
        }

        public int count(int lane) {
            return lane == 0 ? n0 : n1;
        }

        @SuppressWarnings("unchecked")
        public T item(int lane, int i) {
            check(lane, i);
            return (T) items[lane * cap + i];
        }

        /** How far along the item is, 0..255 (256 and up: on the hidden way of a dive). i = 0 is furthest along. */
        public int pos(int lane, int i) {
            check(lane, i);
            return at[lane * cap + i];
        }

        /** Where it was a tick ago, measured in this cell: below 0 when it came in during the last tick. */
        public int prevPos(int lane, int i) {
            check(lane, i);
            return at[(lane + (fast ? 4 : 2)) * cap + i];
        }

        private void check(int lane, int i) {
            if (i < 0 || i >= count(lane)) throw new IndexOutOfBoundsException("item " + i + " of " + count(lane));
        }

        /** Puts an item at pos 0..255. False if it would overlap another, also one just across the edge of the cell. */
        public boolean insert(int lane, int pos, T item) {
            if (item == null || !free(lane, pos)) return false;
            int n = count(lane), i = n;
            while (i > 0 && at[lane * cap + i - 1] < pos) i--;
            add(lane, i, item, pos, pos, pos);
            touch();
            return true;
        }

        /** The place nearest to {@code near}, less than 64 units away from it, where {@link #insert} would work; -1 if there is none. */
        public int fit(int lane, int near) {
            if (free(lane, near)) return near;
            int best = -1, off = SPACING;
            int n = count(lane), base = lane * cap;
            for (int i = -2; i < n; i++) {
                int p;
                if (i >= 0) p = at[base + i];
                else if (i == -1) p = aheadPos(lane);
                else p = behindPos(lane);
                if (p == Integer.MAX_VALUE || p == Integer.MIN_VALUE) continue;
                for (int q = p - SPACING; q <= p + SPACING; q += 2 * SPACING) {
                    int d = Math.abs(q - near);
                    if (d < off && free(lane, q)) {
                        best = q;
                        off = d;
                    }
                }
            }
            return best;
        }

        private boolean free(int lane, int pos) {
            if (pos < 0 || pos >= UNIT || graph == null) return false;
            settle();
            int n = count(lane), base = lane * cap;
            for (int i = 0; i < n; i++) if (Math.abs(at[base + i] - pos) < SPACING) return false;
            return aheadPos(lane) - pos >= SPACING && (long) pos - behindPos(lane) >= SPACING;
        }

        /** Last item of the next cell, as a position in this one; MAX_VALUE if there is none. */
        private int aheadPos(int lane) {
            if (exits != null || next == null || entry != THROUGH || next.count(lane) == 0) return Integer.MAX_VALUE;
            return length + next.tail(lane);
        }

        /** First item of the cell behind, as a position in this one; MIN_VALUE if there is none. */
        private int behindPos(int lane) {
            int nearest = Integer.MIN_VALUE;
            for (int k = 0; k < 3; k++) {
                Cell<T> f = feeder(k);
                if (f == null || f.exits != null || f.entry != THROUGH || f.count(lane) == 0) continue;
                nearest = Math.max(nearest, Math.min(f.at[lane * f.cap], f.length - 1) - f.length);
            }
            return nearest;
        }

        /** Removes an item and returns it. */
        @SuppressWarnings("unchecked")
        public T take(int lane, int i) {
            check(lane, i);
            T item = (T) items[lane * cap + i];
            drop(lane, i);
            touch();
            return item;
        }

        /** False when the lane is backed up: it has items and none of them moved in the last tick. */
        public boolean moving(int lane) {
            return count(lane) == 0 || (lane == 0 ? moved0 : moved1);
        }

        /** Goes up by one on any change that is not plain flow: insert, take, set and building. */
        public int version() {
            settle();
            return version;
        }

        /** Replaces the contents of a lane (sync, load). Positions may be in any order; items that would overlap are pushed back or, with no room, left out. */
        public void set(int lane, int[] pos, List<T> newItems) {
            int n = Math.min(pos.length, newItems.size());
            clear(lane);
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
            Arrays.sort(order, (a, b) -> Integer.compare(pos[b], pos[a]));
            int limit = Integer.MAX_VALUE;
            for (Integer i : order) {
                int p = Math.min(pos[i], limit);
                if (p < 0 || newItems.get(i) == null) continue;
                add(lane, count(lane), newItems.get(i), p, p, p);
                limit = p - SPACING;
            }
            touch();
        }

        /**
         * Whose turn it is at a divider or a side-load. Together with the items it is all there is to a cell, so a copy that gets both
         * (sync, save) stays the same as the original. Fits in 8 bits.
         */
        public int phase() {
            return turn;
        }

        public void phase(int phase) {
            turn = phase;
            touch();
        }

        /** Wakes the cell and counts as a change. Call it after changing {@link #filter}. */
        public void touch() {
            version++;
            moved0 = moved1 = true;
            if (graph == null) return;
            graph.wake(this);
            graph.wakeFeeders(this);
            // Others that wait for their turn at the same divider
            if (next != null && next.fed > 1) graph.wakeFeeders(next);
        }

        private void settle() {
            if (graph != null && graph.dirtyCount > 0) graph.relink();
        }

        private int tail(int lane) {
            return at[lane * cap + count(lane) - 1];
        }

        private void count(int lane, int n) {
            if (lane == 0) n0 = n;
            else n1 = n;
        }

        /** @param prev where it was before this step. @param start where it was at the start of the tick */
        private void add(int lane, int i, T item, int pos, int prev, int start) {
            int n = count(lane);
            if (n == cap) grow();
            int base = lane * cap, old = base + 2 * cap, first = old + 2 * cap;
            for (int k = n; k > i; k--) {
                at[base + k] = at[base + k - 1];
                at[old + k] = at[old + k - 1];
                if (fast) at[first + k] = at[first + k - 1];
                items[base + k] = items[base + k - 1];
            }
            at[base + i] = pos;
            at[old + i] = fast ? prev : start;
            if (fast) at[first + i] = start;
            items[base + i] = item;
            count(lane, n + 1);
        }

        private void drop(int lane, int i) {
            int n = count(lane) - 1, base = lane * cap, old = base + 2 * cap;
            for (int k = i; k < n; k++) {
                at[base + k] = at[base + k + 1];
                at[old + k] = at[old + k + 1];
                if (fast) at[old + 2 * cap + k] = at[old + 2 * cap + k + 1];
                items[base + k] = items[base + k + 1];
            }
            items[base + n] = null;
            count(lane, n);
        }

        private void clear(int lane) {
            Arrays.fill(items, lane * cap, (lane + 1) * cap, null);
            count(lane, 0);
        }

        private void grow() {
            int big = cap * 2, parts = fast ? 6 : 4;
            int[] a = new int[parts * big];
            Object[] o = new Object[2 * big];
            for (int k = 0; k < parts; k++) System.arraycopy(at, k * cap, a, k * big, cap);
            for (int k = 0; k < 2; k++) System.arraycopy(items, k * cap, o, k * big, cap);
            at = a;
            items = o;
            cap = big;
        }

        private int exitCount() {
            return exits == null ? 1 : 3;
        }

        private Cell<T> exit(int k) {
            return exits == null ? next : exits[k];
        }

        private Cell<T> feeder(int k) {
            return k == BACK ? back : k == FROM_LEFT ? left : right;
        }

        private void feeder(int k, Cell<T> c) {
            if (k == BACK) back = c;
            else if (k == FROM_LEFT) left = c;
            else right = c;
        }

        private boolean isHeld(int lane, int i) {
            return (held & (1 << lane)) != 0 && i == count(lane) - 1 || i < 8 && (held & (256 << (lane * 8 + i))) != 0;
        }

        @Override
        public String toString() {
            return spec.kind + "@" + x + "," + y + "," + z + " dir " + spec.dir + " " + shape;
        }
    }

    /** Cells that feed each other in a circle. */
    private static final class Ring<T> {
        final List<Cell<T>> cuts = new ArrayList<>(1);
        long movedAt;
    }

    private Cell<T>[] cells = array(64);
    private int size;
    private Cell<T>[] table = array(128);

    private Cell<T>[] dirty = array(64);
    private int dirtyCount;
    private boolean reorder;

    private Cell<T>[] order = array(0);
    private long[] awake = new long[0];
    /** The cells that take a second step, and how many they are. */
    private long[] fast = new long[0];
    private int fastCount;
    /** Counts steps, and ticks. */
    private long time, round;
    /** During the second step of a tick. */
    private boolean second;

    @SuppressWarnings("unchecked")
    private static <T> Cell<T>[] array(int n) {
        return (Cell<T>[]) new Cell<?>[n];
    }

    public int size() {
        return size;
    }

    /** Visits every cell, in no particular order. Do not put or remove while it runs. */
    public void forEach(Consumer<Cell<T>> visitor) {
        for (int i = 0; i < size; i++) visitor.accept(cells[i]);
    }

    // ---- building ----

    /** Adds a belt, or changes the one that is there; that one keeps its items. */
    public Cell<T> put(int x, int y, int z, Spec s) {
        Cell<T> c = get(x, y, z);
        if (c == null) {
            c = new Cell<>(x, y, z);
            c.graph = this;
            if (size == cells.length) cells = Arrays.copyOf(cells, size * 2);
            c.slot = size;
            cells[size++] = c;
            store(c);
        } else {
            if (c.spec.equals(s)) return c;
            unlink(c);
            around(c, c.spec);
            c.touch();
        }
        c.spec = s;
        c.pace();
        if (s.kind == Kind.DIVIDER) {
            c.exits = array(3);
            c.entries = new int[3];
        } else {
            c.exits = null;
            c.entries = null;
        }
        around(c, s);
        reorder = true;
        return c;
    }

    /** Takes a belt away and returns what was on it (empty if there was no belt), furthest along first. */
    public List<T> remove(int x, int y, int z) {
        List<T> out = new ArrayList<>();
        Cell<T> c = get(x, y, z);
        if (c == null) return out;
        for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) out.add(c.item(lane, i));
        unlink(c);
        for (int k = 0; k < 3; k++) {
            Cell<T> f = c.feeder(k);
            if (f != null) {
                detach(f, c);
                f.touch();
            }
        }
        unstore(c);
        around(c, c.spec);
        cells[c.slot] = cells[--size];
        cells[c.slot].slot = c.slot;
        cells[size] = null;
        c.clear(0);
        c.clear(1);
        c.back = c.left = c.right = null;
        c.shape = Shape.STRAIGHT;
        c.version++;
        c.graph = null;
        reorder = true;
        return out;
    }

    /** Marks the cells whose feeders may be different now that the cell at c came, went or changed. */
    private void around(Cell<T> c, Spec s) {
        int x = c.x, y = c.y, z = c.z;
        markDirty(c.graph == null ? null : c);
        markDirty(get(x, y - 1, z));
        for (int d = 0; d < 4; d++) {
            for (int dy = -1; dy <= 1; dy++) markDirty(get(x + DX[d], y + dy, z + DZ[d]));
        }
        if (s.dive()) {
            for (int k = -s.reach - 1; k <= s.reach + 1; k++) {
                Cell<T> o = get(x + DX[s.dir] * k, y, z + DZ[s.dir] * k);
                if (o != null && o.spec != null && o.spec.dive()) markDirty(o);
            }
        }
    }

    private void markDirty(Cell<T> c) {
        if (c == null || c.dirty) return;
        c.dirty = true;
        if (dirtyCount == dirty.length) dirty = Arrays.copyOf(dirty, dirtyCount * 2);
        dirty[dirtyCount++] = c;
    }

    /** Breaks the links to whatever c feeds. */
    private void unlink(Cell<T> c) {
        for (int k = 0; k < c.exitCount(); k++) {
            Cell<T> to = c.exit(k);
            if (to == null) continue;
            for (int f = 0; f < 3; f++) if (to.feeder(f) == c) to.feeder(f, null);
            detach(c, to);
            markDirty(to);
        }
    }

    private void detach(Cell<T> from, Cell<T> to) {
        if (from.exits != null) {
            for (int k = 0; k < 3; k++) if (from.exits[k] == to) from.exits[k] = null;
        } else if (from.next == to) {
            from.next = null;
            from.entry = THROUGH;
            from.length = UNIT;
        }
    }

    private void attach(Cell<T> from, int a, Cell<T> to, int entry) {
        if (from.exits != null) {
            int k = a == from.spec.dir ? 0 : a == ((from.spec.dir + 3) & 3) ? 1 : 2;
            from.exits[k] = to;
            from.entries[k] = entry;
        } else {
            from.next = to;
            from.entry = entry;
            if (from.spec.kind == Kind.DIVE_IN) from.length = UNIT * (Math.abs(to.x - from.x) + Math.abs(to.z - from.z));
        }
    }

    private void relink() {
        for (int i = 0; i < dirtyCount; i++) {
            Cell<T> c = dirty[i];
            dirty[i] = null;
            c.dirty = false;
            if (c.graph != null) relink(c);
        }
        dirtyCount = 0;
    }

    /** Works out what feeds c. */
    private void relink(Cell<T> c) {
        Spec s = c.spec;
        Cell<T> back = s.kind == Kind.DIVE_OUT ? diveFor(c) : feederFrom(c, s.dir);
        Cell<T> left = null, right = null;
        boolean divider = s.kind == Kind.DIVIDER;
        // A divider can't know which way the next item of another one goes, so it couldn't take turns with it
        if (s.flatBelt() || divider && (back == null || back.exits == null)) {
            left = feederFrom(c, (s.dir + 1) & 3);
            right = feederFrom(c, (s.dir + 3) & 3);
            if (divider && left != null && left.exits != null) left = null;
            if (divider && right != null && right.exits != null) right = null;
        }
        c.fed = !divider ? 1 : (back != null ? 1 : 0) + (left != null ? 1 : 0) + (right != null ? 1 : 0);
        Shape shape = divider || back != null || (left == null) == (right == null) ? Shape.STRAIGHT : left != null ? Shape.LEFT : Shape.RIGHT;
        if (back == c.back && left == c.left && right == c.right && shape == c.shape) {
            // Same neighbours, but one of them may have been rebuilt and lost its link.
            if (linked(back, c) && linked(left, c) && linked(right, c)) return;
        }
        for (int k = 0; k < 3; k++) {
            Cell<T> f = c.feeder(k);
            if (f != null && f.graph != null) {
                detach(f, c);
                f.touch();
            }
        }
        c.back = back;
        c.left = left;
        c.right = right;
        c.shape = shape;
        boolean curve = divider || shape != Shape.STRAIGHT;
        if (back != null) attach(back, s.dir, c, THROUGH);
        if (left != null) attach(left, (s.dir + 1) & 3, c, curve ? THROUGH : LEFT);
        if (right != null) attach(right, (s.dir + 3) & 3, c, curve ? THROUGH : RIGHT);
        c.touch();
        reorder = true;
    }

    private static <T> boolean linked(Cell<T> from, Cell<T> to) {
        if (from == null) return true;
        for (int k = 0; k < from.exitCount(); k++) if (from.exit(k) == to) return true;
        return false;
    }

    /** The cell that sends items into c travelling in direction a, or null. */
    private Cell<T> feederFrom(Cell<T> c, int a) {
        boolean down = c.spec.slope == Slope.DOWN && c.spec.kind == Kind.BELT;
        int level = down ? c.y + 1 : c.y;
        if (down) {
            // A cell right above takes what comes at that level first.
            Cell<T> above = get(c.x, level, c.z);
            if (above != null && above.spec.accepts(a)) return null;
        }
        int x = c.x - DX[a], z = c.z - DZ[a];
        Cell<T> f = get(x, level, z);
        if (f != null) {
            Spec s = f.spec;
            boolean feeds = switch (s.kind) {
                case BELT -> s.dir == a && s.slope != Slope.UP;
                case DIVE_OUT -> s.dir == a;
                case DIVIDER -> a != ((s.dir + 2) & 3);
                case DIVE_IN -> false;
            };
            if (feeds) return f;
        }
        f = get(x, level - 1, z);
        return f != null && f.spec.kind == Kind.BELT && f.spec.slope == Slope.UP && f.spec.dir == a ? f : null;
    }

    /** The DIVE_IN that belongs to this DIVE_OUT: each must be the other's nearest. */
    private Cell<T> diveFor(Cell<T> out) {
        Cell<T> in = nearest(out, -1, Kind.DIVE_IN, out.spec.reach);
        return in != null && nearest(in, 1, Kind.DIVE_OUT, in.spec.reach) == out ? in : null;
    }

    private Cell<T> nearest(Cell<T> c, int way, Kind kind, int reach) {
        Spec s = c.spec;
        for (int k = 1; k <= reach + 1; k++) {
            Cell<T> o = get(c.x + DX[s.dir] * k * way, c.y, c.z + DZ[s.dir] * k * way);
            if (o != null && o.spec.kind == kind && o.spec.dir == s.dir && o.spec.speed == s.speed) return o;
        }
        return null;
    }

    // ---- position table (open addressing, linear probing) ----

    private static int hash(int x, int y, int z) {
        int h = x * 0x9E3779B1 ^ z * 0x85EBCA6B ^ y * 0xC2B2AE35;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        return h ^ h >>> 13;
    }

    /** Null when there is no belt there. */
    public Cell<T> get(int x, int y, int z) {
        int mask = table.length - 1;
        for (int i = hash(x, y, z) & mask; ; i = (i + 1) & mask) {
            Cell<T> c = table[i];
            if (c == null || c.x == x && c.y == y && c.z == z) return c;
        }
    }

    private void store(Cell<T> c) {
        if (size * 2 > table.length) {
            Cell<T>[] old = table;
            table = array(old.length * 2);
            for (Cell<T> o : old) if (o != null) slotIn(o);
        }
        slotIn(c);
    }

    private void slotIn(Cell<T> c) {
        int mask = table.length - 1, i = hash(c.x, c.y, c.z) & mask;
        while (table[i] != null) i = (i + 1) & mask;
        table[i] = c;
    }

    private void unstore(Cell<T> c) {
        int mask = table.length - 1, i = hash(c.x, c.y, c.z) & mask;
        while (table[i] != c) i = (i + 1) & mask;
        for (int k = (i + 1) & mask; table[k] != null; k = (k + 1) & mask) {
            int home = hash(table[k].x, table[k].y, table[k].z) & mask;
            if (((k - home) & mask) >= ((k - i) & mask)) {
                table[i] = table[k];
                i = k;
            }
        }
        table[i] = null;
    }

    // ---- tick order ----

    /** Lists the cells so that each comes after the ones it feeds. */
    private void reorder() {
        reorder = false;
        Cell<T>[] seq = array(size), stack = array(size);
        int done = 0;
        for (int i = 0; i < size; i++) {
            Cell<T> c = cells[i];
            c.placed = c.cut = c.stacked = false;
            c.ring = null;
            c.seen = 0;
            c.open = 0;
            for (int k = 0; k < c.exitCount(); k++) if (c.exit(k) != null) c.open++;
        }
        for (int i = 0; i < size; i++) {
            if (cells[i].open == 0 && !cells[i].placed) done = peel(cells[i], seq, done, stack, null);
        }
        if (done < size) done = rings(seq, done, stack);

        long[] bits = new long[(size + 63) >> 6];
        fast = new long[bits.length];
        fastCount = 0;
        for (int i = 0; i < size; i++) {
            Cell<T> c = seq[i];
            if (c.fast) {
                fast[i >> 6] |= 1L << i;
                fastCount++;
            }
            if (c.ord < 0 || c.ring != null || (awake[c.ord >> 6] & 1L << c.ord) != 0) bits[i >> 6] |= 1L << i;
        }
        for (int i = 0; i < size; i++) seq[i].ord = i;
        order = seq;
        awake = bits;
    }

    /** Places c and then everything that was only waiting for it. With a ring: only its cells. */
    private int peel(Cell<T> c, Cell<T>[] seq, int done, Cell<T>[] stack, Ring<T> ring) {
        int top = 0;
        stack[top++] = c;
        c.placed = true;
        while (top > 0) {
            c = stack[--top];
            seq[done++] = c;
            for (int k = 0; k < 3; k++) {
                Cell<T> f = c.feeder(k);
                if (f != null && !f.placed && f.ring == ring && --f.open == 0) {
                    f.placed = true;
                    stack[top++] = f;
                }
            }
        }
        return done;
    }

    /** The cells that are left are on a loop or feed one. Finds the loops (Tarjan), far end first. */
    private int rings(Cell<T>[] seq, int done, Cell<T>[] stack) {
        Cell<T>[] path = array(size), pool = array(size), group = array(size);
        int top = 0, count = 0;
        for (int r = 0; r < size; r++) {
            if (cells[r].placed || cells[r].seen != 0) continue;
            int depth = 0;
            path[depth++] = cells[r];
            while (depth > 0) {
                Cell<T> c = path[depth - 1];
                if (c.seen == 0) {
                    c.seen = c.low = ++count;
                    c.walk = 0;
                    c.stacked = true;
                    pool[top++] = c;
                }
                if (c.walk < c.exitCount()) {
                    Cell<T> to = c.exit(c.walk++);
                    if (to == null || to.placed) continue;
                    if (to.seen == 0) path[depth++] = to;
                    else if (to.stacked) c.low = Math.min(c.low, to.seen);
                    continue;
                }
                depth--;
                if (depth > 0) path[depth - 1].low = Math.min(path[depth - 1].low, c.low);
                if (c.low != c.seen) continue;
                int n = 0;
                Cell<T> m;
                do {
                    m = pool[--top];
                    m.stacked = false;
                    group[n++] = m;
                } while (m != c);
                if (n == 1) {
                    c.placed = true;
                    seq[done++] = c;
                } else {
                    done = ring(group, n, seq, done, stack);
                }
            }
        }
        return done;
    }

    /** Orders one loop: cut it at a fixed cell and peel it from there, again and again until all is placed. */
    private int ring(Cell<T>[] group, int n, Cell<T>[] seq, int done, Cell<T>[] stack) {
        Ring<T> ring = new Ring<>();
        ring.movedAt = round;
        for (int i = 0; i < n; i++) group[i].ring = ring;
        for (int i = 0; i < n; i++) {
            Cell<T> c = group[i];
            c.open = 0;
            for (int k = 0; k < c.exitCount(); k++) if (c.exit(k) != null && c.exit(k).ring == ring) c.open++;
        }
        int end = done + n;
        while (done < end) {
            Cell<T> cut = null;
            for (int i = 0; i < n; i++) if (!group[i].placed && (cut == null || cutsBetter(group[i], cut))) cut = group[i];
            cut.cut = true;
            ring.cuts.add(cut);
            done = peel(cut, seq, done, stack, ring);
        }
        return done;
    }

    private static boolean cutsBetter(Cell<?> a, Cell<?> b) {
        int pa = cutCost(a), pb = cutCost(b);
        if (pa != pb) return pa < pb;
        if (a.y != b.y) return a.y < b.y;
        if (a.z != b.z) return a.z < b.z;
        return a.x < b.x;
    }

    /**
     * Looking ahead is exact along plain belts but has to guess low at a side-load, so the best place to cut is right after one: then
     * the whole loop lies between the cut and the guess.
     */
    private static int cutCost(Cell<?> c) {
        if (c.exits != null) return 3;
        if (c.entry != THROUGH) return 4;
        for (int k = 0; k < 3; k++) {
            Cell<?> f = c.feeder(k);
            if (f != null && f.ring == c.ring && f.exits == null && f.entry != THROUGH) return 0;
        }
        for (int k = 0; k < 3; k++) {
            Cell<?> f = c.feeder(k);
            if (f != null && f.ring == c.ring && f.exits != null) return 1;
        }
        return 2;
    }

    // ---- ticking ----

    private void wake(Cell<T> c) {
        if (c.ord < 0) return;
        awake[c.ord >> 6] |= 1L << c.ord;
        // The cut cell of a loop runs before the cell it feeds, so it has to be up whenever anything in the loop is.
        if (c.ring != null) for (int i = 0; i < c.ring.cuts.size(); i++) {
            int o = c.ring.cuts.get(i).ord;
            awake[o >> 6] |= 1L << o;
        }
    }

    private void wakeFeeders(Cell<T> c) {
        if (c.back != null) wake(c.back);
        if (c.left != null) wake(c.left);
        if (c.right != null) wake(c.right);
    }

    /** Moves everything by one tick. */
    public void tick() {
        if (dirtyCount > 0) relink();
        if (reorder) reorder();
        round++;
        steps();
        if (fastCount == 0) return;
        second = true;
        steps();
        second = false;
    }

    private void steps() {
        time++;
        long[] awake = this.awake;
        for (int w = 0; w < awake.length; w++) {
            long todo = second ? fast[w] : -1L;
            // Read again after every cell: a cell that moves wakes the ones behind it, which come later.
            for (long bits; (bits = awake[w] & todo) != 0; ) {
                int b = Long.numberOfTrailingZeros(bits);
                todo &= b == 63 ? 0 : -1L << b + 1;
                step(order[(w << 6) + b]);
            }
        }
    }

    /** How far an item may go in this step. */
    private int pace(Cell<T> c) {
        return second ? c.more : c.speed;
    }

    /** Whether a cell that comes later in the order is still going to be stepped this time. */
    private boolean later(Cell<T> to, Cell<T> c) {
        return to.ord > c.ord && (!second || to.fast);
    }

    /** How far the front item of a lane had come before this step, in this tick. */
    private int went(Cell<T> c, int lane) {
        return second ? c.at[lane * c.cap] - c.at[(lane + 4) * c.cap] : 0;
    }

    /** True if any cell would have work to do next tick. */
    public boolean busy() {
        if (dirtyCount > 0 || reorder) return true;
        for (long w : awake) if (w != 0) return true;
        return false;
    }

    private void step(Cell<T> c) {
        boolean before0 = second && c.moved0, before1 = second && c.moved1;
        if (c.n0 + c.n1 == 0) {
            c.moved0 = c.moved1 = false;
        } else if (c.exits != null) {
            c.moved0 = divide(c, 0);
            c.moved1 = divide(c, 1);
        } else if (c.entry != THROUGH) {
            // Both lanes want the same lane: take turns.
            if ((c.turn & 1) == 0) {
                c.moved0 = merge(c, 0);
                c.moved1 = merge(c, 1);
            } else {
                c.moved1 = merge(c, 1);
                c.moved0 = merge(c, 0);
            }
        } else {
            c.moved0 = flow(c, 0);
            c.moved1 = flow(c, 1);
        }
        c.held = 0;
        c.steppedAt = time;
        if (c.moved0 | c.moved1) {
            wakeFeeders(c);
            if (c.ring != null) c.ring.movedAt = round;
        } else if (!(before0 | before1) && !(c.cut && c.ring.movedAt >= round - 1) && !(c.exits != null && c.n0 + c.n1 > 0)) {
            // Dividers that hold something stay up, since their filter can change without notice.
            awake[c.ord >> 6] &= ~(1L << c.ord);
        }
        c.moved0 |= before0;
        c.moved1 |= before1;
    }

    /** A lane that goes on in the next cell, or just ends. */
    private boolean flow(Cell<T> c, int lane) {
        int n = c.count(lane);
        if (n == 0) return false;
        int p = c.at[lane * c.cap], len = c.length;
        if (c.held != 0 && c.isHeld(lane, 0)) return follow(c, lane, 0, n, 0, p);
        int q = Math.min(p, len - 1), want = q + pace(c);
        Cell<T> to = c.next;
        if (to != null && to.fed > 1) {
            // Others may have put something in there this tick, or will: what it does may only depend on that if nobody else can, that
            // is, when it is this one's turn. Until then it goes as far as the edge.
            if (want >= len && (pass(to, lane) != c || (want = Math.min(want, entrance(c, to, lane))) < len)) want = len - 1;
        } else if (want > len - SPACING) {
            if (to == null) {
                want = Math.min(want, len - 1);
            } else if (to.count(lane) > 0) {
                int room = len + to.tail(lane) - SPACING;
                if (want > room) {
                    if (to.ord > c.ord) room += foresee(to, lane, to.count(lane) - 1, c);
                    want = Math.min(want, room);
                }
            }
        }
        if (want >= len) {
            cross(c, lane, to, want - len, want - q);
            return follow(c, lane, 1, n, 1, want);
        }
        return follow(c, lane, 0, n, 0, Math.max(want, p));
    }

    /** How far the front item of a lane may go for the last one in the next cell. */
    private int entrance(Cell<T> c, Cell<T> to, int lane) {
        int n = to.count(lane);
        if (n == 0) return Integer.MAX_VALUE;
        int room = c.length + to.tail(lane) - SPACING;
        return to.ord > c.ord ? room + foresee(to, lane, n - 1, c) : room;
    }

    /** Hands the front item of a lane to the end of the same lane in another cell. The items behind it still have to close up: see follow. */
    @SuppressWarnings("unchecked")
    private void cross(Cell<T> c, int lane, Cell<T> to, int pos, int went) {
        to.add(lane, to.count(lane), (T) c.items[lane * c.cap], pos, pos - went, pos - went - went(c, lane));
        if (lane == 0) to.moved0 = true;
        else to.moved1 = true;
        if (later(to, c)) to.held |= 1 << lane;
        if (to.fed > 1) lastIn(to, lane, c == to.back ? 0 : c == to.left ? 1 : 2);
        wake(to);
    }

    /**
     * Who may hand an item to a lane of a divider with several feeders in this tick: of those whose front item would get there, the one
     * that goes first, or else the next one after the last. Goes by where items were at the start of the tick, so it makes no difference
     * which feeder runs first.
     */
    private Cell<T> pass(Cell<T> d, int lane) {
        if ((lane == 0 ? d.passAt0 : d.passAt1) != time) {
            int go = d.firstIn >= 0 && arrives(d.feeder(d.firstIn), lane) ? d.firstIn : -1;
            for (int k = 1, last = lastIn(d, lane); k <= 3 && go < 0; k++) if (arrives(d.feeder((last + k) % 3), lane)) go = (last + k) % 3;
            if (lane == 0) {
                d.pass0 = go;
                d.passAt0 = time;
            } else {
                d.pass1 = go;
                d.passAt1 = time;
            }
        }
        int go = lane == 0 ? d.pass0 : d.pass1;
        return go < 0 ? null : d.feeder(go);
    }

    private boolean arrives(Cell<T> f, int lane) {
        if (f == null || f.count(lane) == 0) return false;
        int p = f.at[(f.steppedAt == time ? lane + 2 : lane) * f.cap];
        return Math.min(p, f.length - 1) + pace(f) >= f.length;
    }

    /** The last feeder of a divider's lane, kept in what {@link Cell#phase} leaves free of its 8 bits: 5 and 6, 7 and 0. */
    private static int lastIn(Cell<?> d, int lane) {
        return lane == 0 ? d.turn >> 5 & 3 : d.turn >> 7 & 1 | (d.turn & 1) << 1;
    }

    private static void lastIn(Cell<?> d, int lane, int k) {
        d.turn = lane == 0 ? d.turn & ~0x60 | k << 5 : d.turn & ~0x81 | (k & 1) << 7 | k >> 1;
    }

    /**
     * Moves up the rest of a lane. {@code front} is where the front item is now (in this cell's units); it is still in the arrays if
     * {@code gone} is 0 and has left if it is 1.
     */
    private boolean follow(Cell<T> c, int lane, int i, int n, int gone, int front) {
        int[] at = c.at;
        int base = lane * c.cap, old = base + 2 * c.cap, first = old + 2 * c.cap, speed = pace(c), last = c.length - 1;
        boolean fast = c.fast, second = this.second;
        boolean moved = gone == 1;
        int limit;
        if (gone == 0) {
            if (c.held != 0 && c.isHeld(lane, 0)) {
                moved = true;
            } else {
                int p = at[base];
                at[old] = p;
                if (fast && !second) at[first] = p;
                at[base] = front;
                moved = front != p;
            }
            i = 1;
        }
        limit = Math.min(front - SPACING, last);
        for (; i < n; i++) {
            int p = at[base + i];
            if (c.held != 0 && c.isHeld(lane, i)) {
                // Came in before this cell's turn: it has already moved.
                at[old + i - gone] = at[old + i];
                if (fast) at[first + i - gone] = at[first + i];
                at[base + i - gone] = p;
                moved = true;
                limit = p - SPACING;
                continue;
            }
            int to = p + speed;
            if (to > limit) to = limit;
            if (to < p) to = p;
            at[old + i - gone] = p;
            if (fast) at[first + i - gone] = second ? at[first + i] : p;
            at[base + i - gone] = to;
            moved |= to != p;
            limit = Math.min(to - SPACING, last);
        }
        if (gone == 1) {
            Object[] items = c.items;
            for (int k = 1; k < n; k++) items[base + k - 1] = items[base + k];
            items[base + n - 1] = null;
            c.count(lane, n - 1);
        }
        return moved;
    }

    /** A lane that drops onto the near lane of a belt running past. */
    private boolean merge(Cell<T> c, int lane) {
        int n = c.count(lane);
        if (n == 0) return false;
        int p = c.at[lane * c.cap], len = c.length;
        if (c.held != 0 && c.isHeld(lane, 0)) return follow(c, lane, 0, n, 0, p);
        int q = Math.min(p, len - 1), want = q + pace(c);
        if (want >= len) {
            int spot = gap(c.next, c.entry, MERGE + want - len, c);
            if (spot >= 0) {
                dropIn(c, lane, c.next, c.entry, spot, len - q + spot - MERGE);
                c.turn = c.turn & ~1 | lane ^ 1;
                return follow(c, lane, 1, n, 1, len + SPACING);
            }
            want = len - 1;
        }
        return follow(c, lane, 0, n, 0, Math.max(want, p));
    }

    /** The place from MERGE up to {@code want} where an item fits on a lane, as far along as it can be; -1 if there is none. */
    private int gap(Cell<T> to, int lane, int want, Cell<T> from) {
        int n = to.count(lane), base = lane * to.cap, k = n;
        if (n >= PER_LANE) return -1;
        boolean early = to.ord > from.ord;
        while (k > 0 && to.at[base + k - 1] < MERGE) k--;
        if (k > 0) {
            int ahead = to.at[base + k - 1] - SPACING;
            if (early && ahead < want && ahead + pace(to) >= MERGE) ahead += foresee(to, lane, k - 1, from);
            want = Math.min(want, ahead);
        }
        if (want < MERGE) return -1;
        if (k < n) {
            int behind = to.at[base + k];
            // If that one still has to move, leave room for its whole step.
            if (early && !to.isHeld(lane, k)) behind += pace(to);
            if (behind > want - SPACING) return -1;
        }
        return want;
    }

    @SuppressWarnings("unchecked")
    private void dropIn(Cell<T> c, int lane, Cell<T> to, int near, int spot, int went) {
        int n = to.count(near), i = n;
        while (i > 0 && to.at[near * to.cap + i - 1] < spot) i--;
        to.add(near, i, (T) c.items[lane * c.cap], spot, spot - went, spot - went - went(c, lane));
        if (near == 0) to.moved0 = true;
        else to.moved1 = true;
        if (later(to, c)) to.held |= 256 << near * 8 + i;
        wake(to);
    }

    /** A divider lane: the front item goes to the exit where it gets furthest, in turn when that is the same. */
    @SuppressWarnings("unchecked")
    private boolean divide(Cell<T> c, int lane) {
        int n = c.count(lane);
        if (n == 0) return false;
        int p = c.at[lane * c.cap], len = c.length;
        if (c.held != 0 && c.isHeld(lane, 0)) return follow(c, lane, 0, n, 0, p);
        int q = Math.min(p, len - 1), want = q + pace(c);
        if (want >= len) {
            int allowed = allowed(c, (T) c.items[lane * c.cap]);
            int bits = 1 + 2 * lane, first = c.turn >> bits & 3, best = -1, far = len - 1;
            for (int j = 0; j < 3; j++) {
                int k = (first + j) % 3;
                if ((allowed >> k & 1) == 0) continue;
                Cell<T> to = c.exits[k];
                int get = want;
                if (c.entries[k] != THROUGH) {
                    int spot = gap(to, c.entries[k], MERGE + want - len, c);
                    get = spot < 0 ? -1 : len + spot - MERGE;
                } else if (to.count(lane) > 0) {
                    int room = len + to.tail(lane) - SPACING;
                    if (to.ord > c.ord && room < want) room += foresee(to, lane, to.count(lane) - 1, c);
                    get = Math.min(want, room);
                }
                if (get > far) {
                    far = get;
                    best = k;
                }
                if (k == c.firstOut && get >= len) {
                    far = get;
                    best = k;
                    break;
                }
            }
            if (best >= 0) {
                Cell<T> to = c.exits[best];
                if (c.entries[best] == THROUGH) cross(c, lane, to, far - len, far - q);
                else dropIn(c, lane, to, c.entries[best], MERGE + far - len, far - q);
                if (best != c.firstOut) c.turn = c.turn & ~(3 << bits) | (best + 1) % 3 << bits;
                return follow(c, lane, 1, n, 1, far);
            }
            want = len - 1;
        }
        return follow(c, lane, 0, n, 0, Math.max(want, p));
    }

    /** Bit k set: this item may take exit k. */
    private int allowed(Cell<T> c, T item) {
        int there = (c.exits[0] != null ? 1 : 0) | (c.exits[1] != null ? 2 : 0) | (c.exits[2] != null ? 4 : 0);
        if (c.filter == null) return there;
        int only = 1 << c.filterOut;
        if (c.filter.test(item)) return there & only;
        return (there & ~only) != 0 ? there & ~only : there;
    }

    // ---- looking ahead in loops ----

    private Cell<T> askCell;
    private int askLane, askItem, askStep, askOrd;

    /**
     * How far an item will at least move this tick, in a cell whose turn is still to come. {@code by} is the cell that runs now and
     * wants to follow it. If the way ahead leads round to the item itself, its step must agree with the one assumed for it.
     */
    private int foresee(Cell<T> cell, int lane, int i, Cell<T> by) {
        askCell = cell;
        askLane = lane;
        askItem = i;
        askOrd = by.ord;
        askStep = pace(cell);
        for (int round = 0; round < 6; round++) {
            int step = look(cell, lane, i, 0);
            if (step >= askStep) return askStep;
            askStep = step;
        }
        askStep = 0;
        return look(cell, lane, i, 0);
    }

    private int look(Cell<T> c, int lane, int i, int depth) {
        if (c.held != 0 && c.isHeld(lane, i)) return 0;
        // best: the most it can move given everything seen so far. slack: free room seen so far between it and the item in hand.
        int best = pace(c), slack = 0;
        while (true) {
            int p = c.at[lane * c.cap + i];
            if (i > 0) {
                int ahead = c.at[lane * c.cap + i - 1] - SPACING;
                // Left over from a dive that was longer: whatever lies beyond the end makes no room, nothing goes there
                if (ahead >= c.length) return Math.max(0, Math.min(best, slack + c.length - 1 - p));
                slack += ahead - p;
                i--;
            } else {
                int len = c.length, toEnd = Math.max(0, len - 1 - p);
                if (c.exits != null) return Math.max(0, Math.min(best, slack + Math.max(toEnd, dividerRoom(c, lane, p, depth))));
                Cell<T> to = c.next;
                // At a divider with others it may not be this one's turn
                if (to == null || c.entry != THROUGH || to.fed > 1) return Math.max(0, Math.min(best, slack + toEnd));
                int m = to.count(lane);
                if (m == 0) return best;
                int room = len + to.tail(lane) - SPACING - p;
                if (to.ord < askOrd || room < 0) return Math.max(0, Math.min(best, slack + Math.max(0, room)));
                slack += room;
                c = to;
                i = m - 1;
            }
            if (slack >= best) return best;
            if (c == askCell && lane == askLane && i == askItem) return Math.max(0, Math.min(best, slack + askStep));
            if (c.held != 0 && c.isHeld(lane, i)) return Math.max(0, Math.min(best, slack));
            best = Math.min(best, slack + pace(c));
        }
    }

    /** How far the front item of a divider lane can surely go: the best of the exits it may take, or as far as the one that comes first lets it. */
    @SuppressWarnings("unchecked")
    private int dividerRoom(Cell<T> c, int lane, int p, int depth) {
        int allowed = allowed(c, (T) c.items[lane * c.cap]), best = 0, first = SPACING;
        for (int k = 0; k < 3; k++) {
            if ((allowed >> k & 1) == 0) continue;
            int room = c.entries[k] == THROUGH ? exitRoom(c, c.exits[k], lane, p, depth) : 0;
            best = Math.max(best, room);
            if (k == c.firstOut) first = Math.max(room, c.length - p);
        }
        return Math.min(best, first);
    }

    private int exitRoom(Cell<T> c, Cell<T> to, int lane, int p, int depth) {
        int m = to.count(lane);
        if (m == 0) return SPACING;
        int room = c.length + to.tail(lane) - SPACING - p;
        if (to.ord >= askOrd) {
            if (to == askCell && lane == askLane && m - 1 == askItem) room += askStep;
            else if (depth < MAX_LOOK_DEPTH) room += look(to, lane, m - 1, depth + 1);
        }
        return room;
    }
}
