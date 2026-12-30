package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.net.CubePayloads;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.LongPredicate;
import org.junit.jupiter.api.Test;

class FarUnansweredTest {
    private static final int WINDOW = 512;

    /** One window's worth: plans, asks, gets what comes and lets the rest go. */
    private static int round(LongArrayList plan, FarUnanswered unanswered, LongOpenHashSet here, LongPredicate comes) {
        LongArrayList keys = new LongArrayList();
        FarRequests.next(plan, 0, WINDOW, unanswered.share(here::contains, new LongOpenHashSet(), WINDOW / 2), keys);
        for (long key : keys) {
            if (comes.test(key)) {
                here.add(key);
                unanswered.answered(key);
            } else unanswered.missed(key);
        }
        return keys.size();
    }

    private static LongArrayList plan(int count) {
        LongArrayList plan = new LongArrayList();
        for (int i = 0; i < count; i++) plan.add(i);
        return plan;
    }

    @Test void columnsThatNeverComeDoNotKeepTheOnesBehindThemFromBeingAsked() {
        var plan = plan(5000);
        var here = new LongOpenHashSet();
        var unanswered = new FarUnanswered();
        for (int i = 0; i < 40; i++) round(plan, unanswered, here, key -> key >= 2000);
        assertEquals(3000, here.size());
    }

    /** All unanswered once; then the data comes for all but the first of the plan. */
    @Test void unansweredOnesTakeTurnsSoTheRecoveredBehindFailingOnesStillCome() {
        var plan = plan(2000);
        var here = new LongOpenHashSet();
        var unanswered = new FarUnanswered();
        for (long key : plan) unanswered.missed(key);
        for (int i = 0; i < 20; i++) assertTrue(round(plan, unanswered, here, key -> key >= 256) <= WINDOW / 2);
        assertEquals(2000 - 256, here.size());
    }

    @Test void theShareCountsWhatIsAlreadyAskedAndKeysNoLongerWantedTakeNoTurn() {
        var unanswered = new FarUnanswered();
        for (long key = 1; key <= 4; key++) unanswered.missed(key);
        var asked = new LongOpenHashSet(new long[] {1});
        LongPredicate held = unanswered.share(key -> false, asked, 2);
        assertFalse(held.test(2), "the longest untried of those not asked");
        assertTrue(held.test(3));
        assertFalse(held.test(9), "one never missed is free");
        unanswered.retain(key -> key != 2);
        assertFalse(unanswered.share(key -> false, asked, 2).test(3));
    }

    @Test void aRefusedColumnAndOneLetGoForTimeCountAsUnanswered() {
        var link = new FarRequestLink(() -> false, forget -> {});
        var requested = new Long2IntOpenHashMap();
        var missed = new LongArrayList();
        requested.put(1L, 0);
        requested.put(2L, 0);
        requested.put(3L, 500);
        link.refused(new CubePayloads.FarRefused(new long[] {3}, new long[0]));
        link.readRefusals(requested, new Long2IntOpenHashMap(), key -> false, missed::add);
        assertEquals(LongArrayList.of(3), missed);
        missed.clear();
        link.planned(requested, new Long2IntOpenHashMap(), key -> key == 2, key -> false, key -> false, 500, 200, key -> {}, missed::add);
        assertEquals(LongArrayList.of(1), missed, "the one no longer wanted is not");
    }
}
