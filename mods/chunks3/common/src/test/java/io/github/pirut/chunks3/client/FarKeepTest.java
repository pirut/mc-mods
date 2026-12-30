package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Going away and back, through the real renderer and the real far server (see {@link FarTrip}). */
@Timeout(120)
class FarKeepTest {
    private static final int AWAY = 3_000_000, TWO_MINUTES = 2400;
    @TempDir Path world;
    private FarTrip trip;
    private Minecraft game;
    private Thread renderThread;
    private int hole, detail;

    @BeforeEach void open() throws Exception {
        game = FarRendererFixture.game(FarRendererFixture.emptyGame());
        renderThread = FarRendererFixture.renderThread(Thread.currentThread());
        hole = Far.hole();
        detail = (Far.outer() - 1) / 2;
        // The smallest view there is: some 2,000 columns.
        Far.detail(4);
        trip = new FarTrip(world, new FarTrip.Samples(new SurfacePacketFixtures.Country(0)), 16L << 20);
        trip.set("keep", new FarKeepBudget(1L << 30));
    }

    @AfterEach void close() throws Exception {
        trip.close();
        Far.detail(detail);
        assertEquals(hole, Far.hole());
        FarRendererFixture.renderThread(renderThread);
        FarRendererFixture.game(game);
    }

    private FarKept kept() throws Exception { return (FarKept) trip.get("kept"); }

    /** Bytes held beside what the view wants, counted column by column. */
    private long keptBytes() throws Exception {
        var wanted = (LongOpenHashSet) trip.get("wantedKeys");
        return trip.columns.values().stream().filter(column -> !wanted.contains(column.key)).mapToLong(column -> column.ownBytes + column.bytes).sum();
    }

