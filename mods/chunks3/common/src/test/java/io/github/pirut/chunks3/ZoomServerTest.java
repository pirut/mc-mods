package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.zoom.ZoomRay;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.Test;

/**
 * Deterministic tests for {@link ZoomServer}: mixed-version channels, off-thread generator gate,
 * live edit revisions & LRU invalidation, edit during generation, tile entering normal render distance,
 * in-flight caps, retarget churn quota & stale cancellation, 2-player compute + bandwidth fairness
 * ({@code 48 KiB/tick/player} + world cap), config toggle, disconnect & world close teardown.
 */
class ZoomServerTest {

    private static final class FakePlayer implements ZoomServer.PlayerHandle {
        final UUID id = UUID.randomUUID();
        boolean alive = true, inDimension = true, supportsZoom = true;
        double eyeX, eyeY = 164, eyeZ;
        double lookX = 1.0 / Math.hypot(1.0, -0.1), lookY = -0.1 / Math.hypot(1.0, -0.1), lookZ = 0;
        double speed;
        final List<CustomPacketPayload> sent = new ArrayList<>();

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

    private record PendingSnap(int cx, int cz, BooleanSupplier cancelled, LongSupplier revOnServer,
                               Consumer<Runnable> copyScheduler, CompletableFuture<ZoomSource.SnapshotResult> future) {}

    private static final class FakeBackend implements ZoomServer.Backend {
        boolean offThread = true;
        boolean manualSnapshots = false;
        int tileWireBytes = 12_000;
        final AtomicInteger snapshotCalls = new AtomicInteger();
        final List<PendingSnap> pending = new ArrayList<>();

        @Override public boolean offThreadSupported() { return offThread; }
        @Override public double mercatorMetresPerBlock() { return 0; }
        @Override public ZoomRay.SurfaceLookup surfaceLookup() { return (x, z) -> 64; }
        @Override public void runRay(Runnable task) { task.run(); }

        @Override public CompletableFuture<ZoomSource.SnapshotResult> snapshot(int cx, int cz, int cap,
                BooleanSupplier cancelled, LongSupplier revisionOnServer, Consumer<Runnable> copyScheduler) {
            snapshotCalls.incrementAndGet();
            CompletableFuture<ZoomSource.SnapshotResult> f = new CompletableFuture<>();
            PendingSnap snap = new PendingSnap(cx, cz, cancelled, revisionOnServer, copyScheduler, f);
            if (manualSnapshots) {
                pending.add(snap);
            } else {
                completeSnap(snap);
            }
            return f;
        }

        void completeSnap(PendingSnap snap) {
            snap.copyScheduler.accept(() -> {
                if (snap.cancelled.getAsBoolean()) {
                    snap.future.complete(new ZoomSource.SnapshotResult(ZoomTileData.empty(snap.cx, snap.cz, 0, -1, ZoomTileData.Status.FAILED, 0), 0));
                    return;
                }
                long rev = snap.revOnServer.getAsLong();
                snap.future.complete(new ZoomSource.SnapshotResult(
                        new ZoomTileData(snap.cx, snap.cz, 4, 4, ZoomTileData.Status.READY, null, null, null, 100L, 0), rev));
            });
        }

        @Override public CubePayloads.ZoomTile encode(ZoomTileData data, long revision) {
            if (data.status() != ZoomTileData.Status.READY) {
                return CubePayloads.ZoomTile.statusOnly(data.cx(), data.cz(), data.minY(), data.maxY(), revision, CubePayloads.ZoomTile.STATUS_TALL);
            }
            byte[] payload = new byte[Math.max(1, tileWireBytes - 3000)];
            return new CubePayloads.ZoomTile(data.cx(), data.cz(), data.minY(), data.maxY(), revision,
                    CubePayloads.ZoomTile.STATUS_READY, List.of(payload), List.of(), List.of(), new int[9][256], 0);
        }
    }

    private static ZoomServer.Config defaultConfig(boolean enabled) {
        return new ZoomServer.Config(enabled, 48, 12, 48 * 1024, 192 * 1024, 8, 3, 24, 2, 5_000_000L, 128, 16L << 20);
    }

    private static CubePayloads.ZoomAim aimFrom(FakePlayer p, int seq, int radius, double nearReach) {
        return new CubePayloads.ZoomAim(true, p.eyeX, p.eyeY, p.eyeZ, p.lookX, p.lookY, p.lookZ, 10.0F, radius, 0.0F, nearReach, seq);
    }

    @Test void oldClientReceivesZeroZoomPacketsWhileNewClientWorks() {
        FakeBackend backend = new FakeBackend();
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), System::nanoTime);

