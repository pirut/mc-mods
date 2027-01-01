package io.github.pirut.clamorworks.core;

import java.util.Collection;

/** One connected set of pipes and tanks. It holds one fluid, spread evenly, so only the total is kept. */
public final class FluidNet {
    public static final int PIPE = 100, TANK = 2500;

    private Fluid fluid;
    private int amount;
    private int capacity;

    public FluidNet(int capacity) {
        this.capacity = Math.max(0, capacity);
    }

    /** Null when empty. */
    public Fluid fluid() { return fluid; }
    public int amount() { return amount; }
    public int capacity() { return capacity; }

    /** 0..1, how full it is. */
    public double level() {
        return capacity == 0 ? 0 : Math.min(1, amount / (double) capacity);
    }

    /** Changes the size. What no longer fits is spilled; returns how much that was. */
    public int resize(int newCapacity) {
        capacity = Math.max(0, newCapacity);
        int spilled = Math.max(0, amount - capacity);
        amount -= spilled;
        if (amount == 0) fluid = null;
        return spilled;
    }

    /** Puts fluid in; returns how much went in. 0 when another fluid is in the pipes. */
    public int push(Fluid f, int max) {
        if (f == null || max <= 0 || (fluid != null && fluid != f)) return 0;
        int n = Math.min(max, capacity - amount);
        if (n <= 0) return 0;
        fluid = f;
        amount += n;
        return n;
    }

    /** Takes fluid out; returns how much came. {@code f} null takes whatever is there. */
    public int pull(Fluid f, int max) {
        if (max <= 0 || fluid == null || (f != null && f != fluid)) return 0;
        int n = Math.min(max, amount);
        amount -= n;
        if (amount == 0) fluid = null;
        return n;
    }

    /**
     * Shares out what there is among everybody who wants some: each gets the same, and what one doesn't need goes to the others.
     *
     * @param turn who gets the odd units first; count it up from round to round, so that it is somebody else's turn each time
     * @return how much each gets: never more than it wants, and all of {@code amount} unless everybody has enough
     */
    public static int[] share(int amount, int[] wants, int turn) {
        int[] out = new int[wants.length];
        int open = 0;
        for (int w : wants) if (w > 0) open++;
        int first = wants.length == 0 ? 0 : Math.floorMod(turn, wants.length);
        while (amount > 0 && open > 0) {
            int each = Math.max(1, amount / open);
            open = 0;
            for (int k = 0; k < wants.length && amount > 0; k++) {
                int i = (first + k) % wants.length, n = Math.min(Math.min(each, wants[i] - out[i]), amount);
                if (n <= 0) continue;
                out[i] += n;
                amount -= n;
                if (out[i] < wants[i]) open++;
            }
        }
        return out;
    }

    /** Replaces the contents (load). */
    public void set(Fluid f, int newAmount) {
        amount = f == null ? 0 : Math.max(0, Math.min(newAmount, capacity));
        fluid = amount == 0 ? null : f;
    }

    /** False when the two hold different fluids: do not connect them. */
    public static boolean canJoin(FluidNet a, FluidNet b) {
        return a.fluid == null || b.fluid == null || a.fluid == b.fluid;
    }

    /** One network out of several. When fluids differ, the largest amount wins and the others are lost: check canJoin first. */
    public static FluidNet join(Collection<FluidNet> parts) {
        int cap = 0;
        int[] sums = new int[Fluid.values().length];
        for (FluidNet p : parts) {
            cap += p.capacity;
            if (p.fluid != null) sums[p.fluid.ordinal()] += p.amount;
        }
        int best = 0;
        for (int i = 1; i < sums.length; i++) if (sums[i] > sums[best]) best = i;
        FluidNet out = new FluidNet(cap);
        out.set(Fluid.values()[best], sums[best]);
        return out;
    }

    /** Breaks this network into pieces of the given sizes; the fluid is shared by size, to the last unit, as far as it fits. */
    public FluidNet[] split(int... capacities) {
        FluidNet[] out = new FluidNet[capacities.length];
        long total = 0;
        for (int c : capacities) total += Math.max(0, c);
        long seen = 0, given = 0;
        long share = Math.min(amount, total);
        for (int i = 0; i < out.length; i++) {
            out[i] = new FluidNet(capacities[i]);
            seen += out[i].capacity;
            long upTo = total == 0 ? 0 : share * seen / total;
            out[i].set(fluid, (int) (upTo - given));
            given = upTo;
        }
        return out;
    }
}
