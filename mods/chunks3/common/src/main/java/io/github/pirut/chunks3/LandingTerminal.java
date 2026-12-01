package io.github.pirut.chunks3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * A {@link Landing} on its way through the queue of waiting arrivals: tells it how its request ended once, whatever
 * ways the engine finds to end it. Server thread.
 */
final class LandingTerminal {
    private final Landing landing;
    private boolean finished;

    LandingTerminal(Landing landing) { this.landing = landing; }

    /** The request itself. */
    Landing request() { return landing; }

    boolean finished() { return finished; }

    /** The wait the request starts from; a request that throws gets a new one. */
    ArrivalWait.Wait startWait() {
        try {
            ArrivalWait.Wait wait = landing.startWait();
            return wait == null ? ArrivalWait.Wait.NEW : wait;
        } catch (RuntimeException failure) {
            Cubic.LOGGER.warn("An arrival request's start wait failed; starting a new one", failure);
            return ArrivalWait.Wait.NEW;
        }
    }

    /** Tells the request how it ended, the first time only; returns whether this call did. A request that throws is logged, not rethrown. */
    boolean finish(Landing.Outcome outcome, ArrivalWait.Wait waited) {
        if (finished) return false;
        finished = true;
        try {
            landing.finished(new Landing.Result(outcome, waited));
        } catch (RuntimeException failure) {
            Cubic.LOGGER.warn("An arrival request failed to hear that it ended ({})", outcome, failure);
        }
        return true;
    }

    /** As {@link #finish}, for the arrival of a request that may have none. */
    static boolean finish(@Nullable LandingTerminal terminal, Landing.Outcome outcome, ArrivalWait.Wait waited) {
        return terminal != null && terminal.finish(outcome, waited);
    }

    /**
     * Takes every entry {@code which} picks out of {@code queue}, in queue order, lets go of what each held, and gives back what
     * is left to do once the caller is done with the queue: tell each entry's request, if it has one, that it ended as
     * {@code outcome}. Telling them at once could change the queue under whoever walks it.
     */
    static <E> List<Runnable> drain(List<E> queue, Predicate<E> which, Consumer<E> release,
                                    Function<E, LandingTerminal> terminalOf, Function<E, ArrivalWait.Wait> waitedOf, Landing.Outcome outcome) {
        List<Runnable> told = new ArrayList<>();
        for (int i = 0; i < queue.size(); ) {
            E entry = queue.get(i);
            if (!which.test(entry)) { i++; continue; }
            queue.remove(i);
            release.accept(entry);
            LandingTerminal terminal = terminalOf.apply(entry);
            ArrivalWait.Wait waited = waitedOf.apply(entry);
            if (terminal != null) told.add(() -> terminal.finish(outcome, waited));
        }
        return told;
    }

    /** Does what {@link #drain} left to do. */
    static void run(List<Runnable> told) {
        for (Runnable tell : told) tell.run();
    }
}
