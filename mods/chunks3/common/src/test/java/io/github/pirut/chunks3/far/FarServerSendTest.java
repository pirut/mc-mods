package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import io.github.pirut.chunks3.net.CubePayloads;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a far server sends to whom and in what order, through a player's own requests, cancels, turns and leaving. */
class FarServerSendTest {
    /** Land that can be held up while it is made, made to fail, and changed. */
    private static final class Land extends SurfacePacketFixtures.Country {
        volatile CountDownLatch hold;
        volatile int raised;
        final AtomicInteger failures = new AtomicInteger(), started = new AtomicInteger();
        Land() { super(0); }
        @Override protected void ground(int x, int z, int[] out) {
            super.ground(x, z, out);
            out[0] += raised;
        }
        @Override public boolean farPreviews(int level) { return true; }
        @Override public void farColumnCompact(int level, int columnX, int columnZ, FarColumn out) {
            started.incrementAndGet();
            CountDownLatch now = hold;
            if (now != null) try { now.await(60, TimeUnit.SECONDS); } catch (InterruptedException closing) { Thread.currentThread().interrupt(); }
            if (failures.getAndUpdate(left -> Math.max(0, left - 1)) > 0) throw new IllegalStateException("made to fail");
            super.farColumnCompact(level, columnX, columnZ, out);
        }
    }

    private final Land land = new Land();
    private CubeStorage storage;
    private FarServer server;

    @BeforeEach void open(@TempDir Path world) throws Exception {
        var biomes = SurfacePacketFixtures.biomes();
        storage = new CubeStorage(world.resolve("cubes"));
        server = new FarServer(land, storage, new CubeCodec(biomes), biomes);
        server.settle();
    }

    @AfterEach void close() throws Exception {
        if (land.hold != null) land.hold.countDown();
        server.close();
        storage.close();
    }

    private static long key(int i) { return Far.key(5, i % 64 - 32, i / 64 - 32); }
    private static long[] keys(int from, int to) {
        long[] out = new long[to - from];
        for (int i = from; i < to; i++) out[i - from] = key(i);
        return out;
    }
    private static List<Long> list(long... keys) { return Arrays.stream(keys).boxed().toList(); }
    private void ask(FakeViewer viewer, long[] keys) {
        for (int from = 0; from < keys.length; from += 512) server.request(viewer, Arrays.copyOfRange(keys, from, Math.min(keys.length, from + 512)));
    }
    private void planAgain(FakeViewer viewer) { server.request(viewer, new long[0]); }
    private void made() throws InterruptedException { FakeViewer.settle(server); }

    /** A tick for these players, and what the first was sent in it. */
    private List<CustomPacketPayload> tick(FakeViewer... viewers) {
        server.tick(List.of(viewers));
        return viewers[0].take();
    }
    private static List<Long> columns(List<CustomPacketPayload> packets) {
        List<Long> out = new ArrayList<>();
        for (var packet : packets) if (packet instanceof CubePayloads.FarColumnData column && !column.preview()) out.add(column.key());
        return out;
    }
    private static List<CubePayloads.FarRefused> refusals(List<CustomPacketPayload> packets) {
        return packets.stream().filter(CubePayloads.FarRefused.class::isInstance).map(CubePayloads.FarRefused.class::cast).toList();
    }
    private int spareJobs() { return ((AtomicInteger) FakeViewer.get(FarServer.class, "spareJobs", server)).get(); }

    @Test void whatIsLookedAtNowGoesBeforeWhatWasFinishedForTheViewBefore() throws Exception {
        for (int round = 0; round < 2; round++) {
            // The second time everything is at hand at once, and the order is the same.
            FakeViewer viewer = FakeViewer.at(0, 0, true);
            viewer.writable(false);
            ask(viewer, keys(0, 8));
            made();
            assertEquals(List.of(), columns(tick(viewer)), "the connection is full");
            planAgain(viewer);
            ask(viewer, new long[] {key(20), key(21), key(6), key(22)});
            ask(viewer, new long[] {key(23)});
            made();
            viewer.writable(true);
            assertEquals(list(key(20), key(21), key(6), key(22), key(23), key(0), key(1), key(2), key(3), key(4), key(5), key(7)), columns(tick(viewer)));
            assertEquals(0, server.waiting(viewer.getUUID()));
        }
    }

