package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.zoom.ZoomRay;
import io.github.pirut.chunks3.zoom.ZoomTileAssembler;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import io.github.pirut.chunks3.zoom.ZoomWire;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ZoomServer}: old-client compatibility, unsupported generator fallback, live-edit revision
 * invalidation + real async edit-during-generation ordering, cancelled-job slot accounting until worker exit,
 * world-wide ray admission cap + exception recovery + reconnect session isolation, strict zero-overshoot wire pacing
 * for plans and framed tiles (including nearWaiting), STATUS_TALL single-send caching, ZoomRetry recovery, bounded
 * tileRevisions pruning, churn quota, and clean teardown.
 */
class ZoomServerTest {
    private static final class FakePlayer implements ZoomServer.PlayerHandle {
        final UUID id;
        boolean alive = true;
        boolean inDimension = true;
        boolean supportsZoom = true;
        double eyeX = 0, eyeY = 164, eyeZ = 0;
        double lookX = 1.0 / Math.hypot(1.0, -0.1), lookY = -0.1 / Math.hypot(1.0, -0.1), lookZ = 0;
        double speed = 0;
        final List<CustomPacketPayload> sent = new ArrayList<>();

        FakePlayer() { this(UUID.randomUUID()); }
        FakePlayer(UUID id) { this.id = id; }

        @Override public UUID id() { return id; }
        @Override public boolean alive() { return alive; }
        @Override public boolean inDimension() { return inDimension; }
        @Override public double eyeX() { return eyeX; }
        @Override public double eyeY() { return eyeY; }
        @Override public double eyeZ() { return eyeZ; }
        @Override public double lookX() { return lookX; }
        @Override public double lookY() { return lookY; }
        @Override public double lookZ() { return lookZ; }
        @Override public double speedBlocksPerTick() { return speed; }
        @Override public boolean canSend(CustomPacketPayload.Type<?> type) { return supportsZoom; }
        @Override public void send(CustomPacketPayload payload) { sent.add(payload); }

        List<CubePayloads.ZoomCaps> caps() {
            return sent.stream().filter(CubePayloads.ZoomCaps.class::isInstance).map(CubePayloads.ZoomCaps.class::cast).toList();
        }
        List<CubePayloads.ZoomPlan> plans() {
            return sent.stream().filter(CubePayloads.ZoomPlan.class::isInstance).map(CubePayloads.ZoomPlan.class::cast).toList();
        }
        List<CubePayloads.ZoomTile> tiles() {
            return sent.stream().filter(CubePayloads.ZoomTile.class::isInstance).map(CubePayloads.ZoomTile.class::cast).toList();
        }
    }

    private record PendingSnap(int cx, int cz, long startRevision, BooleanSupplier cancelled, LongSupplier revOnServer,
                               Consumer<ZoomSource.LiveCopyTask> copyScheduler, CompletableFuture<ZoomSource.SnapshotResult> future) {}

    private static final class FakeBackend implements ZoomServer.Backend {
        boolean offThread = true;
        boolean manualSnapshots = false;
        boolean returnTall = false;
        int tileBodyBytes = 12_000;
        double minNearReach = 0.0;
        ZoomRay.SurfaceLookup surface = (x, z) -> 64;
        final AtomicInteger snapshotCalls = new AtomicInteger();
        final List<PendingSnap> pending = new ArrayList<>();

        @Override public boolean offThreadSupported() { return offThread; }
        @Override public double mercatorMetresPerBlock() { return 0; }
        @Override public int seaLevel() { return 64; }
        @Override public double minNearReachBlocks() { return minNearReach; }
        @Override public ZoomRay.SurfaceLookup surfaceLookup() { return surface; }

        @Override public CompletableFuture<ZoomSource.SnapshotResult> snapshot(int cx, int cz, int cap, long startRevision,
                BooleanSupplier cancelled, LongSupplier revisionOnServer, Consumer<ZoomSource.LiveCopyTask> copyScheduler) {
            snapshotCalls.incrementAndGet();
            CompletableFuture<ZoomSource.SnapshotResult> f = new CompletableFuture<>();
            PendingSnap snap = new PendingSnap(cx, cz, startRevision, cancelled, revisionOnServer, copyScheduler, f);
            if (manualSnapshots) {
                pending.add(snap);
            } else {
                completeSnap(snap);
            }
            return f;
        }

