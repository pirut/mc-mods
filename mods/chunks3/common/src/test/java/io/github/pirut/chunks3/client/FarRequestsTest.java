package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.LongPredicate;
import org.junit.jupiter.api.Test;

class FarRequestsTest {
    /**
     * A data server down over the nearest ground: more columns that never come than the window holds, ahead of
     * columns that do. Each round plans, asks, gets what comes and lets the rest go.
     */
    @Test void columnsThatNeverComeDoNotKeepTheOnesBehindThemFromBeingAsked() {
        int window = 512, failing = 2000, healthy = 3000;
        LongArrayList plan = new LongArrayList();
        for (int i = 0; i < failing + healthy; i++) plan.add(i);
        var here = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        var unanswered = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        int triedAgain = 0;
        for (int round = 0; round < 40; round++) {
            LongArrayList keys = new LongArrayList();
            var onItsWay = FarRequests.share(here::contains, unanswered::contains, 0, window / 2);
            FarRequests.next(plan, 0, window, onItsWay, keys);
            for (long key : keys) {
                if (key < failing) { if (!unanswered.add(key)) triedAgain++; }
                else here.add(key);
            }
        }
        assertEquals(healthy, here.size());
        assertTrue(triedAgain > 0, "the failing ones are still asked for");
    }

    @Test void theShareCountsWhatIsAlreadyAsked() {
        var test = FarRequests.share(key -> false, key -> true, 3, 4);
        assertFalse(test.test(1));
        assertTrue(test.test(2));
    }

    @Test void sortingAReusedPlanLeavesItsSpareCapacityAlone() {
        LongArrayList keys = new LongArrayList(100);
        for (int i = 56; i >= 0; i--) keys.add(i);
        keys.elements()[57] = -123;
        FarRequests.sortByRank(keys, key -> key / 7);
        for (int i = 0; i < 57; i++) assertEquals(i, keys.getLong(i));
        assertEquals(-123, keys.elements()[57]);
    }

    private static LongArrayList list(long... keys) { return LongArrayList.wrap(keys); }

    /** The plan's request picking as FarRenderer#request wires it, with {@code held} and {@code asked} for the renderer's maps. */
    private static LongPredicate wired(LongOpenHashSet held, LongOpenHashSet asked, FarDecodeQueue<String> decodes) {
        return FarRequests.onItsWay(held::contains, asked::contains, decodes);
    }

    @Test void aStandInWaitingDoesNotStopItsRealColumnBeingAskedFor() {
        FarDecodeQueue<String> decodes = new FarDecodeQueue<>();
        // After a zoom, the stand-ins of the crosshair's columns wait to be read; their real columns are wanted first.
        for (long key = 1; key <= 5; key++) decodes.offer(key, "stand-in", true);
        LongArrayList keys = new LongArrayList();
        int planned = FarRequests.next(list(1, 2, 3, 4, 5, 6), 0, 192, wired(new LongOpenHashSet(), new LongOpenHashSet(), decodes), keys);
        assertEquals(list(1, 2, 3, 4, 5, 6), keys);
        assertEquals(6, planned);
    }

    @Test void aRealColumnWaitingHeldOrAskedForIsNotAskedForAgain() {
        FarDecodeQueue<String> decodes = new FarDecodeQueue<>();
        decodes.offer(2, "column", false);
        decodes.offer(5, "stand-in", true);
        LongOpenHashSet held = new LongOpenHashSet(new long[] {3}), asked = new LongOpenHashSet(new long[] {4});
        LongArrayList keys = new LongArrayList();
        FarRequests.next(list(1, 2, 3, 4, 5, 6), 0, 192, wired(held, asked, decodes), keys);
        // The plan's order, with only the ones on their way left out.
        assertEquals(list(1, 5, 6), keys);
    }

    @Test void itStopsAtTheRoomLeftAndPicksUpWhereItStopped() {
        FarDecodeQueue<String> decodes = new FarDecodeQueue<>();
        decodes.offer(2, "column", false);
        LongArrayList plan = list(1, 2, 3, 4, 5), keys = new LongArrayList();
        LongPredicate onItsWay = wired(new LongOpenHashSet(), new LongOpenHashSet(), decodes);
        int planned = FarRequests.next(plan, 0, 2, onItsWay, keys);
        assertEquals(list(1, 3), keys);
        assertEquals(3, planned);
        keys.clear();
        FarRequests.next(plan, planned, 2, onItsWay, keys);
        assertEquals(list(4, 5), keys);
    }

