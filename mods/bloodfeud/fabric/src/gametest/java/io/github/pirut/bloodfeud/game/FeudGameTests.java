package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import io.github.pirut.bloodfeud.game.camp.CampBuilder;
import io.github.pirut.bloodfeud.game.camp.SiteFinder;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

/**
 * Blood Feud in the real game (Fabric GameTest): `./gradlew :bloodfeud:fabric:runGametest`. The server is the
 * headless game-test server: no player, no window.
 */
public final class FeudGameTests implements FabricGameTest {
    /** Lets a test run for a few minutes of game time: a settlement is put up block by block. */
    private static final int MINUTES = 20 * 60;

    /**
     * AC-24 (in one server's life): a pack's camp is being built by its crew; the crew is lost; the server's Blood Feud
     * state is then saved, thrown away and loaded again from what was saved, as at a restart. The build must keep the
     * steps it had done each time, never go back, and finish.
     * <p>
     * The game-test server has no player, and a site nobody can see is built off screen, at once and with no crew. So
     * the test stands in for a player watching the site ({@link CampBuilder#setSight}): it is "seen" while the crew
     * builds, also by the crew the restart brings, and the watcher only looks away once every step was done in view,
     * so that the steps the crew had to leave for later (deferred) go up off screen, as they do for a player who
     * leaves.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 15 * MINUTES, batch = "works")
    public void worksSurviveLosingTheCrewAndARestart(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        BloodFeud.config().buildCamps = true;
        BloodFeud.config().campBlocksPerMinute = 120; // slow enough to catch it part way
        Live live = Live.get(server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(40, 0, 40); // clear of the test's own box
        boolean[] watching = {true};
        // Only this test's site counts as watched; any other site is seen as it would be (by players: none here).
        CampBuilder.Sight sight = (s, l, origin, r) -> (watching[0] && origin.getX() == c.getX() && origin.getZ() == c.getZ())
                || CampBuilder.seenByPlayer(s, l, origin, r);
        live.campBuilder().setSight(sight);
        // A player watching also makes the ground round them tick (their simulation distance): without that a crew
        // can't walk and is never hired. The watcher keeps the site's chunks ticking the same way.
        watch(level, c, true);
        Pack pack = live.bridgePack(Family.ILLAGERS, c.getX(), c.getZ(), 2, 8);
        level.getChunk(c.getX() >> 4, c.getZ() >> 4);
        Integer y = SiteFinder.findSurfaceY(level, c.getX(), c.getZ());
        if (y == null) {
            live.campBuilder().setSight(CampBuilder::seenByPlayer);
            watch(level, c, false);
            h.fail("no surface for the camp at " + c);
        }
        pack.siteSet = true;
        pack.siteX = c.getX();
        pack.siteY = y;
        pack.siteZ = c.getZ();
        pack.siteFacing = 0;
        UUID id = pack.id;
        int[] phase = {0};
        int[] seen = {0};      // the most steps seen done so far: the build must never go below it
        int[] atStep = {0};    // steps done when the crew was lost, and at the restart
        int[] crewFrom = {-1}; // steps done when the first crew was first seen at the site
        h.onEachTick(() -> {
            Live l = Live.get(server);
            try {
                Pack p = l.feud().pack(id);
                if (p == null) h.fail("the pack is gone");
                int done = p.works == null ? (p.builtTier >= 1 ? Integer.MAX_VALUE : 0) : p.works.done;
                if (p.works != null) {
                    if (done < seen[0]) h.fail("the build went back from " + seen[0] + " to " + done + " steps (phase " + phase[0] + ")");
                    seen[0] = done;
                }
                switch (phase[0]) {
                    case 0 -> { // the crew gets going
                        // Steps with nothing to place (air where air belongs) are passed over at once, before any
                        // builder is hired: only steps done once the crew is there show it building.
                        if (p.works == null ? p.builtTier >= 1 : p.works.done >= p.works.total) {
                            h.fail("the works got to the end before any crew was there to lose");
                        }
                        if (p.works != null && crewNear(l, level, c) > 0) {
                            if (crewFrom[0] < 0) crewFrom[0] = p.works.done;
                            if (p.works.done >= crewFrom[0] + 5) {
                                int lost = 0;
                                for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(c).inflate(64))) {
                                    if (l.campBuilder().isBuilder(m.getUUID())) {
                                        m.discard();
                                        lost++;
                                    }
                                }
                                if (lost == 0) h.fail("works had begun with no crew to lose");
                                atStep[0] = p.works.done;
                                BloodFeud.LOG.info("[gametest] crew of {} came at step {}; {} lost at step {} of {}",
                                        p.title(), crewFrom[0], lost, atStep[0], p.works.total);
                                phase[0] = 1;
                            }
                        }
                    }
                    case 1 -> { // a new crew picks up from where the last one stopped
                        if (p.works == null || p.works.done >= p.works.total) h.fail("the works got to the end before the restart");
                        if (p.works.done > atStep[0] + 3 && crewNear(l, level, c) > 0) {
                            atStep[0] = p.works.done;
                            BloodFeud.LOG.info("[gametest] a new crew got the works to step {}; restarting", atStep[0]);
                            restart(server, l);
                            Live after = Live.get(server);
                            after.campBuilder().setSight(sight); // the new server life's builder: the site is still watched
                            Pack q = after.feud().pack(id);
                            if (q == null || q.works == null) h.fail("the works were lost at the restart");
                            if (q.works.done != atStep[0]) h.fail("after the restart the works were at " + q.works.done + ", not " + atStep[0]);
                            BloodFeud.LOG.info("[gametest] after the restart the works are at step {} of {}", q.works.done, q.works.total);
                            phase[0] = 2;
                        }
                    }
                    case 2 -> { // the crew of the new server life carries on in view, through every step
                        if (p.works == null) {
                            if (p.builtTier >= SettlementTier.CAMP.level) finish(h, l, watching, level, c);
                        } else if (p.works.done > atStep[0] && p.works.done >= p.works.total) {
                            watching[0] = false; // all done in view but what was left for later: the watcher leaves
                            watch(level, c, false);
                            BloodFeud.LOG.info("[gametest] every step done in view ({} of {}); {} deferred left, the watcher leaves",
                                    p.works.done, p.works.total, p.works.deferred.size());
                            phase[0] = 3;
                        }
                    }
                    case 3 -> { // and it finishes
                        if (p.works == null && p.builtTier >= SettlementTier.CAMP.level) finish(h, l, watching, level, c);
                    }
                    default -> {
                    }
                }
            } catch (RuntimeException e) {
                watching[0] = false;
                watch(level, c, false);
                Live.get(server).campBuilder().setSight(CampBuilder::seenByPlayer);
                throw e;
            }
        });
    }

    /** Keeps the chunks round a site ticking, entities included, as a player standing there does (or stops). */
    private static void watch(ServerLevel level, BlockPos site, boolean on) {
        int r = (SettlementTier.CAMP.radius + 24 + 15) >> 4; // the crew keeps within the radius and 12 more
        for (int x = (site.getX() >> 4) - r; x <= (site.getX() >> 4) + r; x++) {
            for (int z = (site.getZ() >> 4) - r; z <= (site.getZ() >> 4) + r; z++) level.setChunkForced(x, z, on);
        }
    }

