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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
        return trip.columns.values().stream().filter(column -> !wanted.contains(column.key)).mapToLong(column -> column.ownBytes + column.copies + column.bytes).sum();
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

    /**
     * Asked for at home, on its way while the player goes off, far enough for the server to forget, and arriving once
     * the player is home again: it is from before what was built meanwhile, and says nothing of what the server knows.
     */
    @ParameterizedTest @ValueSource(ints = {3000, AWAY}) void anAnswerOnItsWayWhileThePlayerWasGoneIsNotTheLastWord(int step) throws Exception {
        long key = Far.key(1, 6, 0);
        trip.go(0, 0);
        trip.settle(3000);
        // Off and back, so that all is asked for once more.
        fly(step, 3);
        trip.ticks(400);
        assertFalse(trip.sent().contains(key));
        fly(-step, 3);
        trip.installing = false;
        for (int i = 0; i < 500 && !trip.sent().contains(key); i++) trip.tick(1, 1_000_000);
        assertTrue(trip.sent().contains(key) && trip.requested.containsKey(key), "sent, and not here yet");
        fly(step, 3);
        trip.ticks(220);
        assertFalse(trip.sent().contains(key));
        build(13, 1);
        trip.ticks(20);
        fly(-step, 3);
        trip.installing = true;
        trip.settle(3000);
        for (int i = 0; i < 300 && !gold(key); i++) trip.tick(1, 1_000_000);
        assertTrue(gold(key));
        assertTrue(trip.sent().contains(key));
        trip.ticks(1500);
        trip.settle(3000);
        trip.asked.clear();
        trip.ticks(300);
        assertEquals(0, trip.asked.size(), "and it is not asked for for ever");
    }

    /** In steps, the first shorter than {@link FarRenderer#leaveBehind} takes for a jump. */
    private void fly(int step, int steps) throws Exception {
        for (int i = 0; i < steps; i++) {
            trip.go(trip.bx + step, 0);
            trip.tick(1, 1_000_000);
        }
    }

    /** A replay recorded from a snapshot has only what is sent after it, besides what is in it. */
    @Test void whatASnapshotForAReplayLeavesOutIsAskedForAgain() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        trip.go(3000, 0);
        trip.settle(3000);
        trip.ticks(1400);
        var left = new LongOpenHashSet();
        for (var column : trip.columns.values()) if (column.kept) left.add(column.key);
        var sure = new LongOpenHashSet(left);
        sure.removeAll(((FarPlanHeld) trip.get("plannerHeld")).unsure.marked());
        assertTrue(sure.size() > 100, sure.size() + " left behind that the server still counts on");
        trip.renderer.snapshot(packet -> {});
        trip.asked.clear();
        trip.go(0, 0);
        trip.settle(3000);
        trip.ticks(20);
        trip.settle(3000);
        for (long key : left) if (((LongOpenHashSet) trip.get("wantedKeys")).contains(key)) assertTrue(trip.asked.contains(key));
    }

    @Test void aSmallBudgetKeepsTheCoarserLevelsOfAViewWhole() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        long view = keptBytes(trip.columns.keySet());
        trip.set("keep", new FarKeepBudget(view * 6 / 10));
        trip.go(AWAY, 0);
        trip.settle(3000);
        trip.ticks(200);
        assertTrue(keptBytes() > view / 2, keptBytes() + " of " + view);
        var own = FarTrip.view(0, 0);
        int drawable = trip.drawable(own, 0, 0);
        assertTrue(drawable * 100 >= 50 * own.size(), drawable + " of " + own.size());
        // All of the levels from some one up, and none below.
        int[] held = new int[Far.MAX_LEVEL + 1], all = new int[Far.MAX_LEVEL + 1];
        for (long key : own) {
            all[Far.level(key)]++;
            if (trip.columns.containsKey(key)) held[Far.level(key)]++;
        }
        int partly = 0;
        for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) {
            if (held[level] > 0 && held[level] < all[level]) partly++;
            if (level > Far.MIN_LEVEL && held[level - 1] > 0) assertEquals(all[level], held[level]);
        }
        assertTrue(partly <= 1);
    }

    private long keptBytes(it.unimi.dsi.fastutil.longs.LongSet of) {
        return trip.columns.values().stream().filter(column -> of.contains(column.key)).mapToLong(column -> column.ownBytes + column.copies + column.bytes).sum();
    }

    /** The same, for columns whose answers were here already when the snapshot was made, and put in only after it. */
    @Test void whatWaitedToBePutInAtASnapshotIsAskedForAgain() throws Exception {
        trip.go(0, 0);
        trip.settle(3000);
        trip.ticks(1300);
        var view = FarTrip.view(0, 0);
        trip.go(3000, 0);
        trip.settle(3000);
        trip.ticks(1400);
        var left = new LongOpenHashSet();
        for (long key : view) if (trip.columns.get(key).kept) left.add(key);
        assertTrue(left.size() > 100);
        // As if asked for again just before.
        var asks = (FarAsks) trip.get("asks");
        asks.asked(new it.unimi.dsi.fastutil.longs.LongArrayList(left), trip.ticks);
        trip.renderer.snapshot(packet -> {});
        var changed = (FarPlanColumns<?>) trip.get("changedColumns");
        for (long key : left) changed.answered(key, asks.answered(key, trip.ticks));
        trip.asked.clear();
        trip.go(0, 0);
        trip.settle(3000);
        trip.ticks(30);
        trip.settle(3000);
        for (long key : left) assertTrue(trip.asked.contains(key));
    }

    /** All of a view wanted again and none of it woken yet, as in the tick a player comes home with no room to spare. */
    @Test void takingAWholeViewBackIntoUseIsSharedOutOverTicks() throws Exception {
        loadAndLeave();
        int before = kept().size();
        assertTrue(before > 4 * 512);
        trip.set("wantedKeys", new LongOpenHashSet(trip.columns.keySet()));
        trip.set("keep", new FarKeepBudget(0));
        trip.set("ticks", ++trip.ticks);
        trip.renderer.evictSlice();
        int woken = before - kept().size();
        assertTrue(woken > 0 && woken <= 4 * 512, woken + " in one tick");
        assertEquals(before, kept().size() + woken);
    }

    @Test void aColumnLeftAgainBeforeItWasWokenStaysLaidBy() throws Exception {
        loadAndLeave();
        int before = kept().size();
        var waking = (it.unimi.dsi.fastutil.longs.LongArrayList) trip.get("waking");
        waking.addAll(FarTrip.view(0, 0));
        trip.tick(1, 0);
        assertTrue(waking.isEmpty() || waking.size() < FarTrip.view(0, 0).size());
        assertEquals(before, kept().size());
    }

    /** Shader packs that clip water by height have it kept in Java's memory too. */
    @Test void copiesOfWaterCount() throws Throwable {
        loadAndLeave();
        var column = kept().first();
        var water = FarRendererFixture.hollow(FarWaterBuffers.Mesh.class);
        FarRendererFixture.set(FarWaterBuffers.Mesh.class, water, "cpuVertices", new byte[5000]);
        column.water = water;
        assertEquals(5000, column.waterCopies());
        long before = tracked();
        java.lang.invoke.MethodHandles.privateLookupIn(FarRenderer.class, java.lang.invoke.MethodHandles.lookup())
                .findVirtual(FarRenderer.class, "copied", java.lang.invoke.MethodType.methodType(void.class, FarRenderer.Column.class, int.class))
                .invoke(trip.renderer, column, column.waterCopies());
        assertEquals(before + 5000, tracked());
        assertEquals(keptBytes(), tracked());
        column.water = null;
        trip.call("evict", column);
        assertEquals(keptBytes(), tracked());
        assertEquals(0L, trip.get("copyBytes"));
    }

    /** What the renderer counts as kept. */
    private long tracked() throws Exception {
        return (long) trip.get("ownBytes") + (long) trip.get("copyBytes") + (long) trip.get("vertexBytes") - (long) trip.get("wantedBytes");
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
            assertEquals(now, tracked(), "counted right at every tick, plans being made meanwhile");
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
        assertEquals(keptBytes(), tracked());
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

    @Test void nothingIsKeptWhereThePlayerSaysSo() {
        String before = System.getProperty("chunks3.far.keepMb");
        try {
            System.setProperty("chunks3.far.keepMb", "0");
            assertEquals(0, FarKeepBudget.here().bytes());
            System.setProperty("chunks3.far.keepMb", "20");
            assertEquals(20 << 20, FarKeepBudget.here().bytes());
        } finally {
            if (before == null) System.clearProperty("chunks3.far.keepMb");
            else System.setProperty("chunks3.far.keepMb", before);
        }
    }

    @Test void aColumnIsUnsureOnceItWasFarAwayUntilItsAnswer() {
        var unsure = new FarUnsure();
        long key = Far.key(3, 0, 0);
        var held = new LongOpenHashSet(new long[] {key});
        int width = Far.width(3), edge = FarUnsure.reach(3) * width;
        unsure.stood(held, new int[] {1, 0, 0, 2, edge, 0});
        assertFalse(unsure.ask(key, true, 0, 0), "never out of the server's sight");
        // Only passed through, between two plans.
        unsure.stood(held, new int[] {3, 0, 0, 4, edge + width, 0, 5, 0, 0});
        assertFalse(unsure.ask(key, false, edge + width, 0), "not while it is far, still looked at through a zoom");
        assertTrue(unsure.ask(key, false, 0, 0));
        assertTrue(unsure.ask(key, false, 0, 0), "until it comes");
        unsure.answered(key, 5);
        assertFalse(unsure.ask(key, true, 0, 0));
        // Zoomed in on again after a while: asked for from afar, once.
        unsure.stood(held, new int[] {6, 2 * edge, 0});
        assertTrue(unsure.ask(key, true, 2 * edge, 0));
        unsure.answered(key, 7);
        unsure.stood(held, new int[] {8, 2 * edge, 0});
        assertFalse(unsure.ask(key, false, 2 * edge, 0));
        assertTrue(unsure.ask(key, false, 0, 0), "and again on going there");
    }

    /** Level 0, 3,600 blocks off and back in steps no longer than a jump, the first answer coming only then. */
    @Test void anAnswerToARequestFromBeforeTheColumnWasFarMakesNothingSure() {
        var unsure = new FarUnsure();
        long key = Far.key(0, 20, 0);
        var held = new LongOpenHashSet(new long[] {key});
        unsure.stood(held, new int[] {10, 0, 0});
        unsure.stood(held, new int[] {20, 3600, 0});
        unsure.stood(held, new int[] {30, 0, 0});
        assertTrue(unsure.ask(key, false, 0, 0));
        unsure.answered(key, 15);
        assertEquals(1, unsure.size());
        assertTrue(unsure.ask(key, false, 0, 0), "asked for again");
        unsure.answered(key, 31);
        assertEquals(0, unsure.size());
        // Not held when it was asked for, and unsure from the start.
        long other = Far.key(0, 21, 0);
        unsure.answered(other, 15);
        assertTrue(unsure.ask(other, false, 0, 0));
    }

    @Test void longAgoIsNotKnownAndSoNotTrusted() {
        var unsure = new FarUnsure();
        long key = Far.key(3, 0, 0);
        for (int tick = 0; tick < 20_000; tick++) unsure.stood(new LongOpenHashSet(), new int[] {tick, tick & 63, 0});
        unsure.answered(key, 5);
        assertEquals(1, unsure.size());
        unsure.answered(key, 19_990);
        assertEquals(0, unsure.size());
    }

    /** Asked for from afar, by an old list or a zoomed view: the server forgets it at once, near as the player may be when it comes. */
    @Test void whatWasAskedForFromAfarIsNotSureOnComingHome() {
        var unsure = new FarUnsure();
        long key = Far.key(1, 6, 0);
        var held = new LongOpenHashSet(new long[] {key});
        unsure.stood(held, new int[] {10, 0, 0, 20, 20_000, 0, 31, 0, 0});
        unsure.answered(key, 21);
        assertEquals(1, unsure.size());
        assertTrue(unsure.ask(key, false, 0, 0));
        unsure.answered(key, 32);
        assertEquals(0, unsure.size());
    }

    /** Standing still far off, asked for at 191, forgotten by the server at 200, off home at 201. */
    @Test void aPlaceStoodAtLastsUntilThePlayerLeavesIt() {
        var unsure = new FarUnsure();
        long key = Far.key(1, 6, 0);
        var held = new LongOpenHashSet(new long[] {key});
        for (int tick = 10; tick <= 200; tick += 10) unsure.stood(held, new int[] {tick, 20_000, 0});
        unsure.stood(held, new int[] {201, 0, 0});
        unsure.answered(key, 191);
        assertEquals(1, unsure.size());
    }

    /** Whatever order they come in, and whichever never do, none is taken for a newer request than its own. */
    @Test void anAnswerIsNeverTakenForANewerRequestThanItsOwn() {
        int[] sent = {100, 301, 502, 703};
        int[][] orders = new int[24][];
        int n = 0;
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) for (int c = 0; c < 4; c++)
            if (a != b && a != c && b != c) orders[n++] = new int[] {a, b, c, 6 - a - b - c};
        assertEquals(24, n);
        for (int[] order : orders) for (int lost = 0; lost < 16; lost++) {
            var asks = new FarAsks();
            for (int tick : sent) asks.asked(it.unimi.dsi.fastutil.longs.LongLists.singleton(1), tick);
            int came = 0;
            for (int i : order) {
                if ((lost & 1 << i) != 0) continue;
                int taken = asks.answered(1, 710);
                assertTrue(taken <= sent[i] && taken != FarAsks.NONE, taken + " for " + sent[i]);
                came++;
            }
            assertEquals(came < 4, asks.recent(1, FarAsks.LONGEST, 710));
            if (came == 4) assertEquals(0, asks.size());
            // Those lost stop counting once a minute old: the next answer is taken for its own request.
            int later = 703 + FarAsks.LONGEST + 1;
            asks.asked(it.unimi.dsi.fastutil.longs.LongLists.singleton(1), later);
            assertEquals(later, asks.answered(1, later + 5));
            assertEquals(FarAsks.NONE, asks.answered(1, later + 5));
        }
    }

    /**
     * At the usual sharpness, home from afar, off again while it is still being asked for, and home again just after
     * the server has forgotten what is far, which it does every 200 ticks: twelve such trips. A plan takes a few ticks,
     * so the old list is asked from for a while after leaving, and what is sent then comes only once the player is back.
     */
    @ParameterizedTest @ValueSource(ints = {9_000, 20_000}) void noTripLeavesAColumnSureThatTheServerForgot(int far) throws Exception {
        Far.detail(detail);
        trip.go(0, 0);
        trip.settle(3000);
        trip.planTicks = 4;
        var wrong = new it.unimi.dsi.fastutil.ints.IntArrayList();
        int fromAfar = 0;
        for (int turn = 0; turn < 12; turn++) {
            int home = 6 + turn, away = 5 + turn % 4;
            trip.go(far, 0);
            do trip.tick(1, 0); while (trip.ticks % 200 != 202 - away - home);
            trip.go(0, 0);
            trip.ticks(home);
            trip.go(far, 0);
            trip.asked.clear();
            trip.ticks(3);
            for (long key : trip.asked) if (!Far.near(key, far, 0)) fromAfar++;
            trip.installing = false;
            trip.ticks(away - 3);
            trip.go(0, 0);
            trip.ticks(8);
            trip.installing = true;
            trip.ticks(30);
            var marked = ((FarPlanHeld) trip.get("plannerHeld")).unsure.marked();
            var sent = trip.sent();
            int sure = 0, falsely = 0;
            for (long key : (LongOpenHashSet) trip.get("wantedKeys")) {
                if (!trip.columns.containsKey(key) || marked.contains(key)) continue;
                sure++;
                if (!sent.contains(key)) falsely++;
            }
            assertTrue(sure > 5_000, sure + " sure");
            wrong.add(falsely);
        }
        assertTrue(fromAfar > 500, fromAfar + " asked for from afar");
        assertEquals(it.unimi.dsi.fastutil.ints.IntList.of(new int[12]), wrong, "falsely sure, by trip");
    }

    /** One asked for again only for its place in the server's queue counts as asked for twice: both may be answered. */
    @Test void everyRequestSentIsAccountedFor() throws Exception {
        trip.installing = false;
        trip.go(0, 0);
        trip.ticks(45);
        var times = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        for (long key : trip.asked) times.addTo(key, 1);
        assertTrue(trip.asked.size() > times.size() + 100, "some more than once");
        var asks = (FarAsks) trip.get("asks");
        for (var entry : times.long2IntEntrySet()) {
            for (int i = 0; i < entry.getIntValue(); i++) assertTrue(asks.answered(entry.getLongKey(), trip.ticks) != FarAsks.NONE);
            assertEquals(FarAsks.NONE, asks.answered(entry.getLongKey(), trip.ticks));
        }
    }

    /** A server that has gone quiet: each is asked for once before any is a second time. */
    @Test void whatTheServerNeverSendsIsNotAskedForTwiceBeforeTheRestOnce() throws Exception {
        loadAndLeave();
        var asked = new it.unimi.dsi.fastutil.longs.LongArrayList();
        trip.set("server", (java.util.function.Consumer<net.minecraft.network.protocol.common.custom.CustomPacketPayload>) payload -> {
            if (payload instanceof io.github.pirut.chunks3.net.CubePayloads.FarRequest request) asked.addElements(asked.size(), request.keys());
        });
        trip.go(0, 0);
        trip.ticks(1700);
        int all = new LongOpenHashSet(asked).size();
        assertTrue(all > 900 && asked.size() >= 2 * all, asked.size() + " times " + all);
        assertEquals(all, new LongOpenHashSet(asked.subList(0, all)).size());
    }

    /** What is missing has three quarters of the window as it is now, however many went out to ask again while it was larger. */
    @Test void requestsForHeldLandLeaveRoomInAWindowGrownSmaller() throws Exception {
        loadAndLeave();
        var again = (FarAgain) trip.get("again");
        var keys = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int i = 0; i < 1024; i++) keys.add(Far.key(1, 1_000 + i, 9));
        var out = new it.unimi.dsi.fastutil.longs.LongArrayList();
        again.plan(keys);
        again.next(1024, 4096, key -> false, out);
        assertEquals(1024, out.size());
        for (long key : out) trip.requested.put(key, trip.ticks);
        var plan = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int i = 0; i < 2000; i++) plan.add(Far.key(1, 5_000 + i, 9));
        trip.set("plan", plan);
        trip.set("planned", 0);
        trip.set("replanned", false);
        trip.set("inFlight", new FarRequestWindow(512, 512));
        trip.asked.clear();
        java.lang.invoke.MethodHandle request = java.lang.invoke.MethodHandles.privateLookupIn(FarRenderer.class, java.lang.invoke.MethodHandles.lookup())
                .findVirtual(FarRenderer.class, "request", java.lang.invoke.MethodType.methodType(void.class));
        try { request.invoke(trip.renderer); }
        catch (Throwable failed) { throw new AssertionError(failed); }
        assertEquals(384, trip.asked.size());
    }

    @Test void aLongReplayDoesNotGatherPlaces() throws Exception {
        FarRendererFixture.game(FarRendererFixture.replay());
        for (int i = 0; i < 5000; i++) {
            trip.go(i * 100, 0);
            trip.stoodAt();
        }
        assertEquals(0, ((it.unimi.dsi.fastutil.ints.IntArrayList) trip.get("stood")).size());
    }

    @Test void askingAgainLeavesRoomForNewLandAndWhatNeverComesGoesLast() {
        var again = new FarAgain();
        var plan = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int i = 0; i < 3000; i++) plan.add(i);
        var came = new LongOpenHashSet();
        int window = 512;
        // The first 600 are never answered; plans follow each other, and requests are let go of at every other one.
        for (int turn = 0; turn < 200 && came.size() < 2400; turn++) {
            var keys = new it.unimi.dsi.fastutil.longs.LongArrayList();
            var left = new it.unimi.dsi.fastutil.longs.LongArrayList(plan);
            left.removeIf((long key) -> came.contains(key));
            again.plan(left);
            assertTrue(again.waiting(window));
            again.next(512, window, key -> false, keys);
            assertTrue(keys.size() <= window / 4 && keys.size() > 0);
            assertFalse(again.waiting(window) && keys.size() == window / 4);
            for (long key : keys) {
                if (key < 600) again.letGo(key, true, turn);
                else { again.answered(key); came.add(key); }
            }
        }
        assertEquals(2400, came.size());
    }

    /** The server forgets by {@link Far#near}: wherever it would, the column is unsure here, a little earlier. */
    @Test void whatTheServerForgetsIsAlwaysUnsure() {
        Random random = new Random(3);
        for (int i = 0; i < 100_000; i++) {
            int level = random.nextInt(Far.MAX_LEVEL + 1), bx = random.nextInt(4_000_000) - 2_000_000, bz = random.nextInt(4_000_000) - 2_000_000;
            long key = Far.key(level, Far.column(bx, level) + random.nextInt(500) - 250, Far.column(bz, level) + random.nextInt(500) - 250);
            if (!Far.near(key, bx, bz)) assertFalse(FarUnsure.near(key, bx, bz));
            // And so it is for as long as a fast flight takes to tell the server.
            if (!Far.near(key, bx + 1000, bz)) assertFalse(FarUnsure.near(key, bx, bz));
        }
    }

    @Test void answersEvictionsAndLostPlansChangeWhatIsUnsure() {
        var known = new FarPlanHeld();
        var unsure = known.unsure;
        var held = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<String>();
        var meshed = new LongOpenHashSet();
        long a = Far.key(2, 1, 1), b = Far.key(2, 2, 1), c = Far.key(2, 3, 1);
        var batch = new FarPlanColumns<String>();
        for (long key : new long[] {a, b, c}) {
            batch.set(key, "x", true);
            batch.grew(key, 100, 1);
            batch.answered(key, 1);
        }
        assertEquals(200, batch.bytes(new LongOpenHashSet(new long[] {a, b})));
        assertEquals(2, batch.columns(new LongOpenHashSet(new long[] {a, b})));
        batch.apply(held, meshed, known, new int[] {1, 0, 0}, 2);
        assertEquals(0, unsure.size());
        batch = new FarPlanColumns<>();
        batch.apply(held, meshed, known, new int[] {10, 5_000_000, 0, 20, 0, 0}, 20);
        assertEquals(3, unsure.size());
        batch = new FarPlanColumns<>();
        batch.answered(a, 20);
        // Asked for before the player went away: the server may have forgotten it since.
        batch.answered(b, 5);
        batch.set(c, null, false);
        batch.grew(c, -100, -1);
        batch.grew(a, 50, 0);
        batch.kept(b, true);
        batch.apply(held, meshed, known, new int[] {30, 0, 0}, 30);
        assertFalse(unsure.ask(a, true, 0, 0));
        assertTrue(unsure.ask(b, true, 0, 0));
        assertEquals(1, unsure.size());
        assertEquals(150, known.bytes.get(a));
        assertFalse(known.bytes.containsKey(c));
        assertTrue(known.kept.contains(b));
        batch = new FarPlanColumns<>();
        // Received before the snapshot and put in after it.
        batch.left(b, 31);
        batch.answered(b, 31);
        batch.apply(held, meshed, known, new int[] {32, 0, 0}, 32);
        assertTrue(unsure.ask(b, true, 0, 0), "left out of a snapshot, whatever came before");
        unsure.answered(b, 33);
        assertFalse(unsure.ask(b, true, 0, 0));
        batch = new FarPlanColumns<>();
        batch.grew(a, 7, 0);
        batch.whole();
        batch.set(a, "x", true);
        batch.grew(a, 150, 1);
        batch.set(b, "x", true);
        batch.apply(held, meshed, known, new int[] {40, 0, 0}, 40);
        assertEquals(150, known.bytes.get(a));
        assertTrue(unsure.ask(a, false, 0, 0), "an answer may have been lost with the plan that failed");
        unsure.answered(a, 39);
        assertTrue(unsure.ask(a, false, 0, 0), "nor is it known where the player was until then");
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