    @Test void aKeyTwiceInThePlanIsAskedForOnceInABatch() {
        FarDecodeQueue<String> decodes = new FarDecodeQueue<>();
        LongArrayList keys = new LongArrayList();
        // Flying fast while zoomed: 3 is both what the view looks at and what the levels want ahead.
        int planned = FarRequests.next(list(3, 1, 3, 2, 1), 0, 192, wired(new LongOpenHashSet(), new LongOpenHashSet(), decodes), keys);
        assertEquals(list(3, 1, 2), keys);
        assertEquals(5, planned);
        // Nor again where a batch already holds it.
        FarRequests.next(list(2, 4), 0, 192, wired(new LongOpenHashSet(), new LongOpenHashSet(), decodes), keys);
        assertEquals(list(3, 1, 2, 4), keys);
    }

    @Test void planOrderingIsUnchanged() {
        // The zoomed view's columns first, in the order the view gave them; then the rest by priority, lowest first.
        LongArrayList plan = new LongArrayList(), zoom = list(42, 7, 19), missing = list(5, 3, 9, 1);
        FarRequests.order(plan, zoom, missing, key -> 100 - key * 10);
        assertEquals(list(42, 7, 19, 9, 5, 3, 1), plan);
        // A plan made again replaces the last.
        FarRequests.order(plan, new LongArrayList(), list(2, 1), key -> key);
        assertEquals(list(1, 2), plan);
    }

    @Test void aRequestWhoseColumnWaitsToBeReadIsKept() {
        assertTrue(FarRequests.letGo(true, false, false));
        assertTrue(FarRequests.letGo(false, true, false));
        assertFalse(FarRequests.letGo(false, false, false));
        // Its real column came; it is let go once read, not at a plan, so it keeps counting against the 192.
        assertFalse(FarRequests.letGo(true, true, true));
        assertFalse(FarRequests.letGo(false, true, true));
    }

    @Test void sortsByRankThenKeyWorkingEachRankOutOnce() {
        LongArrayList keys = new LongArrayList(new long[] {7, 3, 9, 1, 5, 3});
        int[] asked = {0};
        FarRequests.sortByRank(keys, key -> { asked[0]++; return key % 3; });
        assertEquals(new LongArrayList(new long[] {3, 3, 9, 1, 7, 5}), keys);
        assertEquals(6, asked[0]);
        java.util.Random random = new java.util.Random(4);
        LongArrayList many = new LongArrayList(), expected = new LongArrayList();
        for (int i = 0; i < 5000; i++) many.add(random.nextInt(100_000));
        expected.addAll(many);
        expected.sort((a, b) -> Long.compare(-a / 7, -b / 7) != 0 ? Long.compare(-a / 7, -b / 7) : Long.compare(a, b));
        FarRequests.sortByRank(many, key -> -key / 7);
        assertEquals(expected, many);
    }

    @Test void aNewPlanAsksAgainForItsHeadWithTheNewColumnsItPutsAheadBetween() {
        // 3, 5 and 9 are asked for and not back; 7 is held; the rest are new. Room for two new ones.
        LongOpenHashSet asked = new LongOpenHashSet(new long[] {3, 5, 9}), held = new LongOpenHashSet(new long[] {7});
        LongArrayList keys = new LongArrayList(), fresh = new LongArrayList();
        int planned = FarRequests.again(list(1, 3, 7, 2, 5, 4, 9, 6), 100, 2, asked::contains,
                wired(held, asked, new FarDecodeQueue<>()), keys, fresh);
        assertEquals(list(1, 3, 2, 5, 9), keys);
        assertEquals(list(1, 2), fresh);
        // Topping up goes on from the first new column left out.
        assertEquals(3, planned);
        asked.addAll(fresh);
        LongArrayList more = new LongArrayList();
        FarRequests.next(list(1, 3, 7, 2, 5, 4, 9, 6), planned, 10, wired(held, asked, new FarDecodeQueue<>()), more);
        assertEquals(list(4, 6), more);
    }

    @Test void aNewPlanWithNoRoomOnlyAsksAgainAndNeverPastTheMost() {
        LongOpenHashSet asked = new LongOpenHashSet(new long[] {3, 5, 9});
        LongArrayList keys = new LongArrayList(), fresh = new LongArrayList();
        int planned = FarRequests.again(list(1, 3, 5, 9), 2, 0, asked::contains, wired(new LongOpenHashSet(), asked, new FarDecodeQueue<>()), keys, fresh);
        assertEquals(list(3, 5), keys);
        assertTrue(fresh.isEmpty());
        assertEquals(0, planned);
    }
}
