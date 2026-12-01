package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * An arrival request that brings a {@link Landing} hears exactly one outcome, however many ways the engine finds to end it, and
 * never from inside a walk over the queue of waiting arrivals.
 */
class LandingTerminalTest {
    /** Records what a request heard. */
    private static final class Hears implements Landing {
        final List<Result> heard = new ArrayList<>();
        RuntimeException throwing;
        ArrivalWait.Wait start = ArrivalWait.Wait.NEW;

        @Override public ArrivalWait.Wait startWait() { return start; }

        @Override public void finished(Result result) {
            heard.add(result);
            if (throwing != null) throw throwing;
        }
    }

    /** What the tests queue: stands for the engine's Arrival, which needs a running server. */
    private record Waiting(String player, LandingTerminal landing, ArrivalWait.Wait waited) {}

    private static final ArrivalWait.Wait WAITED = new ArrivalWait.Wait(120, 40);

    @Test void everyTerminalOutcomeIsDeliveredExactlyOnce() {
        for (Landing.Outcome first : Landing.Outcome.values()) {
            Hears hears = new Hears();
            LandingTerminal terminal = new LandingTerminal(hears);
            assertTrue(terminal.finish(first, WAITED), first.name());
            for (Landing.Outcome later : Landing.Outcome.values()) {
                assertFalse(terminal.finish(later, ArrivalWait.Wait.NEW), first + " followed by " + later);
            }
            assertTrue(terminal.finished());
            assertEquals(List.of(new Landing.Result(first, WAITED)), hears.heard);
            assertEquals(first == Landing.Outcome.LANDED, hears.heard.getFirst().landed());
        }
    }

    @Test void aRequestThatThrowsStillEndsOnceAndItsAnswerIsNotRethrown() {
        Hears hears = new Hears();
        hears.throwing = new IllegalStateException("fare already paid");
        LandingTerminal terminal = new LandingTerminal(hears);
        assertTrue(terminal.finish(Landing.Outcome.TIMED_OUT, WAITED));
        assertFalse(terminal.finish(Landing.Outcome.TIMED_OUT, WAITED), "not told again to retry what threw");
        assertEquals(1, hears.heard.size());
        assertFalse(hears.heard.get(0).landed());
    }

    @Test void aRequestWithNoneHearsNothing() {
        assertFalse(LandingTerminal.finish(null, Landing.Outcome.CANCELLED, WAITED));
        Hears hears = new Hears();
        assertTrue(LandingTerminal.finish(new LandingTerminal(hears), Landing.Outcome.CANCELLED, WAITED));
        assertEquals(Landing.Outcome.CANCELLED, hears.heard.get(0).outcome());
    }

    @Test void theWaitARequestStartsFromIsItsOwnAndAThrowingOneStartsNew() {
        Hears hears = new Hears();
        hears.start = WAITED;
        assertSame(WAITED, new LandingTerminal(hears).startWait(), "a retry of the same place keeps its clock");
        assertEquals(ArrivalWait.Wait.NEW, new LandingTerminal(new Landing() {
            @Override public ArrivalWait.Wait startWait() { throw new IllegalStateException("no clock"); }
            @Override public void finished(Result result) {}
        }).startWait());
        assertEquals(ArrivalWait.Wait.NEW, new LandingTerminal(new Landing() {
            @Override public ArrivalWait.Wait startWait() { return null; }
            @Override public void finished(Result result) {}
        }).startWait());
        assertEquals(ArrivalWait.Wait.NEW, new LandingTerminal(result -> {}).startWait(), "the default is a new wait");
    }

    @Test void aPlayerWhoLeftIsLoggedOutAndAnyOtherCallOffIsCalledOff() {
        // Trips.whyCalledOff names removed first, then death, then another dimension.
        assertEquals(Landing.Outcome.LOGGED_OUT, Landing.Outcome.calledOff(true));
        assertEquals(Landing.Outcome.CALLED_OFF, Landing.Outcome.calledOff(false));
        assertEquals("The trip was called off: you left.", Trips.whyCalledOff(true, true, "a", "b"));
    }

    @Test void drainingTakesOnlyTheMatchingEntriesInQueueOrderAndLetsGoOfEach() {
        Hears a1 = new Hears(), a2 = new Hears(), b = new Hears();
        List<Waiting> queue = new ArrayList<>(List.of(
                new Waiting("alex", new LandingTerminal(a1), WAITED), new Waiting("sam", new LandingTerminal(b), WAITED),
                new Waiting("alex", new LandingTerminal(a2), ArrivalWait.Wait.NEW), new Waiting("alex", null, WAITED)));
        List<String> released = new ArrayList<>();
        List<Runnable> told = LandingTerminal.drain(queue, w -> w.player.equals("alex"), w -> released.add(w.player + "@" + w.waited.ticks()),
                Waiting::landing, Waiting::waited, Landing.Outcome.REPLACED);
        // All three of alex's arrivals went and were let go, the one with no request too; sam's stays queued.
        assertEquals(List.of("alex@120", "alex@0", "alex@120"), released);
        assertEquals(List.of("sam"), queue.stream().map(Waiting::player).toList());
        // Nothing is told until the caller is done with the queue.
        assertTrue(a1.heard.isEmpty() && a2.heard.isEmpty() && b.heard.isEmpty());
        assertEquals(2, told.size(), "the entry with no request has none to tell");
        LandingTerminal.run(told);
        assertEquals(List.of(new Landing.Result(Landing.Outcome.REPLACED, WAITED)), a1.heard);
        assertEquals(List.of(new Landing.Result(Landing.Outcome.REPLACED, ArrivalWait.Wait.NEW)), a2.heard);
        assertTrue(b.heard.isEmpty());
    }

    @Test void aRequestToldFromAnEndedQueueCanAskAgainWithoutDisturbingTheWalk() {
        Hears again = new Hears();
        List<Waiting> queue = new ArrayList<>();
        // Its answer queues a new arrival for the same player, as a mod retrying a trip would.
        Landing retry = result -> queue.add(new Waiting("alex", new LandingTerminal(again), result.waited()));
        queue.add(new Waiting("alex", new LandingTerminal(retry), WAITED));
        queue.add(new Waiting("sam", new LandingTerminal(new Hears()), WAITED));
        List<Runnable> told = LandingTerminal.drain(queue, w -> w.player.equals("alex"), w -> {}, Waiting::landing, Waiting::waited, Landing.Outcome.CANCELLED);
        assertEquals(List.of("sam"), queue.stream().map(Waiting::player).toList());
        LandingTerminal.run(told);
        assertEquals(List.of("sam", "alex"), queue.stream().map(Waiting::player).toList());
        assertSame(WAITED, queue.get(1).waited, "the retry starts from the clock the cancelled try had");
    }

    @Test void everyOutcomeIsDistinctAndOnlyLandedLands() {
        for (Landing.Outcome outcome : Landing.Outcome.values()) {
            assertEquals(outcome == Landing.Outcome.LANDED, new Landing.Result(outcome, ArrivalWait.Wait.NEW).landed(), outcome.name());
        }
        assertEquals(11, Landing.Outcome.values().length,
                "success, veto, failed move, timeout, replaced, cancelled, called off, logout, unload, saved data failure, never queued");
    }
}