    private void loadAndLeave() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        trip.go(AWAY, 0);
        trip.settle(3000);
        trip.ticks(TWO_MINUTES);
    }

    @Test void comingBackAfterTwoMinutesTheOldViewStandsAtOnceAndNothingIsMeshedAgain() throws Exception {
        loadAndLeave();
        var view = FarTrip.view(0, 0);
        assertEquals(view.size(), trip.drawn(view), "all kept");
        assertTrue(kept().size() >= view.size());
        int meshes = trip.meshes;
        trip.asked.clear();
        trip.go(0, 0);
        trip.tick(1, 0);
        assertEquals(view.size(), trip.drawn(view));
        trip.settle(3000);
        assertEquals(meshes, trip.meshes, "every column came back the same");
        assertTrue((int) trip.get("unchanged") >= view.size());
        for (long key : view) assertTrue(trip.sent().contains(key), "the server counts on the player to have it again");
        // Awake again, and the place left is laid by in its turn.
        for (long key : view) assertFalse(trip.columns.get(key).kept);
        for (long key : view) assertTrue(trip.columns.get(key).topIndex >= 0);
        // Asked for once, not at every plan.
        assertEquals(new LongOpenHashSet(trip.asked).size(), trip.asked.size());
        trip.asked.clear();
        trip.ticks(300);
        assertEquals(0, trip.asked.size());
    }

    private void build(int cubeX, int cubeZ) throws Exception {
        var cube = new LevelChunkSection(SurfacePacketFixtures.biomes());
        for (int i = 0; i < 4096; i++) cube.setBlockState(i & 15, i >> 8, i >> 4 & 15, Blocks.GOLD_BLOCK.defaultBlockState(), false);
        var tag = trip.codec.writeGenerated(cubeX, 14, cubeZ, cube, List.of());
        tag.remove(CubeCodec.UNTOUCHED);
        trip.storage.put(CubeKey.pack(cubeX, 14, cubeZ), tag);
        trip.server.edited(cubeX, cubeZ);
    }

    private boolean gold(long key) {
        var column = trip.columns.get(key);
        for (int cell = 0; cell < 256; cell++) for (int row = 0; row < column.rows(); row++)
            if (column.state(cell & 15, row, cell >> 4).is(Blocks.GOLD_BLOCK)) return true;
        return false;
    }

    @Test void whatWasBuiltThereMeanwhileShows() throws Exception {
        loadAndLeave();
        long key = Far.key(1, 6, 0);
        assertFalse(gold(key));
        assertFalse(trip.sent().contains(key), "the server has forgotten that this player has it");
        build(13, 1);
        trip.ticks(20);
        int meshes = trip.meshes;
        trip.go(0, 0);
        trip.tick(1, 0);
        assertTrue(trip.columns.get(key).meshed, "the old one is drawn meanwhile");
        trip.settle(3000);
        assertTrue(gold(key));
        assertTrue(trip.meshes > meshes && trip.meshes - meshes < 60, (trip.meshes - meshes) + " meshed for one house");
        // And once more, now that the server knows again.
        build(15, 1);
        trip.ticks(30);
        trip.settle(3000);
        assertTrue(gold(Far.key(1, 7, 0)));
    }

    /** The gap there was before columns were kept longer: away for a few seconds only. */
    @Test void whatWasBuiltThereWhileThePlayerWasGoneForTwentySecondsShows() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        trip.go(AWAY, 0);
        trip.ticks(400);
        long key = Far.key(1, 6, 0);
        assertFalse(trip.sent().contains(key));
        build(13, 1);
        trip.ticks(20);
        trip.go(0, 0);
        trip.settle(3000);
        assertTrue(gold(key));
    }

    @Test void theColumnsKeptAreAskedForAfterAllThoseMissing() throws Exception {
        loadAndLeave();
        var gone = new LongOpenHashSet();
        var view = FarTrip.view(0, 0);
        for (int i = 0; i < view.size(); i += 3) {
            trip.call("evict", trip.columns.get(view.getLong(i)));
            gone.add(view.getLong(i));
        }
        trip.asked.clear();
        trip.go(0, 0);
        trip.settle(3000);
        int lastMissing = -1, firstKept = Integer.MAX_VALUE;
        for (int i = 0; i < trip.asked.size(); i++) {
            if (gone.contains(trip.asked.getLong(i))) lastMissing = i;
            else firstKept = Math.min(firstKept, i);
        }
        assertTrue(lastMissing >= gone.size() - 1);
        assertTrue(firstKept > lastMissing, firstKept + " before " + lastMissing);
    }

    @Test void flyingOnAndOnMemoryStaysWithinTheBudget() throws Exception {
        // The least there is, full from the start: the player leaves two places for a third, and flies on from there.
        long budget = FarKeepBudget.LEAST;
        trip.set("keep", new FarKeepBudget(budget));
        for (int place = 2; place > 0; place--) {
            trip.go(-place * AWAY, 0);
            trip.settle(3000);
        }
        trip.go(0, 0);
        trip.settle(3000);
        trip.ticks(100);
        assertTrue(keptBytes() > budget * 9 / 10, keptBytes() + " kept: the room is used");
        long most = 0;
        int over = 0, longestOver = 0;
        // 600 blocks a second.
        for (int tick = 0; tick < 900; tick++) {
            trip.go(trip.bx + 30, 0);
            trip.tick(1, 1_000_000);
            long now = keptBytes();
            most = Math.max(most, now);
            longestOver = Math.max(longestOver, over = now > budget ? over + 1 : 0);
        }
        assertTrue(kept().size() > 0);
        // What one plan leaves behind comes on top, rows of several levels at once at the worst, and is gone in a few ticks.
        assertTrue(longestOver <= 10, longestOver + " ticks over");
        assertTrue(most <= budget * 11 / 10, most + " kept");
        assertTrue(most > budget * 9 / 10, most + " kept: the room is used");
        System.out.println("flight: " + most + " bytes kept at the most, of " + budget + ", over that for " + longestOver + " ticks at the longest");
        // The count kept as columns come and go is the one found by counting.
        assertEquals(trip.columns.values().stream().mapToLong(column -> column.ownBytes).sum(), trip.get("ownBytes"));
        assertEquals(trip.columns.values().stream().mapToLong(column -> column.bytes).sum(), trip.get("vertexBytes"));
        trip.settle(3000);
        trip.ticks(30);
        long tracked = (long) trip.get("ownBytes") + (long) trip.get("vertexBytes") - (long) trip.get("wantedBytes");
        assertEquals(keptBytes(), tracked);
    }

    @Test void theLongestUnwantedGoFirst() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        trip.go(AWAY, 0);
        trip.settle(3000);
        trip.go(2 * AWAY, 0);
        trip.settle(3000);
        trip.ticks(1400);
        var first = FarTrip.view(0, 0);
        var second = FarTrip.view(AWAY, 0);
        assertEquals(first.size(), trip.drawn(first));
        // Room for a little more than one of the two.
        trip.set("keep", new FarKeepBudget(keptBytes() * 5 / 8));
        trip.ticks(200);
        assertEquals(second.size(), trip.drawn(second));
        assertTrue(trip.drawn(first) < first.size() / 2, trip.drawn(first) + " of " + first.size());
    }

    @Test void whatChangedTheMeshesMeanwhileIsMeshedOnComingBack() throws Exception {
        loadAndLeave();
        int meshes = trip.meshes, held = trip.columns.size() - kept().size();
        // As after a resource reload.
        for (var column : trip.columns.values()) trip.call("renew", column);
        trip.settle(3000);
        assertEquals(held, trip.meshes - meshes, "those kept wait");
        meshes = trip.meshes;
        var view = FarTrip.view(0, 0);
        trip.go(0, 0);
        trip.settle(3000);
        assertTrue(trip.meshes - meshes >= view.size());
        for (long key : view) assertFalse(trip.columns.get(key).outdated);
    }

    @Test void aReplayKeepsWhatItKeptAndAsksForNothingAgain() throws Exception {
        FarRendererFixture.game(FarRendererFixture.replay());
        loadAndLeave();
        assertEquals(0, kept().size());
        assertEquals(FarTrip.view(0, 0).size(), trip.drawn(FarTrip.view(0, 0)));
        trip.asked.clear();
        trip.go(0, 0);
        trip.settle(3000);
        assertEquals(0, trip.asked.size());
    }

    @Test void leavingTheWorldLeavesNothing() throws Exception {
        loadAndLeave();
        assertTrue(kept().size() > 0);
        trip.renderer.close();
        assertEquals(0, kept().size());
        assertEquals(0, trip.columns.size());
        assertEquals(0L, trip.get("ownBytes"));
        assertEquals(0L, trip.get("vertexBytes"));
    }

    // The parts -----------------------------------------------------------------------------------

    @Test void theBudgetFitsTheMachine() {
        long gib = 1L << 30, mib = 1L << 20;
        assertEquals(448 * mib, FarKeepBudget.standard(8 * gib, 32 * gib, false));
        assertEquals(448 * mib, FarKeepBudget.standard(4 * gib, 0, false));
        assertEquals(256 * mib, FarKeepBudget.standard(2 * gib, 16 * gib, false));
        assertEquals(256 * mib, FarKeepBudget.standard(8 * gib, 8 * gib, false));
        assertEquals(128 * mib, FarKeepBudget.standard(8 * gib, 8 * gib, true));
        assertEquals(224 * mib, FarKeepBudget.standard(4 * gib, 36 * gib, true));
        assertEquals(FarKeepBudget.LEAST, FarKeepBudget.standard(gib / 4, 2 * gib, true));
        assertTrue(FarKeepBudget.here().bytes() >= FarKeepBudget.LEAST);
        var budget = new FarKeepBudget(100 * mib);
        assertEquals(mib, budget.over(101 * mib, 10, 1000));
        assertTrue(budget.over(99 * mib, 10, 1000) < 0);
        assertTrue(budget.over(mib, FarKeepBudget.COLUMNS + 1, 1000) > 0, "however small");
        assertTrue(FarKeepBudget.columns(59_000) >= 4000);
    }

    @Test void aColumnIsUnsureOnceItWasFarAwayUntilItsAnswer() {
        var unsure = new FarUnsure();
        long key = Far.key(3, 0, 0);
        var held = new LongOpenHashSet(new long[] {key});
        int width = Far.width(3), edge = (Far.SLACK - FarUnsure.MARGIN) * width;
        unsure.stood(held, new int[] {0, 0, edge, 0});
        assertFalse(unsure.ask(key, true, 0, 0), "never out of the server's sight");
        // Only passed through, between two plans.
        unsure.stood(held, new int[] {0, 0, edge + width, 0, 0, 0});
        assertFalse(unsure.ask(key, false, edge + width, 0), "not while it is far, still looked at through a zoom");
        assertTrue(unsure.ask(key, false, 0, 0));
        assertTrue(unsure.ask(key, false, 0, 0), "until it comes");
        unsure.sure(key);
        assertFalse(unsure.ask(key, true, 0, 0));
        // Zoomed in on again after a while: asked for from afar, once.
        unsure.stood(held, new int[] {2 * edge, 0});
        assertTrue(unsure.ask(key, true, 2 * edge, 0));
        unsure.sure(key);
        unsure.stood(held, new int[] {2 * edge, 0});
        assertFalse(unsure.ask(key, false, 2 * edge, 0));
        assertTrue(unsure.ask(key, false, 0, 0), "and again on going there");
    }

    /** The server forgets by {@link Far#near}: wherever it would, the column is unsure here, a little earlier. */
    @Test void whatTheServerForgetsIsAlwaysUnsure() {
        Random random = new Random(3);
        for (int i = 0; i < 100_000; i++) {
            int level = random.nextInt(Far.MAX_LEVEL + 1), bx = random.nextInt(4_000_000) - 2_000_000, bz = random.nextInt(4_000_000) - 2_000_000;
            long key = Far.key(level, Far.column(bx, level) + random.nextInt(500) - 250, Far.column(bz, level) + random.nextInt(500) - 250);
            if (!Far.near(key, bx, bz)) assertFalse(FarUnsure.near(key, bx, bz));
        }
    }

    @Test void answersEvictionsAndLostPlansChangeWhatIsUnsure() {
        var unsure = new FarUnsure();
        var held = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<String>();
        var meshed = new LongOpenHashSet();
        long a = Far.key(2, 1, 1), b = Far.key(2, 2, 1), c = Far.key(2, 3, 1);
        var batch = new FarPlanColumns<String>();
        for (long key : new long[] {a, b, c}) { batch.set(key, "x", true); batch.answered(key, true); }
        batch.apply(held, meshed, unsure);
        assertEquals(0, unsure.size());
        unsure.stood(held.keySet(), new int[] {5_000_000, 0});
        assertEquals(3, unsure.size());
        batch = new FarPlanColumns<>();
        batch.answered(a, true);
        // Sent before the player went away: the server may have forgotten it since.
        batch.answered(b, false);
        batch.set(c, null, false);
        batch.apply(held, meshed, unsure);
        assertFalse(unsure.ask(a, true, 0, 0));
        assertTrue(unsure.ask(b, true, 0, 0));
        assertEquals(1, unsure.size());
        batch = new FarPlanColumns<>();
        batch.whole();
        batch.set(a, "x", true);
        batch.set(b, "x", true);
        batch.apply(held, meshed, unsure);
        assertTrue(unsure.ask(a, false, 0, 0), "an answer may have been lost with the plan that failed");
    }

    @Test void columnsHoldTheSameOnlyWhenEverythingInThemIs() {
        var country = new SurfacePacketFixtures.Country(0);
        for (boolean runs : new boolean[] {true, false}) {
            var prints = new LongOpenHashSet();
            for (int i = 0; i < 40; i++) {
                var made = country.column(3, i, 7, runs);
                var again = new SurfacePacketFixtures.Country(0).column(3, i, 7, runs);
                assertEquals(runs, made.packet != null);
                long print = print(made);
                assertEquals(print, print(again));
                assertTrue(prints.add(print));
                again.drops[i]++;
                assertNotEquals(print, print(again), "a drop");
                if (runs) {
                    var edited = made.packet.withEdits(made.packet.revision(), made.packet.revision() + 1,
                            List.of(new io.github.pirut.chunks3.gen.FarSurfacePacket.Edit(3, 2, 5, Blocks.GOLD_BLOCK.defaultBlockState())));
                    assertNotEquals(print, FarContent.print(0, null, new char[256], edited));
                    assertNotEquals(FarContent.print(0, null, new char[256], made.packet), FarContent.print(0, null, new char[256], edited), "a block");
                } else {
                    again.drops[i]--;
                    assertEquals(print, print(again));
                    again.sections.get(0).setBlockState(i & 15, 3, 9, Blocks.GOLD_BLOCK.defaultBlockState(), false);
                    assertNotEquals(print, print(again), "a block");
                }
            }
        }
    }

    private static long print(io.github.pirut.chunks3.gen.FarColumn column) {
        char[] drops = new char[256];
        for (int i = 0; i < 256; i++) drops[i] = (char) column.drops[i];
        return FarContent.print(column.bottom, column.packet != null ? null : column.sections.toArray(LevelChunkSection[]::new), drops, column.packet);
    }

    @Test void theChainOfKeptColumnsHoldsItsOrder() {
        var packet = new SurfacePacketFixtures.Country(0).column(3, 0, 0, true).packet;
        List<FarRenderer.Column> all = new ArrayList<>(), chain = new ArrayList<>();
        for (int i = 0; i < 30; i++) all.add(new FarRenderer.Column(Far.key(3, i, 0), packet.bottom(), null, new char[256], packet, false));
        var kept = new FarKept();
        Random random = new Random(1);
        for (int step = 0; step < 5000; step++) {
            var column = all.get(random.nextInt(all.size()));
            if (chain.remove(column)) kept.remove(column);
            else { chain.add(column); kept.add(column, step); }
            kept.remove(all.stream().filter(other -> !other.kept).findAny().orElse(column));
            chain.removeIf(other -> !other.kept);
            assertEquals(chain.size(), kept.size());
            List<FarRenderer.Column> found = new ArrayList<>();
            for (var at = kept.first(); at != null; at = at.after) found.add(at);
            assertEquals(chain, found);
        }
        kept.clear();
        assertEquals(0, kept.size());
        assertNull(kept.first());
    }

    @Test void aSweepVisitsEveryColumnOnceAFewATime() {
        var sweep = new FarSweep<Integer>();
        List<Integer> all = new ArrayList<>(), seen = new ArrayList<>();
        for (int i = 0; i < 1000; i++) all.add(i);
        sweep.begin(all);
        long[] now = {0};
        int slices = 0;
        for (; sweep.running(); slices++) {
            int before = seen.size();
            sweep.slice(100, () -> now[0] += 60, seen::add);
            assertTrue(seen.size() - before <= 64);
        }
        assertTrue(slices > 10);
        assertEquals(all, seen);
        sweep.begin(all);
        sweep.clear();
        assertFalse(sweep.running());
    }

    @Test void aColumnGoneBackToHasItsPlaceAndIsFoundWithoutTheMap() {
        record Held(long key) {}
        var map = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Held>();
        int[] lookups = {0};
        var places = new FarPlaces<Held>(Held::key, key -> { lookups[0]++; return map.get(key); }, held -> true, held -> 0, (held, tick) -> {});
        Held here = new Held(Far.key(4, 3, 3)), there = new Held(Far.key(4, 3 + 256, 3));
        for (Held held : List.of(here, there)) { map.put(held.key, held); places.add(held); }
        assertSame(there, places.get(there.key));
        assertEquals(0, lookups[0], "the one in use is found directly");
        assertSame(here, places.get(here.key));
        assertEquals(1, lookups[0]);
        places.front(here);
        assertSame(here, places.get(here.key));
        assertTrue(places.meshed(4, 3, 3) && places.has(4, 3, 3));
        assertEquals(1, lookups[0]);
        assertSame(there, places.get(there.key));
        assertTrue(places.crowded(4, 3, 3));
    }
}
