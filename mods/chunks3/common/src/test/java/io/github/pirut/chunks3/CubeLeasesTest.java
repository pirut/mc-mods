package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;

/** Leases hold their cubes against unloading, ask for the missing ones and complete once all are in. */
class CubeLeasesTest {
    private static final long A = CubeKey.pack(0, 40, 0), B = CubeKey.pack(1, 40, 0), C = CubeKey.pack(0, 41, 7);

    @Test void heldUntilReleasedAndReadyOnceLoaded() {
        CubeLeases leases = new CubeLeases();
        LongOpenHashSet loaded = new LongOpenHashSet(new long[]{A});
        CubeLease lease = leases.add(new long[]{A, B}, loaded::contains);
        assertFalse(lease.ready().isDone(), "B is not loaded yet");
        // What the unloader asks: held cubes and their columns are kept, others are not.
        assertTrue(leases.holds(A) && leases.holds(B));
        assertFalse(leases.holds(C));
        assertTrue(leases.holdsColumn(CubeKey.column(1, 0)));
        assertFalse(leases.holdsColumn(CubeKey.column(0, 7)));

        LongArrayList asked = new LongArrayList();
        leases.tick(loaded::contains, asked::add);
        assertTrue(asked.contains(B) && !asked.contains(A), "only the missing cube is asked for, every tick until loaded");
        assertFalse(lease.ready().isDone());
        loaded.add(B);
        leases.tick(loaded::contains, asked::add);
        assertSame(lease, lease.ready().join());
        assertTrue(lease.isReady());
        // Ready, the cubes stay held: the unloader still keeps them.
        assertTrue(leases.holds(A) && leases.holds(B));

        lease.close();
        assertFalse(leases.holds(A) || leases.holds(B), "released");
        assertFalse(leases.holdsColumn(CubeKey.column(0, 0)));
        lease.close();
        assertTrue(leases.isEmpty());
    }

    @Test void overlappingLeasesCountTheirHolds() {
        CubeLeases leases = new CubeLeases();
        CubeLease first = leases.add(new long[]{A, B}, key -> true), second = leases.add(new long[]{B, C}, key -> true);
        assertTrue(first.isReady() && second.isReady(), "ready at once when everything is loaded");
        first.close();
        assertFalse(leases.holds(A));
        assertTrue(leases.holds(B), "still held by the second lease");
        second.close();
        assertFalse(leases.holds(B) || leases.holds(C));
    }

    @Test void releasedFromAnotherThreadOnTheNextTick() throws Exception {
        CubeLeases leases = new CubeLeases();
        CubeLease lease = leases.add(new long[]{A}, key -> true);
        Thread other = new Thread(lease::close);
        other.start();
        other.join();
        assertTrue(leases.holds(A), "applied on the owner's next tick");
        leases.tick(key -> true, key -> {});
        assertFalse(leases.holds(A));
    }

    @Test void stoppingFailsWaitingLeases() {
        CubeLeases leases = new CubeLeases();
        CubeLease waiting = leases.add(new long[]{A, B}, key -> false), ready = leases.add(new long[]{C}, key -> true);
        leases.failWaiting(new CancellationException("stopping"));
        assertThrows(CancellationException.class, () -> waiting.ready().join());
        assertTrue(ready.isReady(), "a ready lease is left as it is");
        assertTrue(leases.holds(A), "holds stay until released or the world closes");
        assertTrue(waiting.ready().isCompletedExceptionally());
    }

    @Test void aLeaseReleasedByAnotherLeasesCallbackNeverCompletes() {
        CubeLeases leases = new CubeLeases();
        LongOpenHashSet loaded = new LongOpenHashSet();
        CubeLease first = leases.add(new long[]{A}, loaded::contains), second = leases.add(new long[]{B}, loaded::contains);
        // Whichever completes first releases the other.
        first.ready().thenRun(second::close);
        second.ready().thenRun(first::close);
        loaded.add(A);
        loaded.add(B);
        leases.tick(loaded::contains, key -> {});
        boolean firstOk = first.isReady(), secondOk = second.isReady();
        assertTrue(firstOk != secondOk, "exactly one completes; the released one must not: " + firstOk + ", " + secondOk);
        CubeLease released = firstOk ? second : first;
        assertThrows(CancellationException.class, () -> released.ready().join());
        assertFalse(leases.holds(released == first ? A : B));
    }

    @Test void releasedBeforeReadyIsCancelled() {
        CubeLeases leases = new CubeLeases();
        CubeLease lease = leases.add(new long[]{A}, key -> false);
        lease.close();
        assertTrue(lease.ready().isDone(), "its future settles rather than hanging");
        assertThrows(CancellationException.class, () -> lease.ready().join());
        // And stopping later has nothing left to fail.
        leases.failWaiting(new CancellationException("stopping"));
        assertTrue(leases.isEmpty());
    }

    /** A release from another thread after the tick took the release queue still wins over readiness (S8). */
    @Test void aLateReleaseFromAnotherThreadWinsOverReadiness() {
        CubeLeases leases = new CubeLeases();
        CubeLease lease = leases.add(new long[]{A}, key -> false);
        boolean[] closed = {false};
        // The tick has drained the release queue; while it checks the cubes, another thread releases the lease.
        leases.tick(key -> {
            if (!closed[0]) {
                closed[0] = true;
                Thread other = new Thread(lease::close);
                other.start();
                try { other.join(); } catch (InterruptedException e) { throw new AssertionError(e); }
            }
            return true;
        }, key -> {});
        assertThrows(CancellationException.class, () -> lease.ready().join(), "released, never ready");
        assertFalse(lease.isReady());
    }
}