        void completeSnap(PendingSnap snap) {
            if (returnTall) {
                snap.future.complete(new ZoomSource.SnapshotResult(
                        ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.TALL, 100L), snap.startRevision));
                return;
            }
            snap.copyScheduler.accept(hasBudget -> {
                if (snap.cancelled.getAsBoolean()) {
                    snap.future.complete(new ZoomSource.SnapshotResult(
                            ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.FAILED, 0), 0));
                    return true;
                }
                long rev = snap.revOnServer.getAsLong();
                snap.future.complete(new ZoomSource.SnapshotResult(
                        new ZoomTileData(snap.cx, snap.cz, 4, 4, ZoomTileData.Status.READY, null, null, null, 100L, 0), rev));
                return true;
            });
        }

        @Override public ZoomWire.EncodedTile encode(ZoomTileData data, long revision) {
            if (data.status() != ZoomTileData.Status.READY) {
                byte st = data.status() == ZoomTileData.Status.TALL
                        ? CubePayloads.ZoomTile.STATUS_TALL : CubePayloads.ZoomTile.STATUS_FAILED;
                return new ZoomWire.EncodedTile(data.cx(), data.cz(), revision, st, new byte[0]);
            }
            byte[] payload = new byte[Math.max(1, tileBodyBytes)];
            payload[0] = (byte) (data.cx() ^ data.cz());
            return new ZoomWire.EncodedTile(data.cx(), data.cz(), revision, CubePayloads.ZoomTile.STATUS_READY, payload);
        }
    }

    private static final Executor DIRECT = Runnable::run;

    private static ZoomServer.Config defaultConfig(boolean enabled) {
        return new ZoomServer.Config(enabled, 48, 12, 48 * 1024, 192 * 1024, 8, 3, 2, 24, 128, 16L << 20);
    }

    private static CubePayloads.ZoomAim aimFrom(FakePlayer p, int seq, int radius, double nearReach) {
        return new CubePayloads.ZoomAim(true, p.eyeX, p.eyeY, p.eyeZ, p.lookX, p.lookY, p.lookZ, 10.0F, radius, 0.0F, nearReach, seq);
    }

    private static int wireBytes(CustomPacketPayload payload) {
        if (payload instanceof CubePayloads.ZoomPlan plan) return plan.wireSize();
        if (payload instanceof CubePayloads.ZoomTile tile) return tile.wireSize();
        return 0;
    }

    @Test void oldClientReceivesZeroZoomPacketsWhileNewClientWorks() {
        FakeBackend backend = new FakeBackend();
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);

        FakePlayer oldClient = new FakePlayer();
        oldClient.supportsZoom = false;
        FakePlayer newClient = new FakePlayer();

        server.tickHandles(List.of(oldClient, newClient));
        assertTrue(oldClient.sent.isEmpty(), "old client without zoom channel receives zero zoom packets");
        assertEquals(1, newClient.caps().size());
        assertTrue(newClient.caps().get(0).enabled());

        server.handleAim(oldClient, aimFrom(oldClient, 1, 32, 64));
        server.handleAim(newClient, aimFrom(newClient, 1, 32, 64));
        for (int t = 0; t < 5; t++) server.tickHandles(List.of(oldClient, newClient));

        assertTrue(oldClient.sent.isEmpty());
        assertFalse(newClient.plans().isEmpty());
        assertFalse(newClient.tiles().isEmpty());
        server.close();
    }

    @Test void unsupportedGeneratorStaysLodAndStartsZeroJobs() {
        FakeBackend backend = new FakeBackend();
        backend.offThread = false;
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
        FakePlayer player = new FakePlayer();

        server.tickHandles(List.of(player));
        assertEquals(1, player.caps().size());
        assertFalse(player.caps().get(0).enabled());
        assertFalse(player.caps().get(0).offThreadSupported());

        server.handleAim(player, aimFrom(player, 1, 32, 64));
        server.tickHandles(List.of(player));
        assertEquals(0, backend.snapshotCalls.get());
        assertTrue(player.tiles().isEmpty());
        server.close();
    }

    @Test void liveEditInvalidatesLruAndRealAsyncEditDuringGenerationIsNotCached() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            FakeBackend backend = new FakeBackend();
            backend.manualSnapshots = true;
            ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
            FakePlayer p1 = new FakePlayer();
            FakePlayer p2 = new FakePlayer();

            server.tickHandles(List.of(p1, p2));
            server.handleAim(p1, aimFrom(p1, 1, 16, 64));
            server.tickHandles(List.of(p1, p2));
            assertFalse(backend.pending.isEmpty());

            PendingSnap first = backend.pending.remove(0);
            backend.completeSnap(first);
            server.tickHandles(List.of(p1, p2));
            server.tickHandles(List.of(p1, p2));
            long rev1 = p1.tiles().stream().filter(t -> t.cx() == first.cx && t.cz() == first.cz).findFirst().orElseThrow().revision();
            assertTrue(server.cacheSize() >= 1);

            // Second player zooming the exact same spot gets an LRU cache hit.
            server.handleAim(p2, aimFrom(p2, 1, 16, 64));
            server.tickHandles(List.of(p1, p2));
            server.tickHandles(List.of(p1, p2));
            assertTrue(server.cacheHits() >= 1, "second player reuses server LRU entry");

            // Live edit at (first.cx, first.cz): bumps revision, evicts LRU, schedules fresh snapshot for p1!
            server.noteEdit(first.cx, first.cz);
            long revAfterFirstEdit = server.tileRevision(CubeKey.column(first.cx, first.cz));
            assertTrue(revAfterFirstEdit > rev1);
            server.tickHandles(List.of(p1, p2));

            // Real async worker thread: capture revAfterFirstEdit, pause on latch while server receives ANOTHER edit, then complete!
            PendingSnap midGen = backend.pending.stream().filter(s -> s.cx == first.cx && s.cz == first.cz).findFirst().orElseThrow();
            backend.pending.remove(midGen);
            CountDownLatch copied = new CountDownLatch(1);
            CountDownLatch releaseWorker = new CountDownLatch(1);
            midGen.copyScheduler.accept(hasBudget -> {
                long captured = midGen.revOnServer.getAsLong();
                copied.countDown();
                worker.execute(() -> {
                    try { releaseWorker.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    midGen.future.complete(new ZoomSource.SnapshotResult(
                            new ZoomTileData(midGen.cx, midGen.cz, 4, 4, ZoomTileData.Status.READY, null, null, null, 100L, 0), captured));
                });
                return true;
            });
            server.tickHandles(List.of(p1, p2)); // runs server-thread live copy capturing revAfterFirstEdit
            assertTrue(copied.await(5, TimeUnit.SECONDS));

            // Edit fires ON SERVER THREAD while real background worker is still mid-generation!
            server.noteEdit(first.cx, first.cz);
            long revLatest = server.tileRevision(CubeKey.column(first.cx, first.cz));
            assertTrue(revLatest > revAfterFirstEdit);
            releaseWorker.countDown();
            midGen.future.get(5, TimeUnit.SECONDS);

            // Drain stale async completion: must NOT be cached or delivered at latest revision!
            server.tickHandles(List.of(p1, p2));
            assertEquals(0, p1.tiles().stream().filter(t -> t.cx() == first.cx && t.cz() == first.cz && t.revision() == revAfterFirstEdit).count(),
                    "stale mid-generation snapshot must not be delivered after newer edit");

            // Complete the fresh snapshot scheduled for revLatest -> delivered to p1!
            for (PendingSnap s : new ArrayList<>(backend.pending)) {
                if (s.cx == first.cx && s.cz == first.cz) {
                    backend.pending.remove(s);
                    backend.completeSnap(s);
                }
            }
            server.tickHandles(List.of(p1, p2));
            server.tickHandles(List.of(p1, p2));
            assertTrue(p1.tiles().stream().anyMatch(t -> t.cx() == first.cx && t.cz() == first.cz && t.revision() == revLatest),
                    "player receives refreshed tile at latest revision after async edit-during-generation");
            server.close();
            assertEquals(0, server.cacheSize());
            assertEquals(0, server.cacheBytes());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test void tileEnteringNormalRenderDistanceIsOmittedAndInFlightJobCancelled() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        server.handleAim(p, aimFrom(p, 1, 16, 64));
        server.tickHandles(List.of(p));
        int started = server.inFlightCount();
        assertTrue(started > 0);
        assertEquals(started, server.activeWorkerJobs());
        assertTrue(p.plans().get(p.plans().size() - 1).columns().length > 0);

        // Player's nearReach expands past the 1000-block hit (tile enters normal render distance).
        server.handleAim(p, aimFrom(p, 2, 16, 1500));
        server.tickHandles(List.of(p));
        assertEquals(0, server.inFlightCount(), "jobs for tiles entering normal render distance are cancelled");
        assertTrue(server.cancelledJobs() > 0);
        assertEquals(started, server.activeWorkerJobs(), "cancelled jobs stay charged to activeWorkerJobs until worker exits");
        assertFalse(p.plans().get(p.plans().size() - 1).active(), "empty plan when all tiles are within nearReach");

        // Workers finish exiting -> activeWorkerJobs drops back to 0!
        for (PendingSnap snap : new ArrayList<>(backend.pending)) {
            backend.pending.remove(snap);
            snap.future.complete(new ZoomSource.SnapshotResult(
                    ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.FAILED, 0L), 0L));
        }
        server.tickHandles(List.of(p));
        assertEquals(0, server.activeWorkerJobs(), "activeWorkerJobs released once cancelled workers exit");
        server.close();
    }

    @Test void cancelledJobsStayChargedUntilWorkerExitAndRayCapAndExceptionAndReconnectAreSafe() {
        // Part 1: Cancelled jobs stay charged against world/player caps until workers exit!
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        // maxInFlightWorld=2, maxInFlightPlayer=2, maxRaysWorld=1
        ZoomServer.Config cfg = new ZoomServer.Config(true, 48, 12, 48 * 1024, 192 * 1024, 2, 2, 1, 1, 100, 128, 16L << 20, 2L << 20);
        List<Runnable> rayQueue = new ArrayList<>();
        ZoomServer server = new ZoomServer(backend, () -> cfg, rayQueue::add, System::nanoTime);

        FakePlayer alice = new FakePlayer();
        FakePlayer bob = new FakePlayer();
        bob.lookX = 0; bob.lookZ = 1.0 / Math.hypot(1.0, -0.1);

        server.tickHandles(List.of(alice, bob));
        // Both submit aim simultaneously; maxRaysWorld=1 allows only 1 concurrent ray!
        server.handleAim(alice, aimFrom(alice, 1, 16, 64));
        server.handleAim(bob, aimFrom(bob, 1, 16, 64));
        server.tickHandles(List.of(alice, bob));
        assertEquals(1, server.activeRays(), "world ray cap enforces maxRaysWorld=1");
        assertEquals(1, rayQueue.size());

        // Complete Alice's ray -> Alice gets 2 snapshot jobs; next tick starts Bob's queued ray!
        rayQueue.remove(0).run();
        server.tickHandles(List.of(alice, bob));
        assertEquals(2, server.activeWorkerJobs(), "Alice fills maxInFlightWorld=2");
        assertEquals(1, server.activeRays(), "Bob's queued ray starts once Alice's finishes");

        // Alice retargets West while her 2 East worker jobs are STILL running (not exited yet):
        // Those 2 cancelled workers MUST stay charged so Alice cannot start 2 MORE concurrent workers!
        alice.lookX = -alice.lookX;
        server.handleAim(alice, aimFrom(alice, 2, 16, 64));
        rayQueue.remove(0).run(); // Bob's ray finishes
        server.tickHandles(List.of(alice, bob));
        if (!rayQueue.isEmpty()) rayQueue.remove(0).run(); // Alice's West ray finishes
        server.tickHandles(List.of(alice, bob));
        assertEquals(2, server.activeWorkerJobs(), "cancelled workers stay charged -> no worker oversubscription");
        assertEquals(2, backend.snapshotCalls.get(), "no new snapshots started while cancelled workers still occupy slots");

        // Now exit the 2 cancelled East workers -> slots free up and West/Bob snapshots can start!
        for (PendingSnap snap : new ArrayList<>(backend.pending)) {
            backend.pending.remove(snap);
            snap.future.complete(new ZoomSource.SnapshotResult(
                    ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.FAILED, 0L), 0L));
        }
        server.tickHandles(List.of(alice, bob));
        assertTrue(backend.snapshotCalls.get() > 2, "new snapshots start once cancelled workers exit");

        // Part 2: Unchecked exception (CubePending) in ray lookup NEVER wedges rayInFlight!
        FakePlayer carol = new FakePlayer();
        backend.surface = (x, z) -> { throw new CubePending(new CompletableFuture<>()); };
        server.tickHandles(List.of(carol));
        server.handleAim(carol, aimFrom(carol, 1, 16, 64));
        server.tickHandles(List.of(carol));
        while (!rayQueue.isEmpty()) rayQueue.remove(0).run();
        server.tickHandles(List.of(carol));
        assertEquals(0, server.activeRays(), "ray slot released after CubePending exception");

        // Restore working surface: Carol's next aim MUST succeed (not wedged)!
        backend.surface = (x, z) -> 64;
        server.handleAim(carol, aimFrom(carol, 2, 16, 64));
        server.tickHandles(List.of(carol));
        while (!rayQueue.isEmpty()) rayQueue.remove(0).run();
        server.tickHandles(List.of(carol));
        assertTrue(carol.plans().stream().anyMatch(CubePayloads.ZoomPlan::active), "Carol recovers after ray exception");

        // Part 3: Reconnecting with the SAME UUID never consumes an old session's in-flight ray completion!
        UUID daveId = UUID.randomUUID();
        FakePlayer daveOld = new FakePlayer(daveId);
        server.tickHandles(List.of(daveOld));
        server.handleAim(daveOld, aimFrom(daveOld, 1, 16, 64));
        server.tickHandles(List.of(daveOld));
        assertEquals(1, rayQueue.size());
        Runnable oldSessionRay = rayQueue.remove(0);

        // Dave disconnects and reconnects with a brand-new session object under the SAME UUID.
        server.removePlayer(daveId);
        FakePlayer daveNew = new FakePlayer(daveId);
        server.tickHandles(List.of(daveNew));
        // Now the old session's ray finishes after reconnect!
        oldSessionRay.run();
        server.tickHandles(List.of(daveNew));
        assertTrue(daveNew.plans().isEmpty(), "reconnected session must NEVER consume old session's ray completion");
        assertEquals(0, server.activeRays());
        server.close();
    }

    @Test void retargetingEnforcesChurnQuotaAndCancelsStaleJobs() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        // Tight churn burst=4, refillEveryTicks=1000 so rapid retargeting hits the quota deterministically.
        ZoomServer.Config cfg = new ZoomServer.Config(true, 48, 12, 48 * 1024, 192 * 1024, 8, 3, 1000, 4, 128, 16L << 20);
        ZoomServer server = new ZoomServer(backend, () -> cfg, DIRECT, System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        server.handleAim(p, aimFrom(p, 1, 32, 64));
        server.tickHandles(List.of(p));
        assertEquals(3, server.inFlightCount());
        assertEquals(3, server.startedJobs());

        // Retarget West -> cancels 3 East jobs; complete them so worker slots release, then churn burst=4 caps starts at 1 more!
        p.lookX = -p.lookX;
        server.handleAim(p, aimFrom(p, 2, 32, 64));
        server.tickHandles(List.of(p));
        assertEquals(3, server.cancelledJobs(), "all 3 stale jobs cancelled on retarget");
        for (PendingSnap snap : new ArrayList<>(backend.pending)) {
            backend.pending.remove(snap);
            snap.future.complete(new ZoomSource.SnapshotResult(
                    ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.FAILED, 0L), 0L));
        }
        server.tickHandles(List.of(p));
        assertEquals(4, server.startedJobs(), "churn quota caps starts at burst=4");
        assertEquals(1, server.inFlightCount());
        server.close();
    }

    @Test void strictZeroOvershootWirePacingForPlansAndFramedTilesAcrossTwoPlayersAndNearWaiting() {
        FakeBackend backend = new FakeBackend();
        // 60 KiB tile body > 48 KiB player cap! Must be split into bounded wire frames that NEVER overshoot!
        backend.tileBodyBytes = 60 * 1024;
        int playerCap = 24 * 1024;
        int worldCap = 36 * 1024;
        ZoomServer.Config cfg = new ZoomServer.Config(true, 48, 12, playerCap, worldCap, 6, 3, 1, 200, 128, 16L << 20);
        ZoomServer server = new ZoomServer(backend, () -> cfg, DIRECT, System::nanoTime);

        FakePlayer alice = new FakePlayer();
        FakePlayer bob = new FakePlayer();
        bob.lookX = 0; bob.lookZ = 1.0 / Math.hypot(1.0, -0.1);

        server.tickHandles(List.of(alice, bob));
        server.handleAim(alice, aimFrom(alice, 1, 32, 64));
        server.handleAim(bob, aimFrom(bob, 1, 32, 64));

        ZoomTileAssembler aliceAsm = new ZoomTileAssembler();
        ZoomTileAssembler bobAsm = new ZoomTileAssembler();
        int aliceCompleted = 0, bobCompleted = 0;

        int prevAliceIdx = alice.sent.size(), prevBobIdx = bob.sent.size();
        for (int t = 0; t < 40; t++) {
            // Exercise nearWaiting halving on ticks 20..39!
            boolean nw = t >= 20;
            server.nearWaiting(nw);
            int expectedPlayerCap = nw ? Math.max(4 * 1024, playerCap / 2) : playerCap;
            int expectedWorldCap = nw ? Math.max(expectedPlayerCap, worldCap / 2) : worldCap;

            server.tickHandles(List.of(alice, bob));

            int aBytes = 0;
            for (int i = prevAliceIdx; i < alice.sent.size(); i++) {
                CustomPacketPayload pkt = alice.sent.get(i);
                aBytes += wireBytes(pkt);
                if (pkt instanceof CubePayloads.ZoomTile tile && aliceAsm.accept(tile, t * 50_000_000L) != null) aliceCompleted++;
            }
            int bBytes = 0;
            for (int i = prevBobIdx; i < bob.sent.size(); i++) {
                CustomPacketPayload pkt = bob.sent.get(i);
                bBytes += wireBytes(pkt);
                if (pkt instanceof CubePayloads.ZoomTile tile && bobAsm.accept(tile, t * 50_000_000L) != null) bobCompleted++;
            }
            prevAliceIdx = alice.sent.size();
            prevBobIdx = bob.sent.size();

            // STRICT ZERO OVERSHOOT on EVERY tick for BOTH players and world (including ZoomPlan + framed ZoomTile)!
            assertTrue(aBytes <= expectedPlayerCap, "tick " + t + " aliceBytes=" + aBytes + " > " + expectedPlayerCap);
            assertTrue(bBytes <= expectedPlayerCap, "tick " + t + " bobBytes=" + bBytes + " > " + expectedPlayerCap);
            assertTrue(aBytes + bBytes <= expectedWorldCap, "tick " + t + " worldBytes=" + (aBytes + bBytes) + " > " + expectedWorldCap);
            assertTrue(server.activeWorkerJobs() <= cfg.maxInFlightWorld());
        }

        assertTrue(aliceCompleted >= 4 && bobCompleted >= 4,
                "both players complete multi-frame 60 KiB tiles: alice=" + aliceCompleted + ", bob=" + bobCompleted);
        assertTrue(Math.abs(aliceCompleted - bobCompleted) <= 2,
                "round-robin fairness between Alice and Bob: alice=" + aliceCompleted + ", bob=" + bobCompleted);
        server.close();
    }

    @Test void tallTileSentOnceAtAuthoritativeRevisionWithoutRescheduleLoop() {
        FakeBackend backend = new FakeBackend();
        backend.returnTall = true;
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        server.handleAim(p, aimFrom(p, 1, 16, 64));
        for (int t = 0; t < 20; t++) server.tickHandles(List.of(p));

        int planCount = p.plans().get(p.plans().size() - 1).columns().length;
        assertTrue(planCount > 0);
        // Every column in the plan receives STATUS_TALL with revision >= 1 ONCE, with zero infinite reschedule loop!
        assertEquals(planCount, p.tiles().size(), "each TALL column sent exactly once");
        for (CubePayloads.ZoomTile tile : p.tiles()) {
            assertEquals(CubePayloads.ZoomTile.STATUS_TALL, tile.status());
            assertTrue(tile.revision() >= 1L, "TALL carries authoritative revision >= 1");
        }
        int callsAfterSettled = backend.snapshotCalls.get();
        for (int t = 0; t < 15; t++) server.tickHandles(List.of(p));
        assertEquals(callsAfterSettled, backend.snapshotCalls.get(), "zero re-schedules after TALL delivered");
        server.close();
    }

    @Test void zoomRetryRecoversDroppedTilesInActivePlanAndIgnoresOutOfPlanAndEnforcesCooldown() {
        FakeBackend backend = new FakeBackend();
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        server.handleAim(p, aimFrom(p, 1, 16, 64));
        for (int t = 0; t < 15; t++) server.tickHandles(List.of(p));

        CubePayloads.ZoomPlan plan = p.plans().get(p.plans().size() - 1);
        long inPlanCol = plan.columns()[0];
        long outOfPlanCol = CubeKey.column(9999, 9999);
        int sentBefore = p.tiles().size();

        // Client requests retry for one in-plan column + one out-of-plan column: only in-plan is re-sent!
        server.handleRetry(p.id(), new CubePayloads.ZoomRetry(plan.sequence(), new long[] {inPlanCol, outOfPlanCol}));
        for (int t = 0; t < 4; t++) server.tickHandles(List.of(p));

        List<CubePayloads.ZoomTile> resent = p.tiles().subList(sentBefore, p.tiles().size());
        assertFalse(resent.isEmpty(), "in-plan column re-delivered on ZoomRetry");
        assertTrue(resent.stream().allMatch(t -> CubeKey.column(t.cx(), t.cz()) == inPlanCol),
                "out-of-plan column must never be served by ZoomRetry");

        // Immediate second retry within cooldown (10 ticks) is rate-limited / ignored.
        int sentAfterFirstRetry = p.tiles().size();
        server.handleRetry(p.id(), new CubePayloads.ZoomRetry(plan.sequence(), new long[] {inPlanCol}));
        server.tickHandles(List.of(p));
        assertEquals(sentAfterFirstRetry, p.tiles().size(), "ZoomRetry cooldown ignores spam within 10 ticks");
        server.close();
    }

    @Test void tileRevisionsMapIsBoundedWithMonotonicBaseRevision() {
        FakeBackend backend = new FakeBackend();
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), DIRECT, System::nanoTime);
        long trackedCol = CubeKey.column(5000, 5000);
        server.noteEdit(5000, 5000);
        long oldRev = server.tileRevision(trackedCol);

        // Fire edits across > MAX_TILE_REVISIONS distinct columns so pruning triggers.
        for (int i = 0; i < ZoomServer.MAX_TILE_REVISIONS / 4 + 200; i++) {
            server.noteEdit(i * 3, 0);
        }
        assertTrue(server.revisionPrunes() >= 1, "revision map pruned when exceeding cap");
        assertTrue(server.tileRevisionMapSize() <= ZoomServer.MAX_TILE_REVISIONS,
                "tileRevisions stays bounded: " + server.tileRevisionMapSize());
        assertTrue(server.tileRevision(trackedCol) >= oldRev,
                "monotonic baseRevision guarantees pruned columns never regress below oldRev");
        server.close();
    }

    @Test void serverToggleOffAndPlayerDisconnectTearDownCleanly() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        AtomicBoolean enabled = new AtomicBoolean(true);
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(enabled.get()), DIRECT, System::nanoTime);

        FakePlayer alice = new FakePlayer();
        FakePlayer bob = new FakePlayer();
        server.tickHandles(List.of(alice, bob));
        server.handleAim(alice, aimFrom(alice, 1, 32, 64));
        server.handleAim(bob, aimFrom(bob, 1, 32, 64));
        server.tickHandles(List.of(alice, bob));
        assertEquals(3, server.inFlightCount());

        // Alice disconnects: shared jobs stay alive for Bob!
        server.removePlayer(alice.id());
        assertEquals(1, server.sessionCount());
        assertEquals(3, server.inFlightCount(), "shared jobs remain alive for Bob");

        // Server admin toggles zoom OFF: caps re-broadcast with enabled=false, Bob's jobs cancelled!
        enabled.set(false);
        server.tickHandles(List.of(bob));
        assertEquals(0, server.inFlightCount());
        assertEquals(2, bob.caps().size());
        assertFalse(bob.caps().get(1).enabled());
        server.close();
    }
}
