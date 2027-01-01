package io.github.pirut.clamorworks.core;

/** Shares out power in one network for one tick. */
public final class PowerNet {
    /**
     * @param satisfaction 0..1, the part of the demand that was met
     * @param used 0..1, the part of the supply that was drawn (charging storage counts)
     * @param storedDelta change of the stored power, negative when drawn from
     */
    public record Result(double satisfaction, double used, double storedDelta) {}

    /** Makers go first, storage fills the gap, and what is left over charges storage. */
    public static Result solve(double demand, double supply, double stored, double capacity) {
        demand = Math.max(0, demand);
        supply = Math.max(0, supply);
        capacity = Math.max(0, capacity);
        stored = Math.max(0, Math.min(stored, capacity));
        double direct = Math.min(demand, supply);
        double drawn = Math.min(demand - direct, stored);
        double charge = drawn > 0 ? 0 : Math.min(supply - direct, capacity - stored);
        double satisfaction = demand <= 0 ? 1 : Math.min(1, (direct + drawn) / demand);
        double used = supply <= 0 ? 0 : Math.min(1, (direct + charge) / supply);
        return new Result(satisfaction, used, charge - drawn);
    }

    /** Ticks of steam, at full output, below which an engine eases off. */
    public static final int EASE = 30;

    /**
     * 0..1, the part of its full output an engine offers with this much steam left. One that gets less steam than it could use settles where
     * it uses what it gets, rather than running flat out and standing still by turns.
     *
     * @param perTick what it uses at full output
     */
    public static double ease(double steam, double perTick) {
        return Math.max(0, Math.min(1, steam / (perTick * EASE)));
    }

    private PowerNet() {}
}
