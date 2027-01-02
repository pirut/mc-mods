package io.github.pirut.clamorworks.core;

/** Shares out power in one network for one tick. */
public final class PowerNet {
    /**
     * @param satisfaction 0..1, the part of the demand that was met
     * @param used 0..1, the part of the supply that was drawn (charging storage counts)
     * @param storedDelta change of the stored power, negative when drawn from
     */
    public record Result(double satisfaction, double used, double storedDelta) {}

    /** Makers go first (in what order: {@link #shares}), storage fills the gap, and what is left over charges storage. */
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

    /** Turns in which makers of power are asked: {@link #shares} loads all of one turn before any of the next. */
    public static final int TURBINES = 0, SUN = 1, ENGINES = 2, TURNS = 3;

    /**
     * How hard each turn's makers have to work, 0..1, for {@code drawn} power in all: turbines first, whose reactor has to get rid of its
     * heat, then the sun and lava, which cost nothing, and what burns fuel last.
     *
     * @param supply what the makers of each turn could make together
     */
    public static double[] shares(double drawn, double[] supply) {
        double[] out = new double[supply.length];
        for (int i = 0; i < out.length; i++) {
            if (supply[i] <= 0) continue;
            out[i] = Math.max(0, Math.min(1, drawn / supply[i]));
            drawn -= out[i] * supply[i];
        }
        return out;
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