        FakePlayer oldClient = new FakePlayer();
        oldClient.supportsZoom = false;
        FakePlayer newClient = new FakePlayer();

        server.tickHandles(List.of(oldClient, newClient));
        assertTrue(oldClient.sent.isEmpty(), "old client without zoom channel receives zero zoom packets");
        assertEquals(1, newClient.caps().size());
        assertTrue(newClient.caps().get(0).enabled());

        // Even if an aim arrives, old client gets nothing; new client gets plan + tiles.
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
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), System::nanoTime);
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

    @Test void liveEditInvalidatesLruAndPushesRefreshedRevisionAndEditDuringGenerationIsNotCached() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), System::nanoTime);
        FakePlayer p1 = new FakePlayer();
        FakePlayer p2 = new FakePlayer();

        server.tickHandles(List.of(p1, p2));
        server.handleAim(p1, aimFrom(p1, 1, 16, 64));
        server.tickHandles(List.of(p1, p2)); // processes ray -> ZoomPlan + starts jobs
        assertFalse(backend.pending.isEmpty());

        PendingSnap first = backend.pending.remove(0);
        // Complete snapshot 1 and tick -> enters LRU and sends to p1.
        backend.completeSnap(first);
        server.tickHandles(List.of(p1, p2)); // runs live copy
        server.tickHandles(List.of(p1, p2)); // drains completed tile & sends
        long rev1 = p1.tiles().stream().filter(t -> t.cx() == first.cx && t.cz() == first.cz).findFirst().orElseThrow().revision();
        assertTrue(server.cacheSize() >= 1);

        // Second player zooming the exact same spot gets an LRU cache hit!
        server.handleAim(p2, aimFrom(p2, 1, 16, 64));
        server.tickHandles(List.of(p1, p2));
        server.tickHandles(List.of(p1, p2));
        assertTrue(server.cacheHits() >= 1, "second player reuses server LRU entry");

        // Live edit at (first.cx, first.cz): bumps revision, evicts LRU, schedules fresh snapshot for p1!
        server.noteEdit(first.cx, first.cz);
        assertTrue(server.tileRevision(CubeKey.column(first.cx, first.cz)) > rev1);
        server.tickHandles(List.of(p1, p2));

        // Find the new pending snapshot for (first.cx, first.cz) and simulate EDIT DURING GENERATION:
        PendingSnap midGen = backend.pending.stream().filter(s -> s.cx == first.cx && s.cz == first.cz).findFirst().orElseThrow();
        backend.pending.remove(midGen);
        // Capture old revision on live copy, then another edit fires BEFORE worker finishes!
        backend.completeSnap(midGen);
        server.tickHandles(List.of(p1, p2)); // live copy captures revision N
        server.noteEdit(first.cx, first.cz); // edit bumps to N+1 while completed tile is queued!
        int cacheBefore = server.cacheSize();
        server.tickHandles(List.of(p1, p2)); // stale completed tile must NOT be cached or mark sentRevision current
        assertEquals(0, p1.tiles().stream().filter(t -> t.cx() == first.cx && t.cz() == first.cz && t.revision() == server.tileRevision(CubeKey.column(first.cx, first.cz))).count());

        // Now complete the fresh snapshot at the latest revision -> delivered to p1!
        for (PendingSnap s : new ArrayList<>(backend.pending)) {
            if (s.cx == first.cx && s.cz == first.cz) {
                backend.pending.remove(s);
                backend.completeSnap(s);
            }
        }
        server.tickHandles(List.of(p1, p2));
        server.tickHandles(List.of(p1, p2));
        long latestRev = server.tileRevision(CubeKey.column(first.cx, first.cz));
        assertTrue(p1.tiles().stream().anyMatch(t -> t.cx() == first.cx && t.cz() == first.cz && t.revision() == latestRev),
                "player receives refreshed tile at latest revision after live edit");
        server.close();
        assertEquals(0, server.cacheSize());
        assertEquals(0, server.cacheBytes());
    }

    @Test void tileEnteringNormalRenderDistanceIsOmittedAndInFlightJobCancelled() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(true), System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        server.handleAim(p, aimFrom(p, 1, 16, 64));
        server.tickHandles(List.of(p));
        assertTrue(server.inFlightCount() > 0);
        int plansBefore = p.plans().size();
        assertTrue(p.plans().get(plansBefore - 1).keys().length > 0);

        // Player's nearReach expands past the 1000-block hit (tile enters normal render distance).
        server.handleAim(p, aimFrom(p, 2, 16, 1500));
        server.tickHandles(List.of(p));
        assertEquals(0, server.inFlightCount(), "jobs for tiles entering normal render distance are cancelled");
        assertTrue(server.cancelledJobs() > 0);
        assertFalse(p.plans().get(p.plans().size() - 1).hit(), "empty plan when all tiles are within nearReach");
        server.close();
    }

    @Test void retargetingEnforcesChurnQuotaAndCancelsStaleJobs() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        // Tight churn burst=4, refill=0 so rapid retargeting hits the quota deterministically.
        ZoomServer.Config cfg = new ZoomServer.Config(true, 48, 12, 48 * 1024, 192 * 1024, 8, 3, 4, 0, 5_000_000L, 128, 16L << 20);
        ZoomServer server = new ZoomServer(backend, () -> cfg, System::nanoTime);
        FakePlayer p = new FakePlayer();

        server.tickHandles(List.of(p));
        // Aim East (+X) -> starts 3 jobs (spends 3 of 4 churn tokens).
        server.handleAim(p, aimFrom(p, 1, 32, 64));
        server.tickHandles(List.of(p));
        assertEquals(3, server.inFlightCount());
        assertEquals(3, server.startedJobs());

        // Rapid retarget West (-X) -> cancels all 3 stale East jobs, starts at most 1 West job (last remaining token!).
        p.lookX = -p.lookX;
        server.handleAim(p, aimFrom(p, 2, 32, 64));
        server.tickHandles(List.of(p));
        assertEquals(3, server.cancelledJobs(), "all 3 stale jobs cancelled on retarget");
        assertEquals(4, server.startedJobs(), "churn quota caps starts at burst=4");
        assertEquals(1, server.inFlightCount());
        server.close();
    }

    @Test void twoPlayersShareComputeAndBandwidthFairlyWithinByteCaps() {
        FakeBackend backend = new FakeBackend();
        backend.tileWireBytes = 24 * 1024; // 24 KiB per tile -> 48 KiB/tick/player = 2 tiles/tick/player!
        // World cap = 72 KiB/tick (3 tiles/tick across both players), player cap = 48 KiB/tick, maxInFlightWorld = 4, perPlayer = 3.
        ZoomServer.Config cfg = new ZoomServer.Config(true, 48, 12, 48 * 1024, 72 * 1024, 4, 3, 100, 10, 5_000_000L, 128, 16L << 20);
        ZoomServer server = new ZoomServer(backend, () -> cfg, System::nanoTime);

        FakePlayer alice = new FakePlayer();
        FakePlayer bob = new FakePlayer();
        bob.lookX = 0; bob.lookZ = 1.0 / Math.hypot(1.0, -0.1); // Bob looks South so they don't share tiles!

        server.tickHandles(List.of(alice, bob));
        server.handleAim(alice, aimFrom(alice, 1, 48, 64));
        server.handleAim(bob, aimFrom(bob, 1, 48, 64));

        int prevAlice = 0, prevBob = 0;
        for (int t = 0; t < 15; t++) {
            server.tickHandles(List.of(alice, bob));
            int aNow = alice.tiles().size(), bNow = bob.tiles().size();
            int aSentBytes = (aNow - prevAlice) * backend.tileWireBytes;
            int bSentBytes = (bNow - prevBob) * backend.tileWireBytes;
            // Per-tick world wire cap respected (allow at most 1 tile overshoot only when deficit carries, here exact multiple 24 KiB divides 72 KiB).
            assertTrue(aSentBytes + bSentBytes <= cfg.bytesPerTickWorld() + backend.tileWireBytes,
                    "world byte cap respected on tick " + t);
            assertTrue(server.inFlightCount() <= cfg.maxInFlightWorld(), "world in-flight cap respected");
            prevAlice = aNow; prevBob = bNow;
        }
        int aTotal = alice.tiles().size(), bTotal = bob.tiles().size();
        assertTrue(aTotal >= 8 && bTotal >= 8, "both players receive many tiles: alice=" + aTotal + ", bob=" + bTotal);
        assertTrue(Math.abs(aTotal - bTotal) <= 3, "fair ~50/50 split between two players: alice=" + aTotal + ", bob=" + bTotal);
        server.close();
    }

    @Test void serverToggleOffAndPlayerDisconnectTearDownCleanly() {
        FakeBackend backend = new FakeBackend();
        backend.manualSnapshots = true;
        AtomicBoolean enabled = new AtomicBoolean(true);
        ZoomServer server = new ZoomServer(backend, () -> defaultConfig(enabled.get()), System::nanoTime);

        FakePlayer alice = new FakePlayer();
        FakePlayer bob = new FakePlayer();
        server.tickHandles(List.of(alice, bob));
        server.handleAim(alice, aimFrom(alice, 1, 32, 64));
        server.handleAim(bob, aimFrom(bob, 1, 32, 64)); // same aim -> shared jobs!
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
