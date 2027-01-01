package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.Signals;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a block tells the signal cables tied to it, and what it does with what they say. Implemented by a block entity; a block without
 * one implements {@link Holder}. Being one is all it takes: cables can be tied to it, a Sensor can read it, and the player can give it
 * a condition on the cable's own screen ("iron_ingot less than 200"), which is kept and saved for it.
 *
 * <p>For a block with an on and an off, this is enough:
 * <pre>
 * private boolean allowed = true;
 * public boolean takesCondition() { return true; }
 * public void conditionChanged(boolean met) { allowed = met; }
 * </pre>
 * or, without keeping anything, ask {@link #allowed(Level, BlockPos)} when it matters: it is one look into a table.
 *
 * <p>Everything here is called on the server thread only, and only while the block is loaded.
 */
public interface SignalPort {
    /** Where a block puts what it tells. The same signal may be added more than once. For names see {@link Sig}. */
    interface Out {
        void add(String signal, long n);

        default void item(ItemStack stack) {
            if (!stack.isEmpty()) add(ModItems.id(stack), stack.getCount());
        }

        default void fluid(Fluid fluid, long n) {
            add(Sig.fluid(fluid.name()), n);
        }
    }

    /** Implemented by a block that is a port without having a block entity (or whose block entity isn't the port). Null = not here. */
    interface Holder {
        SignalPort signalPort(Level level, BlockPos pos, BlockState state);
    }

    /** What it tells: items inside by id, fluids, {@code stat:} numbers. Asked every {@link #signalsEvery} ticks while a cable or sensor is on it. */
    default void writeSignals(Out out) {}

    /** Ticks between two looks. 1 only where a single tick matters. */
    default int signalsEvery() {
        return 5;
    }

    /** False if it should only start telling once the player says so on its screen: what takes a condition mostly gets a cable for that. */
    default boolean sendsAtFirst() {
        return !takesCondition();
    }

    /** True if the player may give it a condition. */
    default boolean takesCondition() {
        return false;
    }

    /**
     * Whether its condition is met. Called when that changes, and once soon after the block was loaded or tied if it is not met.
     * Without a cable or without a condition it counts as met. To tell those apart ask {@link #rule}.
     */
    default void conditionChanged(boolean met) {}

    /** True if it wants {@link #readSignals}. */
    default boolean hearsAll() {
        return false;
    }

    /** All that is on its cables, both colours together, whenever that changes: for blocks that want numbers and not just a yes or no. */
    default void readSignals(Signals all) {}

    /** Whether the condition of the block at this position (a controller, not a filler) is met. True if it has none, and on a client. */
    static boolean allowed(Level level, BlockPos pos) {
        return Hook.allowed.test(level, pos);
    }

    /** How it stands with the condition of a block. */
    enum Rule {
        /** It has none, or no cable to hear (any more), or nobody has looked yet: that takes a tick after it was set or loaded. */
        NONE,
        MET, UNMET
    }

    /**
     * Whether there is a condition on the block at this position (a controller, not a filler), and whether it is met right now. For blocks to
     * which "met" is something else than "has none", as for a train that waits for a signal: {@link #conditionChanged} doesn't tell these two
     * apart. One look into a table, good for every tick; always up to date, also after loading and when the cable is cut. NONE on a client.
     */
    static Rule rule(Level level, BlockPos pos) {
        return Hook.rule.apply(level, pos);
    }

    /** Filled in by the logic package. */
    final class Hook {
        public static BiPredicate<Level, BlockPos> allowed = (level, pos) -> true;
        public static BiFunction<Level, BlockPos, Rule> rule = (level, pos) -> Rule.NONE;

        private Hook() {}
    }
}