    /** How many of the pack's builders (this server life's) are at the site. */
    private static int crewNear(Live live, ServerLevel level, BlockPos site) {
        int n = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(site).inflate(64))) {
            if (m.isAlive() && live.campBuilder().isBuilder(m.getUUID())) n++;
        }
        return n;
    }

    private static void finish(GameTestHelper h, Live live, boolean[] watching, ServerLevel level, BlockPos site) {
        BloodFeud.LOG.info("[gametest] the camp is finished");
        watching[0] = false;
        watch(level, site, false);
        live.campBuilder().setSight(CampBuilder::seenByPlayer);
        h.succeed();
    }

    /**
     * What a server restart does to Blood Feud, short of the process: its state is saved as on disk, everything alive
     * (the Live, its builders' jobs, tickets and crews) is thrown away, and the state is loaded back from what was saved.
     */
    private static void restart(MinecraftServer server, Live live) {
        CompoundTag saved = live.data().save(new CompoundTag(), server.registryAccess());
        Live.stopped();
        FeudData back = FeudData.load(saved, server.registryAccess());
        server.overworld().getDataStorage().set(FeudData.NAME, back);
        if (Live.get(server).data() != back) throw new IllegalStateException("the reloaded state wasn't picked up");
    }

    /** The strategic layer plays real nights in the game: decisions are made, explained and written down. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200, batch = "scheme")
    public void packsSchemeInTheRealGame(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Live live = Live.get(level.getServer());
        boolean strategyWas = BloodFeud.config().strategy;
        live.configureStrategy(true);
        Feud f = live.feud();
        BlockPos c = h.absolutePos(BlockPos.ZERO);
        Pack a = live.bridgePack(Family.ROTTEN, c.getX() + 300, c.getZ(), 3, 10);
        Pack b = live.bridgePack(Family.BONES, c.getX() - 300, c.getZ(), 2, 4);
        Pack d = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ() + 400, 2, 6);
        live.watchers.add(new Feud.PlayerSpot(new UUID(0xB1D6E, 99), Live.dim(level), c.getX(), c.getZ()));
        try {
            int decided = 0;
            for (int n = 0; n < 8; n++) {
                level.setDayTime(level.getDayTime() + Feud.DAY);
                live.runNight();
                for (Strategist.Decision dec : f.lastDecisions) {
                    decided++;
                    if (dec.why() == null || dec.why().isBlank()) h.fail("a decision without a reason: " + dec);
                }
            }
            if (decided == 0) h.fail("no strategic decision in 8 nights");
            for (Pack p : new Pack[]{a, b, d}) {
                Pack now = f.pack(p.id);
                if (now != null && now.profile == null) h.fail(now.title() + " has no character after 8 nights");
            }
            h.succeed();
        } finally {
            live.watchers.clear();
            live.configureStrategy(strategyWas); // the other batches play by the settings they started with
        }
    }
}