    @Test void aClientThatNeverSpeaksOfPlansGetsTheOrderItAskedInAndNoNewPackets() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        viewer.knowsRefusals(false);
        ask(viewer, keys(0, 40));
        ask(viewer, keys(0, 40));
        made();
        assertEquals(list(keys(0, 40)), columns(tick(viewer)));
        server.requestPreviews(viewer, keys(0, 1));
        assertEquals(List.of(), tick(viewer), "a stand-in refused, which it cannot be told");
    }

    @Test void aCancelThatRacesTheColumnBeingFinished() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        // Made, and the server's tick has not taken it in yet.
        ask(viewer, keys(0, 2));
        made();
        server.forget(viewer, keys(0, 1));
        assertEquals(list(key(1)), columns(tick(viewer)));
        // Finished and waiting for the connection.
        viewer.writable(false);
        ask(viewer, keys(2, 4));
        made();
        tick(viewer);
        server.forget(viewer, keys(2, 3));
        viewer.writable(true);
        assertEquals(list(key(3)), columns(tick(viewer)));
        // Sent already: nothing is left to cancel, and it can be asked for again.
        server.forget(viewer, keys(3, 4));
        ask(viewer, new long[] {key(3), key(0), key(2)});
        made();
        assertEquals(list(key(3), key(0), key(2)), columns(tick(viewer)));
        assertEquals(0, server.waiting(viewer.getUUID()));
    }

    @Test void aColumnLetGoAndAskedForAgainWhileItIsMadeComesOnce() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        land.hold = new CountDownLatch(1);
        ask(viewer, keys(0, 1));
        while (land.started.get() == 0) Thread.sleep(1);
        server.forget(viewer, keys(0, 1));
        assertEquals(0, server.waiting(viewer.getUUID()));
        ask(viewer, keys(0, 1));
        land.hold.countDown();
        made();
        List<Long> sent = new ArrayList<>(columns(tick(viewer)));
        sent.addAll(columns(tick(viewer)));
        assertEquals(list(key(0)), sent);
    }

    @Test void oneOfTwoPlayersLettingGoOrFailingLeavesTheOthersColumnAlone() throws Exception {
        FakeViewer first = FakeViewer.at(0, 0, true), second = FakeViewer.at(0, 0, true);
        land.hold = new CountDownLatch(1);
        ask(first, keys(0, 30));
        ask(second, keys(0, 30));
        while (land.started.get() == 0) Thread.sleep(1);
        server.forget(first, keys(0, 30));
        land.hold.countDown();
        made();
        assertEquals(List.of(), columns(tick(first, second)));
        assertEquals(list(keys(0, 30)), columns(second.take()));
        assertEquals(0, spareJobs());
        // One player's make of a column fails; the other has its own.
        land.hold = null;
        land.failures.set(1);
        ask(first, keys(40, 41));
        ask(second, keys(40, 41));
        made();
        server.tick(List.of(first, second));
        assertEquals(1, columns(first.take()).size() + columns(second.take()).size(), "one failed, and the other came all the same");
        assertEquals(0, server.waiting(first.getUUID()) + server.waiting(second.getUUID()));
    }

    @Test void leavingInTheMiddleFreesTheWorkersForWhoStays() throws Exception {
        FakeViewer leaves = FakeViewer.at(0, 0, true), stays = FakeViewer.at(0, 0, true);
        land.hold = new CountDownLatch(1);
        ask(leaves, keys(0, 2000));
        server.forget(leaves, keys(1000, 1500));
        ask(stays, keys(3000, 3010));
        server.tick(List.of(stays));
        // Said by a connection already gone: nothing to do, and no session is started for it.
        server.forget(leaves, keys(0, 10));
        assertEquals(0, server.waiting(leaves.getUUID()));
        land.hold.countDown();
        made();
        assertTrue(land.started.get() < 200, "the columns of who left are not made: " + land.started.get());
        assertEquals(list(keys(3000, 3010)), columns(tick(stays)));
        assertEquals(List.of(), columns(leaves.take()));
        assertEquals(0, spareJobs());
    }

    @Test void aFullQueueMakesRoomForANewPlanAndSaysWhatItLetGo() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        viewer.writable(false);
        ask(viewer, keys(0, FarServer.QUEUED));
        ask(viewer, new long[] {Far.key(6, 1, 1)});
        assertEquals(FarServer.QUEUED, server.waiting(viewer.getUUID()));
        planAgain(viewer);
        ask(viewer, new long[] {Far.key(6, 2, 2), Far.key(6, 3, 3)});
        assertEquals(FarServer.QUEUED, server.waiting(viewer.getUUID()));
        made();
        viewer.writable(true);
        var packets = tick(viewer);
        var told = refusals(packets);
        assertEquals(1, told.size(), "one packet a tick");
        assertEquals(list(Far.key(6, 1, 1), key(FarServer.QUEUED - 1), key(FarServer.QUEUED - 2)), list(told.get(0).keys()),
                "the one over the limit in its own plan, then the old plan's last");
        assertEquals(list(Far.key(6, 2, 2), Far.key(6, 3, 3), key(0)), columns(packets).subList(0, 3));
        assertEquals(List.of(), refusals(tick(viewer)));
        // There is room now for one refused before.
        viewer.writable(false);
        planAgain(viewer);
        ask(viewer, new long[] {Far.key(6, 1, 1)});
        made();
        tick(viewer);
        viewer.writable(true);
        assertEquals(Far.key(6, 1, 1), columns(tick(viewer)).get(0));
    }

    @Test void aHostileClientCannotPileUpWork() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        land.hold = new CountDownLatch(1);
        long[] some = keys(0, 512);
        for (int i = 0; i < 2000; i++) {
            server.request(viewer, some);
            server.forget(viewer, some);
        }
        int jobs = FakeViewer.pools(server).get(0).getQueue().size() + FakeViewer.pools(server).get(0).getActiveCount();
        assertTrue(jobs <= 512 + FarServer.MOST_WORKERS, jobs + " jobs for 512 columns");
        // The keys it may send are used up: what it asks for is refused, until time has passed.
        assertEquals(0, server.waiting(viewer.getUUID()));
        var told = refusals(tick(viewer));
        assertEquals(1, told.size());
        assertEquals(512, told.get(0).keys().length);
        server.request(viewer, some);
        assertEquals(512, server.waiting(viewer.getUUID()), "a tick lets it ask again");
        // Nonsense: levels there are not, places out of reach.
        server.forget(viewer, new long[] {FarSchedule.NONE, 15L << 60, Long.MAX_VALUE, Far.key(1, 1 << 28, 0)});
        server.request(viewer, new long[] {FarSchedule.NONE, 15L << 60, Far.key(1, 1 << 28, 0)});
        assertEquals(512, server.waiting(viewer.getUUID()));
        land.hold.countDown();
        made();
        List<Long> sent = new ArrayList<>();
        while (server.waiting(viewer.getUUID()) > 0) sent.addAll(columns(tick(viewer)));
        assertEquals(list(some), sent);
        assertEquals(0, spareJobs());
    }

    @Test void anEditShowsWhileAViewIsBeingSentAndTheViewKeepsMostOfTheTick() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        long[] seen = new long[64];
        for (int i = 0; i < 64; i++) seen[i] = Far.key(4, i % 8, i / 8);
        ask(viewer, seen);
        made();
        while (server.waiting(viewer.getUUID()) > 0) tick(viewer);
        viewer.take();
        // Thousands of columns to send, and then everything seen is built on.
        viewer.writable(false);
        ask(viewer, keys(0, 3000));
        made();
        land.raised = 64;
        for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) server.edited(x * 16, z * 16);
        tick(viewer);
        made();
        viewer.writable(true);
        var packets = tick(viewer);
        var edited = new java.util.HashSet<Long>();
        int editBytes = 0, viewBytes = 0;
        boolean viewBegun = false;
        for (var packet : packets) if (packet instanceof CubePayloads.FarColumnData column) {
            if (Far.level(column.key()) == 4) {
                assertFalse(viewBegun, "edits first");
                assertTrue(edited.add(column.key()));
                editBytes += column.size();
            } else {
                viewBegun = true;
                viewBytes += column.size();
            }
        }
        assertFalse(edited.isEmpty(), "an edit goes in the first tick");
        assertTrue(edited.size() < 64 && editBytes <= 256 * 1024 / 8 + 64 * 1024, edited.size() + " edits took " + editBytes);
        assertTrue(viewBytes > 128 * 1024, "the view had " + viewBytes);
        for (int i = 0; i < 64 && edited.size() < 64; i++) for (long key : columns(tick(viewer))) if (Far.level(key) == 4) assertTrue(edited.add(key), "once");
        assertEquals(64, edited.size(), "every edit goes");
        assertTrue(server.waiting(viewer.getUUID()) > 0, "before the view is all there");
    }

    @Test void aColumnEditedBeforeItWasSentGoesOnceAsItIsNow() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        long key = Far.key(4, 0, 0);
        viewer.writable(false);
        ask(viewer, new long[] {key});
        made();
        tick(viewer);
        byte[] before = FarServer.stored(server.wire(server.cache.get(key)));
        land.raised = 200;
        server.edited(3, 3);
        tick(viewer);
        made();
        viewer.writable(true);
        var sent = tick(viewer).stream().filter(CubePayloads.FarColumnData.class::isInstance).map(CubePayloads.FarColumnData.class::cast).toList();
        assertEquals(1, sent.size());
        assertFalse(Arrays.equals(before, FarServer.stored(sent.get(0))), "not as it was");
        assertArrayEquals(FarServer.stored(server.make(key, false, true).wire(SurfacePacketFixtures.biomes().asHolderIdMap())), FarServer.stored(sent.get(0)));
        assertEquals(List.of(), columns(tick(viewer)));
    }

    @Test void aStandInThatWillNotComeIsSaidAndOneLetGoIsNotSent() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        ask(viewer, keys(0, 1));
        made();
        tick(viewer);
        server.requestPreviews(viewer, keys(0, 3));
        server.forget(viewer, keys(2, 3));
        made();
        var packets = tick(viewer);
        assertEquals(list(key(0)), list(refusals(packets).get(0).standIns()));
        assertEquals(0, refusals(packets).get(0).keys().length);
        assertEquals(list(key(1)), packets.stream().filter(CubePayloads.FarColumnData.class::isInstance).map(p -> ((CubePayloads.FarColumnData) p).key()).toList());
    }

    private static List<CubePayloads.FarColumnData> land(List<CustomPacketPayload> packets) {
        return packets.stream().filter(CubePayloads.FarColumnData.class::isInstance).map(CubePayloads.FarColumnData.class::cast).toList();
    }

    @Test void aRealColumnAtHandGoesInItsStandInsPlaceAndOnlyOnce() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        viewer.writable(false);
        server.requestPreviews(viewer, keys(0, 2));
        made();
        tick(viewer);
        ask(viewer, keys(0, 1));
        made();
        tick(viewer);
        viewer.writable(true);
        var sent = land(tick(viewer));
        assertEquals(List.of(key(0), key(1)), sent.stream().map(CubePayloads.FarColumnData::key).toList());
        assertFalse(sent.get(0).preview());
        assertTrue(sent.get(1).preview());
        assertEquals(0, server.waiting(viewer.getUUID()));
        assertEquals(List.of(), land(tick(viewer)));
    }

    @Test void standInsBehindThePlayerDoNotHoldUpTheViewAndStillCome() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        viewer.look(0, 1);
        viewer.writable(false);
        long[] behind = new long[143], ahead = new long[33], real = new long[400];
        for (int i = 0; i < behind.length; i++) behind[i] = Far.key(5, i % 13 - 6, -20 + i / 13);
        for (int i = 0; i < ahead.length; i++) ahead[i] = Far.key(5, i % 3 - 1, 10 + i / 3);
        for (int i = 0; i < real.length; i++) real[i] = Far.key(4, i % 20 - 10, i / 20);
        // Asked for first, and still not sent first.
        server.requestPreviews(viewer, behind);
        server.requestPreviews(viewer, ahead);
        ask(viewer, real);
        made();
        tick(viewer);
        made();
        viewer.writable(true);
        var first = land(tick(viewer));
        assertEquals(list(ahead), first.subList(0, ahead.length).stream().map(CubePayloads.FarColumnData::key).toList(), "those in view first");
        int at = ahead.length, bytes = 0, largest = 0;
        for (; first.get(at).preview(); at++) {
            assertEquals(behind[at - ahead.length], first.get(at).key(), "in the order asked for");
            bytes += first.get(at).size();
            largest = Math.max(largest, first.get(at).size());
        }
        assertTrue(bytes > 0 && bytes < 256 * 1024 / 8 + largest, "a share for those behind: " + bytes);
        for (; at < first.size(); at++) assertFalse(first.get(at).preview(), "then the view");
        var standIns = new java.util.HashSet<Long>();
        for (var column : first) if (column.preview()) standIns.add(column.key());
        for (int i = 0; i < 40; i++) for (var column : land(tick(viewer))) if (column.preview()) assertTrue(standIns.add(column.key()), "once");
        assertEquals(behind.length + ahead.length, standIns.size(), "every one comes");
        assertEquals(0, server.waiting(viewer.getUUID()));
    }

    @Test void whatWasFinishedForAPlaceLeftBehindIsNotSent() throws Exception {
        FakeViewer viewer = FakeViewer.at(0, 0, true);
        viewer.writable(false);
        ask(viewer, keys(0, 10));
        made();
        tick(viewer);
        viewer.move(4_000_000, 0);
        viewer.writable(true);
        assertEquals(List.of(), columns(tick(viewer)));
        assertEquals(list(keys(0, 10)), list(refusals(tick(viewer)).get(0).keys()));
        assertEquals(0, server.waiting(viewer.getUUID()));
    }
}
