package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class FarPlanSnapshotTest {
    @Test void movingPlanKeepsTheUnionOfCurrentAndLeadAndAgesOnlyDepartures() {
        int bx = -17, bz = 65, finest = 5, hole = 3, outer = 6;
        int[] lead = {8192, 512};
        LongOpenHashSet expected = new LongOpenHashSet();
        Far.around(bx, bz, finest, hole, outer, expected::add);
        Far.around(lead[0], lead[1], finest, hole, outer, expected::add);
        long retained = expected.iterator().nextLong();
        long departed = Far.key(finest, 9000, 9000);
        LongOpenHashSet previous = new LongOpenHashSet(new long[]{retained, departed});
        var work = new FarRenderer.PlanSnapshot(bx, bz, lead, finest, hole, outer, 0, 1, null,
                Vec3.ZERO, 0, 0, null, new Long2ObjectOpenHashMap<>(), new LongOpenHashSet(),
                new LongOpenHashSet(), new LongOpenHashSet(), previous, false, new Long2IntOpenHashMap(),
                20, new FarRenderer.PlanResult());
        var result = work.compute().out();
        assertEquals(expected, result.wanted);
        assertEquals(expected, new LongOpenHashSet(result.plan));
        assertEquals(expected.size(), result.plan.size());
        assertArrayEquals(new long[]{departed}, result.departed.toLongArray());
        assertTrue(previous.contains(retained));
    }

    @Test void aFailedPlanReportsItsCauseOnceAndYieldsNoResult() {
        var failures = new ArrayList<Throwable>();
        var boom = new IllegalStateException("boom");
        var failed = CompletableFuture.<String>supplyAsync(() -> { throw boom; });
        assertNull(FarRenderer.finished(failed, failures::add));
        var cancelled = new CompletableFuture<String>();
        cancelled.cancel(false);
        assertNull(FarRenderer.finished(cancelled, failures::add));
        assertEquals("plan", FarRenderer.finished(CompletableFuture.completedFuture("plan"), failures::add));
        assertEquals(2, failures.size());
        assertSame(boom, failures.get(0));
    }

    @Test void aWholeBatchReplacesWhatAFailedPlanLeftHalfApplied() {
        var columns = new Long2ObjectOpenHashMap<String>();
        var meshed = new LongOpenHashSet();
        // Left behind part way: a column since evicted, and one meshed that no longer is.
        columns.put(1L, "evicted");
        columns.put(2L, "held");
        meshed.add(1L);
        meshed.add(2L);
        var whole = new FarPlanColumns<String>();
        whole.whole();
        whole.set(2, "held", false);
        whole.set(3, "new", true);
        whole.apply(columns, meshed);
        assertFalse(columns.containsKey(1L));
        assertEquals("held", columns.get(2L));
        assertEquals("new", columns.get(3L));
        assertEquals(new LongOpenHashSet(new long[]{3}), meshed);
    }

    @Test void batchedChangesMatchTheLatestHeldAndMeshedState() {
        var columns = new Long2ObjectOpenHashMap<String>();
        var meshed = new LongOpenHashSet();
        var first = new FarPlanColumns<String>();
        first.set(1, "stand-in", true);
        first.set(2, "old", true);
        first.apply(columns, meshed);
        var next = new FarPlanColumns<String>();
        next.set(1, "real", false);
        next.set(1, "real", true);
        next.set(2, null, false);
        next.set(3, "pending", false);
        assertEquals("stand-in", columns.get(1L));
        next.apply(columns, meshed);
        assertEquals("real", columns.get(1L));
        assertFalse(columns.containsKey(2L));
        assertEquals("pending", columns.get(3L));
        assertEquals(new LongOpenHashSet(new long[]{1}), meshed);
    }

    @Test void changesRetainExactBranchesAcrossNegativeTopBoundaries() {
        long keep = Far.key(1, 0, 0);
        var before = new LongOpenHashSet(new long[]{keep, Far.key(1, -1, 1), Far.key(2, -2, 0)});
        var after = new LongOpenHashSet(new long[]{keep, Far.key(1, 128, 3)});
        var roots = new LongOpenHashSet();
        FarRenderer.changedRoots(before, after, roots);
        FarRenderer.changedRoots(after, before, roots);
        assertEquals(new LongOpenHashSet(new long[]{Far.key(1, -1, 1), Far.key(2, -2, 0), Far.key(1, 128, 3)}), roots);
    }
    @Test void ordinaryRingCannotHideAChangedZoomDescendant() {
        long ordinary = Far.key(2, 0, 0), zoom = Far.key(1, 0, 0);
        var changes = new FarRenderer.ZoomWalkChanges(new LongOpenHashSet(new long[]{ordinary, zoom}), new LongOpenHashSet(), 0, 0, 1, 4, 8);
        assertEquals(new LongOpenHashSet(new long[]{zoom}), changes.roots(0, 0, 1, 4, 8));
        assertEquals(new LongOpenHashSet(new long[]{ordinary}), changes.roots(1600, 0, 1, 4, 8));
    }

    @Test void workerGroupsSiblingSplitsUnderTheirNearestMeshedAncestor() {
        long parent = Far.key(2, -4, 0), first = Far.key(1, -8, 0), second = Far.key(1, -7, 0);
        long outside = Far.key(1, 80, 1);
        var changed = new LongOpenHashSet(new long[]{first, second, outside});
        var meshed = new LongOpenHashSet(new long[]{parent, Far.key(3, -2, 0)});
        var plan = new FarRenderer.ZoomWalkChanges(changed, meshed, 0, 0, 1, 1, 8);
        assertEquals(new LongOpenHashSet(new long[]{parent, outside}), plan.roots(0, 0, 1, 1, 8));
        // A new mesh in a changed child after the snapshot is covered by the saved parent.
        meshed.add(second);
        assertEquals(new LongOpenHashSet(new long[]{parent, outside}), plan.roots(999, 0, 1, 1, 8));
    }

    @Test void changedAncestorCoversNestedSplitsOnEitherSideOfZero() {
        long ancestor = Far.key(4, -1, 0), outside = Far.key(1, 0, 0);
        var roots = new LongOpenHashSet(new long[]{Far.key(2, -1, 0), outside, ancestor, Far.key(1, -2, 0)});
        FarRenderer.dropCoveredRoots(roots);
        assertEquals(new LongOpenHashSet(new long[]{ancestor, outside}), roots);
    }
}
