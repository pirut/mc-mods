package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.net.CubePayloads;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Stale far columns are never sent, and remakes go through one queue a few at a time, one make per column at once. */
class FarRevisionsTest {
    private static CubePayloads.FarColumnData column(long key) {
        return new CubePayloads.FarColumnData(key, 0, List.of(), new short[256]);
    }

    @Test void invalidatingRaisesTheRevisionPastEveryOneHandedOut() {
        FarRevisions revisions = new FarRevisions();
        long key = Far.key(1, 3, 4), other = Far.key(1, 3, 5);
        long before = revisions.get(key);
        assertTrue(revisions.current(key, before));
        revisions.bump(other);
        assertTrue(revisions.current(key, before), "another column's invalidation leaves this one current");
        revisions.bump(key);
        assertFalse(revisions.current(key, before));
    }

    @Test void boundingTheTableNeverMakesAStaleColumnLookCurrent() {
        FarRevisions revisions = new FarRevisions();
        long key = Far.key(2, 0, 0);
        long made = revisions.get(key);
        revisions.bump(key);
        for (int i = 0; i <= FarRevisions.MOST; i++) revisions.bump(Far.key(1, i, 7));
        assertFalse(revisions.current(key, made), "made before its invalidation, still stale after the table was emptied");
        assertTrue(revisions.size() <= FarRevisions.MOST);
    }

    @Test void aColumnInvalidatedWhileItWaitsIsNeverSent() {
        FarRevisions revisions = new FarRevisions();
        FarOutgoing outgoing = new FarOutgoing();
        long a = Far.key(1, 0, 0), b = Far.key(1, 1, 0);
        CubePayloads.FarColumnData first = column(a), second = column(b);
        outgoing.add(first, revisions.get(a));
        outgoing.add(second, revisions.get(b));
        // Edited after it was queued and before its turn to be sent.
        revisions.bump(a);
        LongArrayList stale = new LongArrayList();
        assertSame(second, outgoing.poll(revisions, stale::add), "the stale one is skipped, the current one goes");
        assertEquals(LongArrayList.of(a), stale, "and the stale one is reported, so it is asked for again");
        assertNull(outgoing.poll(revisions, stale::add));
        assertEquals(1, outgoing.dropped());
    }

    @Test void remakesAreQueuedOnceAndHandedOutWithinTheBudget() {
        FarRemakes remakes = new FarRemakes(8);
        for (int i = 0; i < 20; i++) remakes.request(Far.key(1, i, 0));
        for (int i = 0; i < 20; i++) assertFalse(remakes.request(Far.key(1, i, 0)), "each column waits once");
        LongArrayList first = remakes.take();
        assertEquals(8, first.size(), "at most the budget a tick");
        assertEquals(Far.key(1, 0, 0), first.getLong(0), "oldest first");
        assertEquals(12, remakes.waiting());
    }

    @Test void aColumnIsMadeOneAtATime() {
        FarRemakes remakes = new FarRemakes(8);
        long key = Far.key(3, 1, 1);
        remakes.request(key);
        assertEquals(LongArrayList.of(key), remakes.take());
        assertFalse(remakes.request(key), "asked again while being made: noted, not queued beside it");
        assertTrue(remakes.take().isEmpty());
        remakes.done(key);
        assertEquals(LongArrayList.of(key), remakes.take(), "queued again once its make is done");
        remakes.done(key);
        assertTrue(remakes.take().isEmpty());
    }

    @Test void keptColumnsCarryTheFarMode() {
        io.github.pirut.chunks3.gen.CubeGenerator on = generator("far-features-1"), off = generator("");
        assertFalse(FarServer.storeStamp("1", "abc", on, "b").equals(FarServer.storeStamp("1", "abc", off, "b")));
        assertEquals("1|abc|test|b", FarServer.storeStamp("1", "abc", off, "b"), "with no far mode the stamp is as it always was");
    }

    private static io.github.pirut.chunks3.gen.CubeGenerator generator(String mode) {
        return new io.github.pirut.chunks3.gen.CubeGenerator() {
            @Override public String id() { return "test"; }
            @Override public net.minecraft.world.level.chunk.LevelChunkSection generate(int x, int y, int z) { return null; }
            @Override public int surfaceY(int x, int z) { return 0; }
            @Override public void farColumn(int level, int x, int z, io.github.pirut.chunks3.gen.FarColumn out) {}
            @Override public int seaLevel() { return 0; }
            @Override public String farFingerprint() { return mode; }
        };
    }
}
