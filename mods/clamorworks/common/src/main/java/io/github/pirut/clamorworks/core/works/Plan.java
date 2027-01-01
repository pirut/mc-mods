package io.github.pirut.clamorworks.core.works;

import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.logistics.BeltTier;
import java.util.List;
import java.util.Map;

/**
 * What came of an {@link Order}. All amounts are a minute, except power, which is a tick, as everywhere in the game. Nothing in here changes.
 *
 * @param steps every kind of machine at work, what digs first and what makes the thing itself last
 * @param trees the same as a tree for each thing that was asked for: what it is made of, and what that is made of
 * @param raw what has to be brought: nothing known makes it, or the order says it is there
 * @param surplus what comes along and nobody needs
 * @param missing research it takes that isn't done, in an order in which it can be done, with everything before it
 * @param flows everything that goes from one machine to another, and what was asked for
 */
public record Plan(List<Step> steps, List<Node> trees, List<Flow> raw, List<Surplus> surplus, List<Tech> missing, List<Flow> flows, Totals totals,
                   BeltTier belt, ArmKind arm) {

    /** Some of a thing, a minute. */
    public record Flow(String item, double perMinute, double belts) {}

    /**
     * One kind of machine at one kind of work.
     *
     * @param product what it is there for; what else comes out is in {@code out}
     * @param way how, for {@link Planner#key}; {@code way.note()} says what else it needs, and {@code way.in()} with a count of 0 what has to be there
     * @param machine full id; {@code spec} is null for the game's own furnaces and crafting table
     * @param count machines, exactly: 2.3 are three, one of which is idle most of the time
     * @param runs how often it is done a minute, by all of them together
     * @param power what all of them draw together, a tick. Below zero: that much is made
     * @param noise Din a tick, by all of them
     * @param arms arms round one of these machines. A drill hands out by itself, and pipes need none
     * @param missing the research it still takes, for the way or the machine; null if none
     */
    public record Step(String product, Ways.Way way, String machine, MachineSpec spec, Tuning tuning, double count, double runs, List<Flow> in, List<Flow> out,
                       double power, double noise, int arms, String missing) {
        /** How many to build. */
        public int whole() {
            return (int) Math.ceil(count - 1e-6);
        }

        /** 0..1, how much of the time they work if that many are built. */
        public double busy() {
            return whole() == 0 ? 0 : Math.min(1, count / whole());
        }
    }

    /**
     * Some of a thing, and where it comes from.
     *
     * @param step null if it is brought in (see {@code raw})
     * @param count the machines of that step that work for this alone: over the whole tree they add up to {@link Step#count}, unless something goes round
     * @param kind {@link Kind#LOOP}: it comes out of a step further up in the tree, and round it goes. {@link Kind#BESIDE}: it comes along with something else
     */
    public record Node(String item, double perMinute, Step step, double count, Kind kind, List<Node> in) {}

    public enum Kind { MADE, RAW, LOOP, BESIDE }

    /** @param burns a still burns it off, with a flame and much noise. If not, whatever makes it stops when it is full of it */
    public record Surplus(String item, double perMinute, boolean burns) {}

    /**
     * @param machines how many to build, by full id, in the order of the steps
     * @param power a tick, for machines and for arms, while everything runs; {@code most}: if all that are built work at once
     * @param made power it makes itself, a tick
     * @param noise Din a tick
     */
    public record Totals(Map<String, Integer> machines, int arms, double power, double armPower, double most, double made, double noise) {}

    /** True if nothing makes what was asked for: then it is all in {@code raw}. */
    public boolean empty() {
        return steps.isEmpty();
    }

    /** What is missing of one kind, or 0. */
    public double rawOf(String item) {
        for (Flow f : raw) if (f.item.equals(item)) return f.perMinute;
        return 0;
    }

    /** Null if nothing in here makes it. */
    public Step step(String product) {
        for (Step s : steps) if (s.product.equals(product)) return s;
        return null;
    }
}
