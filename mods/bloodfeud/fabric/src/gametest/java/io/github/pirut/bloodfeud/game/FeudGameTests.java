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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import io.github.pirut.bloodfeud.feud.strategy.Resource;

import java.util.List;
import java.util.Map;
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

    /**
     * AC-29, AC-30, AC-31 (WORK.md) in one server's life. A settled pack short of ore, with ore and stone at its face,
     * beside a stone outcrop with iron ore in it that a stand-in watcher can see. Its miners must go out, dig at the
     * ore, carry it home (the stores grow by what they carry, nothing else changes), and not change a single block. A
     * miner killed with a load drops it as raw iron and the pack has lost exactly that load. At a restart what the
     * others carry is back at the face, and the miners go out again.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 4 * MINUTES, batch = "mine")
    public void minersDigCarryHomeAndDropWhatTheyCarry(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, campsWas = BloodFeud.config().buildCamps;
        boolean daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        BloodFeud.config().buildCamps = false; // no build, so any changed block would be a miner's
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server); // no night: the face stays as set
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(60, 0, 160);
        CampBuilder.Sight sight = (s, l, origin, r) -> (origin.getX() == c.getX() && origin.getZ() == c.getZ())
                || CampBuilder.seenByPlayer(s, l, origin, r);
        Runnable cleanUp = () -> {
            Live l = Live.get(server);
            l.miners.setSight(CampBuilder::seenByPlayer);
            forceAround(level, c, Miners.FAR + 16, false);
            l.configureStrategy(strategyWas);
            BloodFeud.config().buildCamps = campsWas;
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        live.miners.setSight(sight);
        forceAround(level, c, Miners.FAR + 16, true);
        Integer y = SiteFinder.findSurfaceY(level, c.getX(), c.getZ());
        if (y == null) {
            cleanUp.run();
            h.fail("no surface at " + c);
        }
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 2, 9);
        pack.settling = false;
        pack.siteSet = true;
        pack.siteX = c.getX();
        pack.siteY = y;
        pack.siteZ = c.getZ();
        pack.builtTier = 1;
        pack.ruined = false;
        int ore = Resource.ORE.ordinal(), stone = Resource.STONE.ordinal();
        pack.stores[ore] = 0;
        pack.stores[stone] = 9;
        pack.face[ore] = 3.0; // enough for several trips: one to see home, one to be robbed
        pack.face[stone] = 0.5;
        // the outcrop, 10 blocks east of home: a 3 × 3 wall of stone with two iron ore blocks in it
        for (int dz = -1; dz <= 1; dz++) {
            for (int dy = 0; dy <= 2; dy++) {
                boolean iron = dz == 0 && dy <= 1;
                level.setBlockAndUpdate(new BlockPos(c.getX() + 10, y + dy, c.getZ() + dz),
                        (iron ? Blocks.IRON_ORE : Blocks.STONE).defaultBlockState());
            }
        }
        int span = Miners.FAR, low = y - 2, high = y + 4;
        BlockState[] before = new BlockState[(2 * span + 1) * (2 * span + 1) * (high - low + 1)];
        snapshot(level, c, span, low, high, before, null);
        UUID id = pack.id;
        double startHeld = Feud.held(pack, Resource.ORE);
        int[] phase = {0};
        long start = level.getGameTime();
        double[] kill = new double[4]; // ore held before, load, x, z
        h.onEachTick(() -> {
            try {
                Live l = Live.get(server);
                Feud f = l.feud();
                Pack p = f.pack(id);
                if (p == null) h.fail("the pack is gone");
                long t = level.getGameTime() - start;
                switch (phase[0]) {
                    case 0 -> { // AC-29: miners go out
                        if (l.miners.count(id) > 0) {
                            BloodFeud.LOG.info("[gametest] {} sent {} miners after {} ticks", p.title(), l.miners.count(id), t);
                            phase[0] = 1;
                        } else if (t > 400) h.fail("no miner went out in 20 s: " + l.miners.report());
                    }
                    case 1 -> { // AC-29: what they dig reaches the stores, and nothing is made or lost on the way
                        double held = Feud.held(p, Resource.ORE);
                        if (Math.abs(held - startHeld) > 1e-9) h.fail("ore held went from " + startHeld + " to " + held);
                        if (p.stores[ore] > 0) {
                            if (p.face[ore] >= 3.0) h.fail("ore reached the stores without leaving the face");
                            BloodFeud.LOG.info("[gametest] ore home after {} ticks: stores {}, face {}", t, p.stores[ore], p.face[ore]);
                            phase[0] = 2;
                        }
                    }
                    case 2 -> { // AC-30: kill a miner that carries at least half a unit of ore
                        for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(c).inflate(64))) {
                            if (!m.isAlive() || !l.miners.isMiner(m.getUUID())) continue;
                            double load = f.load(p, m.getUUID())[ore];
                            if (load < 0.5) continue;
                            kill[0] = Feud.held(p, Resource.ORE);
                            kill[1] = load;
                            kill[2] = m.getX();
                            kill[3] = m.getZ();
                            m.kill();
                            phase[0] = 3;
                            break;
                        }
                    }
                    case 3 -> { // the load fell where the miner died, and the pack lost exactly that
                        double held = Feud.held(p, Resource.ORE);
                        if (Math.abs(held - (kill[0] - kill[1])) > 1e-9) {
                            h.fail("after the kill the pack holds " + held + " ore, not " + kill[0] + " - " + kill[1]);
                        }
                        int iron = 0;
                        AABB where = new AABB(kill[2] - 3, level.getMinBuildHeight(), kill[3] - 3, kill[2] + 3, level.getMaxBuildHeight(), kill[3] + 3);
                        for (ItemEntity it : level.getEntitiesOfClass(ItemEntity.class, where)) {
                            if (it.getItem().is(Items.RAW_IRON)) iron += it.getItem().getCount();
                        }
                        double want = kill[1] * 2;
                        if (iron < Math.floor(want) || iron > Math.ceil(want) || iron == 0) {
                            h.fail("a miner with " + kill[1] + " ore dropped " + iron + " raw iron");
                        }
                        BloodFeud.LOG.info("[gametest] a miner killed with {} ore dropped {} raw iron", kill[1], iron);
                        String changed = snapshot(level, c, span, low, high, null, before);
                        if (changed != null) h.fail("a block changed round the camp: " + changed);
                        // AC-31: a restart; what the others carry is back at the face, and they go out again
                        double atFace = p.face[ore];
                        for (double[] load : p.loads.values()) atFace += load[ore];
                        restart(server, l);
                        Live after = Live.get(server);
                        after.miners.setSight(sight);
                        Pack q = after.feud().pack(id);
                        if (q == null || !q.loads.isEmpty()) h.fail("loads survived the restart");
                        if (Math.abs(q.face[ore] - atFace) > 1e-9) h.fail("after the restart the face holds " + q.face[ore] + " ore, not " + atFace);
                        phase[0] = 4;
                    }
                    case 4 -> {
                        if (l.miners.count(id) > 0) {
                            String changed = snapshot(level, c, span, low, high, null, before);
                            if (changed != null) h.fail("a block changed round the camp: " + changed);
                            BloodFeud.LOG.info("[gametest] after the restart the miners went out again; {}", l.miners.report());
                            cleanUp.run();
                            h.succeed();
                        }
                    }
                    default -> {
                    }
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * WORK.md, far faces: a settled pack short of ore, with nothing to dig within 40 blocks of home and an outcrop
     * with iron ore 64 blocks out. Its miners must find it, walk there, dig and bring the ore home, changing no block.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 5 * MINUTES, batch = "far")
    public void minersGoFarWhenNothingIsNear(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, campsWas = BloodFeud.config().buildCamps;
        boolean daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        BloodFeud.config().buildCamps = false;
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(400, 0, 400); // clear of the other tests' ground
        CampBuilder.Sight sight = (s, l, origin, r) -> (origin.getX() == c.getX() && origin.getZ() == c.getZ())
                || CampBuilder.seenByPlayer(s, l, origin, r);
        int radius = Miners.FARTHEST + 16;
        Runnable cleanUp = () -> {
            Live l = Live.get(server);
            l.miners.setSight(CampBuilder::seenByPlayer);
            forceAround(level, c, radius, false);
            l.configureStrategy(strategyWas);
            BloodFeud.config().buildCamps = campsWas;
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        live.miners.setSight(sight);
        forceAround(level, c, radius, true);
        Integer y0 = SiteFinder.findSurfaceY(level, c.getX(), c.getZ());
        if (y0 == null) {
            cleanUp.run();
            h.fail("no surface at " + c);
        }
        int y = y0;
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 2, 9);
        pack.settling = false;
        pack.siteSet = true;
        pack.siteX = c.getX();
        pack.siteY = y;
        pack.siteZ = c.getZ();
        pack.builtTier = 1;
        pack.ruined = false;
        int ore = Resource.ORE.ordinal();
        pack.stores[ore] = 0;
        pack.face[ore] = 2.0;
        // a 3 × 3 × 3 block of rock 63 to 65 blocks out, iron ore on the side facing home: far out, faces are looked
        // for one column in three each way, so a natural face (a cliff, a cave mouth) is found and a lone thin one may not
        BlockPos rock = c.offset(64, 0, 0);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    boolean iron = dx == -1 && dz == 0 && dy <= 1;
                    level.setBlockAndUpdate(new BlockPos(rock.getX() + dx, y + dy, rock.getZ() + dz),
                            (iron ? Blocks.IRON_ORE : Blocks.STONE).defaultBlockState());
                }
            }
        }
        int low = y - 2, high = y + 4;
        BlockState[] before = new BlockState[(2 * 8 + 1) * (2 * 8 + 1) * (high - low + 1)];
        snapshot(level, rock, 8, low, high, before, null);
        UUID id = pack.id;
        long start = level.getGameTime();
        boolean[] out = {false};
        h.onEachTick(() -> {
            try {
                Live l = Live.get(server);
                Pack p = l.feud().pack(id);
                if (p == null) h.fail("the pack is gone");
                long t = level.getGameTime() - start;
                if (!out[0] && l.miners.count(id) > 0) {
                    out[0] = true;
                    BloodFeud.LOG.info("[gametest] far: {} sent a miner after {} ticks", p.title(), t);
                }
                if (p.stores[ore] > 0) {
                    String changed = snapshot(level, rock, 8, low, high, null, before);
                    if (changed != null) h.fail("a block changed at the far outcrop: " + changed);
                    BloodFeud.LOG.info("[gametest] far: ore from 64 blocks out reached home after {} ticks (stores {}, face {})",
                            t, p.stores[ore], p.face[ore]);
                    cleanUp.run();
                    h.succeed();
                } else if (t > 5 * MINUTES - 40) {
                    h.fail("no ore came home from 64 blocks out: " + l.miners.report() + " " + l.miners.who());
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * AC-39 (TERRITORY.md): a pack holding 5 x 5 chunks gets a marker on each border chunk, except the one where a
     * player has built (planks across its outer band), and none next to the planks; when its ground shrinks to 3 x 3,
     * the old markers come down, leaving no block of theirs, and the new border gets its own.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 3 * MINUTES, batch = "markers")
    public void bordersAreMarkedAndUnmarked(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(-400, 0, 400);
        int hx = c.getX() >> 4, hz = c.getZ() >> 4;
        Runnable cleanUp = () -> {
            forceAround(level, c, 48, false);
            Live.get(server).configureStrategy(strategyWas);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c, 48, true);
        Pack pack = live.bridgePack(Family.BONES, c.getX(), c.getZ(), 2, 8);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            pack.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        // a player's wall across the outer band of the east border chunk in the middle row
        long blocked = io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + 2, hz);
        Integer y0 = SiteFinder.findSurfaceY(level, c.getX(), c.getZ());
        if (y0 == null) {
            cleanUp.run();
            h.fail("no surface at " + c);
        }
        int y = y0;
        List<BlockPos> planks = new java.util.ArrayList<>();
        for (int x = (hx + 2) * 16 + 6; x <= (hx + 2) * 16 + 15; x++) {
            for (int z = hz * 16; z <= hz * 16 + 15; z += 2) {
                BlockPos at = new BlockPos(x, y, z);
                level.setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
                planks.add(at);
            }
        }
        UUID id = pack.id;
        long start = level.getGameTime();
        int[] phase = {0};
        List<BlockPos> old = new java.util.ArrayList<>();
        h.onEachTick(() -> {
            try {
                Live l = Live.get(server);
                Map<Long, Markers.Marker> m = l.data().markers.getOrDefault("minecraft:overworld", Map.of());
                List<Markers.Marker> ours = m.values().stream().filter(mk -> mk.pack().equals(id)).toList();
                long t = level.getGameTime() - start;
                if (phase[0] == 0) {
                    if (ours.size() < 15) {
                        if (t > 1200) h.fail("only " + ours.size() + " of 15 border markers in 60 s");
                        return;
                    }
                    for (Map.Entry<Long, Markers.Marker> e : m.entrySet()) {
                        if (!e.getValue().pack().equals(id)) continue;
                        if (e.getKey() == blocked) h.fail("a marker went up in the chunk a player built in");
                        BlockPos at = BlockPos.of(e.getValue().pos());
                        for (BlockPos pl : planks) {
                            if (Math.abs(pl.getX() - at.getX()) <= 2 && Math.abs(pl.getZ() - at.getZ()) <= 2) h.fail("a marker by a player's block at " + at);
                        }
                        if (!(level.getBlockState(at.above(2)).getBlock() instanceof net.minecraft.world.level.block.BannerBlock)) {
                            h.fail("no banner on the marker at " + at + ": " + level.getBlockState(at.above(2)));
                        }
                        old.add(at);
                    }
                    BloodFeud.LOG.info("[gametest] markers: {} border markers up after {} ticks", ours.size(), t);
                    // the pack's ground shrinks to 3 x 3
                    Pack p = l.feud().pack(id);
                    p.cells.clear();
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                        p.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
                    phase[0] = 1;
                } else if (phase[0] == 1) {
                    boolean outerGone = ours.stream().allMatch(mk -> {
                        BlockPos at = BlockPos.of(mk.pos());
                        return Math.abs((at.getX() >> 4) - hx) <= 1 && Math.abs((at.getZ() >> 4) - hz) <= 1;
                    });
                    if (!(outerGone && ours.size() == 8)) {
                        if (t > 2400) h.fail("the markers didn't follow the shrunk ground: " + ours.size() + " standing");
                        return;
                    }
                    for (BlockPos at : old) {
                        if (Math.abs((at.getX() >> 4) - hx) <= 1 && Math.abs((at.getZ() >> 4) - hz) <= 1) continue;
                        for (int dy = 0; dy < 3; dy++) {
                            if (!level.getBlockState(at.above(dy)).isAir()) h.fail("a taken-down marker left " + level.getBlockState(at.above(dy)) + " at " + at.above(dy));
                        }
                    }
                    BloodFeud.LOG.info("[gametest] markers: after shrinking, {} markers stand on the new border, the old ones are gone ({} ticks)", ours.size(), t);
                    cleanUp.run();
                    h.succeed();
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * WORKSITES.md, AC-44 (and the game side of AC-46): a farm and a pen on a pack's ground are sited, built with real
     * blocks, show their stock in their barrels, notice what a wreck took and put it back once mended.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 3 * MINUTES, batch = "sites")
    public void worksitesAreBuiltAndMended(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(3000, 0, -3000);
        int hx = c.getX() >> 4, hz = c.getZ() >> 4;
        Runnable cleanUp = () -> {
            forceAround(level, c, 72, false);
            Live.get(server).configureStrategy(strategyWas);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c, 72, true);
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 2, 8);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            pack.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        io.github.pirut.bloodfeud.feud.Worksite farm = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.FARM, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + 3, hz));
        io.github.pirut.bloodfeud.feud.Worksite pen = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.PEN, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx - 3, hz));
        farm.built = 1;
        pen.built = 1;
        pack.worksites.add(farm);
        pack.worksites.add(pen);
        UUID id = pack.id;
        long start = level.getGameTime();
        int[] phase = {0};
        List<BlockPos> broken = new java.util.ArrayList<>();
        h.onEachTick(() -> {
            try {
                long t = level.getGameTime() - start;
                Live l = Live.get(server);
                Pack p = l.feud().pack(id);
                if (phase[0] == 0) {
                    boolean done = true;
                    for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) {
                        List<WorkBlueprint.Step> s = l.works.steps(level, p, w);
                        Works.Placed pl = l.data().worksBuilt.get(w.id);
                        if (s == null || pl == null || pl.done < s.size()) done = false;
                    }
                    if (p.worksites.size() < 2) h.fail("a worksite was given up: " + l.works.report());
                    if (!done) {
                        if (t > 1200) h.fail("not built in 60 s: " + l.works.report());
                        return;
                    }
                    int farmland = 0, crops = 0, fences = 0, banners = 0;
                    for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) {
                        for (WorkBlueprint.Step st : l.works.steps(level, p, w)) {
                            BlockState now = level.getBlockState(st.pos());
                            if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL) continue;
                            if (!st.matches(now)) h.fail("not as built at " + st.pos() + ": " + now + " for " + st.state() + " " + l.works.report());
                            if (now.is(Blocks.FARMLAND)) farmland++;
                            if (st.role() == WorkBlueprint.Role.CROP) crops++;
                            if (now.is(net.minecraft.tags.BlockTags.FENCES)) fences++;
                            if (st.role() == WorkBlueprint.Role.BANNER) banners++;
                        }
                    }
                    if (farmland < 40 || crops < 40 || fences < 40 || banners != 2) {
                        h.fail("farmland " + farmland + ", crops " + crops + ", fences " + fences + ", banners " + banners);
                    }
                    farm.stock[io.github.pirut.bloodfeud.feud.strategy.Resource.FOOD.ordinal()] = 1.0;
                    BloodFeud.LOG.info("[gametest] sites: built in {} ticks: {}", t, l.works.report());
                    phase[0] = 1;
                } else if (phase[0] == 1) {
                    // the barrel shows the farm's stock: 8 wheat for 1.0
                    BlockPos barrel = null;
                    for (WorkBlueprint.Step st : l.works.steps(level, p, farm)) if (st.role() == WorkBlueprint.Role.BARREL) barrel = st.pos();
                    if (!(level.getBlockEntity(barrel) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity be)
                            || Works.count(be, net.minecraft.world.item.Items.WHEAT) != 8) {
                        if (t > 2000) h.fail("the barrel doesn't show the stock");
                        return;
                    }
                    // a wreck: half of the pen's fence goes
                    for (WorkBlueprint.Step st : l.works.steps(level, p, pen)) {
                        if (st.role() == WorkBlueprint.Role.PART && level.getBlockState(st.pos()).is(net.minecraft.tags.BlockTags.FENCES) && broken.size() < 14) {
                            level.setBlock(st.pos(), Blocks.AIR.defaultBlockState(), 3);
                            broken.add(st.pos());
                        }
                    }
                    phase[0] = 2;
                } else if (phase[0] == 2) {
                    if (pen.condition > 0.95) {
                        if (t > 2600) h.fail("the wreck wasn't noticed: condition " + pen.condition);
                        return;
                    }
                    for (BlockPos b : broken) if (!level.getBlockState(b).isAir()) h.fail("put back before it was mended: " + b);
                    BloodFeud.LOG.info("[gametest] sites: wreck noticed, condition {}", pen.condition);
                    l.feud().mended(pen, 1.0); // as a night's repair would, all at once
                    phase[0] = 3;
                } else {
                    long back = broken.stream().filter(b -> level.getBlockState(b).is(net.minecraft.tags.BlockTags.FENCES)).count();
                    if (back < broken.size()) {
                        if (t > 3400) h.fail("only " + back + " of " + broken.size() + " fences put back");
                        return;
                    }
                    BloodFeud.LOG.info("[gametest] sites: mended, all {} fences back after {} ticks", back, t);
                    cleanUp.run();
                    h.succeed();
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * WORKSITES.md, AC-45: in sight, a farmer harvests ripe crops and plants them again (real blocks), a lumberjack fells
     * a natural tree on the pack's ground and plants a sapling where it stood, both carry home what they took, and a
     * pen keeps as many animals as its herd. Nothing else round them changes.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 5 * MINUTES, batch = "workers")
    public void workersWorkTheLand(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(-3000, 0, -3000);
        int hx = c.getX() >> 4, hz = c.getZ() >> 4;
        Runnable cleanUp = () -> {
            forceAround(level, c, 72, false);
            Live l = Live.get(server);
            l.configureStrategy(strategyWas);
            l.workers.setSight(CampBuilder::seenByPlayer);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c, 72, true);
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 2, 12);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            pack.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        io.github.pirut.bloodfeud.feud.Worksite farm = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.FARM, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + 3, hz));
        io.github.pirut.bloodfeud.feud.Worksite pen = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.PEN, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx - 3, hz));
        io.github.pirut.bloodfeud.feud.Worksite camp = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.LUMBER, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + 2, hz + 2));
        for (io.github.pirut.bloodfeud.feud.Worksite w : List.of(farm, pen, camp)) w.built = 1;
        pen.herd = 3;
        pack.worksites.add(farm);
        pack.worksites.add(pen);
        UUID id = pack.id;
        int food = Resource.FOOD.ordinal(), wood = Resource.WOOD.ordinal();
        long start = level.getGameTime();
        int[] phase = {0};
        List<BlockPos> trees = new java.util.ArrayList<>();
        double[] storesAt = new double[2];
        h.onEachTick(() -> {
            try {
                long t = level.getGameTime() - start;
                Live l = Live.get(server);
                Pack p = l.feud().pack(id);
                if (phase[0] == 0) { // the farm and the pen built (unseen, quickly); trees grown by the lumber camp's chunk
                    List<WorkBlueprint.Step> fs = l.works.steps(level, p, farm), ps = l.works.steps(level, p, pen);
                    Works.Placed fp = l.data().worksBuilt.get(farm.id), pp = l.data().worksBuilt.get(pen.id);
                    if (fs == null || ps == null || fp == null || pp == null || fp.done < fs.size() || pp.done < ps.size()) {
                        if (t > 1200) h.fail("not built: " + l.works.report());
                        return;
                    }
                    // natural oaks round the lumber camp's chunk, grown as the world grows them
                    var feature = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE)
                            .getHolderOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.OAK);
                    int cx = (hx + 2) * 16 + 8, cz = (hz + 2) * 16 + 8;
                    for (int[] o : new int[][]{{-5, -4}, {5, -4}, {-5, 5}, {5, 5}, {0, 7}}) {
                        Integer y = SiteFinder.findSurfaceY(level, cx + o[0], cz + o[1]);
                        if (y == null) continue;
                        BlockPos at = new BlockPos(cx + o[0], y, cz + o[1]);
                        if (feature.value().place(level, level.getChunkSource().getGenerator(), level.getRandom(), at)) trees.add(at);
                    }
                    if (trees.size() < 3) h.fail("couldn't grow trees: " + trees.size());
                    p.worksites.add(camp);
                    // ripe crops, and stock to carry
                    for (WorkBlueprint.Step st : fs) {
                        if (st.role() != WorkBlueprint.Role.CROP) continue;
                        BlockState s = level.getBlockState(st.pos());
                        if (s.getBlock() instanceof net.minecraft.world.level.block.CropBlock cb) level.setBlock(st.pos(), cb.getStateForAge(cb.getMaxAge()), 2);
                    }
                    farm.stock[food] = 0.6;
                    pen.stock[food] = 0.3;
                    camp.stock[wood] = 0.8;
                    storesAt[0] = p.stores[food];
                    storesAt[1] = p.stores[wood];
                    l.workers.setSight((sv, lv, o, r) -> true);
                    phase[0] = 1;
                } else if (phase[0] == 1) {
                    Workers ws = l.workers;
                    boolean doneFarm = ws.harvested >= 3 && farm.stock[food] < 0.6 - 0.3, doneWood = ws.felled >= 1;
                    long cows = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,
                            new net.minecraft.world.phys.AABB(BlockPos.of(pen.pos)).inflate(10), e -> e.getTags().contains(Workers.herdTag(pen.id))).size();
                    if (!(doneFarm && doneWood && ws.delivered >= 1 && cows == pen.herd)) {
                        if (t > 4 * 1200) h.fail("workers didn't work: " + ws.report() + " " + l.works.report() + " cows=" + cows);
                        return;
                    }
                    // a felled tree: no log left of it, a sapling at its foot
                    int saplings = 0;
                    for (WorkBlueprint.Step st : l.works.steps(level, p, farm)) {
                        if (st.role() == WorkBlueprint.Role.CROP && !(level.getBlockState(st.pos()).getBlock() instanceof net.minecraft.world.level.block.CropBlock)) {
                            h.fail("a crop wasn't planted again at " + st.pos() + ": " + level.getBlockState(st.pos()));
                        }
                    }
                    for (BlockPos tr : ws.felledAt) {
                        if (level.getBlockState(tr).is(net.minecraft.tags.BlockTags.SAPLINGS)) saplings++;
                        else if (level.getBlockState(tr).is(net.minecraft.tags.BlockTags.LOGS)) h.fail("a felled tree's log still stands at " + tr);
                    }
                    if (saplings < 1) h.fail("no sapling where a tree was felled: " + ws.felledAt);
                    BloodFeud.LOG.info("[gametest] workers: {} | stores food {} -> {}, wood {} -> {} | {} animals in the pen, after {} ticks",
                            ws.report().get(0), storesAt[0], p.stores[food], storesAt[1], p.stores[wood], cows, t);
                    cleanUp.run();
                    h.succeed();
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * WORKSITES.md, AC-46: a player who harvests a pack's ripe crop robs it (the crop's share of the stock) and one who
     * breaks its fence wrecks it; the pack, and every Brute of it, knows who did it.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 2 * MINUTES, batch = "rob")
    public void playersRobAndWreckWorksites(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(3000, 0, 3000);
        int hx = c.getX() >> 4, hz = c.getZ() >> 4;
        Runnable cleanUp = () -> {
            forceAround(level, c, 72, false);
            Live.get(server).configureStrategy(strategyWas);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c, 72, true);
        Pack pack = live.bridgePack(Family.BONES, c.getX(), c.getZ(), 2, 8);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            pack.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        io.github.pirut.bloodfeud.feud.Worksite farm = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.FARM, io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + 3, hz));
        farm.built = 1;
        pack.worksites.add(farm);
        UUID id = pack.id;
        long start = level.getGameTime();
        h.onEachTick(() -> {
            try {
                long t = level.getGameTime() - start;
                Live l = Live.get(server);
                Pack p = l.feud().pack(id);
                List<WorkBlueprint.Step> s = l.works.steps(level, p, farm);
                Works.Placed pl = l.data().worksBuilt.get(farm.id);
                if (s == null || pl == null || pl.done < s.size()) {
                    if (t > 1200) h.fail("not built: " + l.works.report());
                    return;
                }
                ServerPlayer thief = h.makeMockServerPlayerInLevel();
                int food = Resource.FOOD.ordinal();
                farm.stock[food] = 1.0;
                BlockPos crop = null, fence = null;
                for (WorkBlueprint.Step st : s) {
                    if (st.role() == WorkBlueprint.Role.CROP && crop == null) crop = st.pos();
                    if (st.role() == WorkBlueprint.Role.PART && level.getBlockState(st.pos()).is(net.minecraft.tags.BlockTags.FENCES) && fence == null) fence = st.pos();
                }
                if (level.getBlockState(crop).getBlock() instanceof net.minecraft.world.level.block.CropBlock cb) level.setBlock(crop, cb.getStateForAge(cb.getMaxAge()), 2);
                thief.gameMode.destroyBlock(crop);
                if (Math.abs(farm.stock[food] - (1.0 - Workers.HARVEST)) > 1e-9) h.fail("harvesting a ripe crop took " + (1.0 - farm.stock[food]) + " from the stock");
                double grudge = p.playerTies.containsKey(thief.getUUID()) ? p.playerTies.get(thief.getUUID()).grudge : 0;
                if (grudge <= 0) h.fail("the pack doesn't know it was robbed");
                thief.gameMode.destroyBlock(fence);
                if (!(farm.condition < 1)) h.fail("breaking the fence didn't wreck the farm: " + farm.condition);
                if (!(p.playerTies.get(thief.getUUID()).grudge > grudge)) h.fail("the wreck added no grudge");
                boolean remembered = false;
                for (io.github.pirut.bloodfeud.feud.Brute b : l.feud().members(p)) {
                    io.github.pirut.bloodfeud.feud.Relation r = b.relations.get(thief.getUUID());
                    if (r != null && r.memories.stream().anyMatch(m -> m.kind() == io.github.pirut.bloodfeud.feud.Memory.Kind.WRECKED_WORKS)) remembered = true;
                }
                if (!remembered) h.fail("no Brute remembers the wreck");
                BloodFeud.LOG.info("[gametest] rob: stock {} after a ripe crop, condition {} after a fence, grudge {}",
                        farm.stock[food], farm.condition, p.playerTies.get(thief.getUUID()).grudge);
                thief.discard();
                cleanUp.run();
                h.succeed();
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * CRAFTS.md, AC-53 and AC-54: a granary, a tannery, a forge and a watchtower stand built near a settlement, their
     * keepers go to work in sight, and a pack's grunts come out in its kit.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 3 * MINUTES, batch = "crafts")
    public void hallsStandAndGruntsWearTheirKit(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(-3000, 0, 3000);
        int hx = c.getX() >> 4, hz = c.getZ() >> 4;
        Runnable cleanUp = () -> {
            forceAround(level, c, 72, false);
            Live l = Live.get(server);
            l.configureStrategy(strategyWas);
            l.workers.setSight(CampBuilder::seenByPlayer);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c, 72, true);
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 2, 12);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            pack.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        io.github.pirut.bloodfeud.feud.Worksite.Kind[] kinds = {io.github.pirut.bloodfeud.feud.Worksite.Kind.GRANARY,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.TANNERY, io.github.pirut.bloodfeud.feud.Worksite.Kind.FORGE,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.TOWER};
        int[][] at = {{3, 0}, {-3, 0}, {0, 3}, {0, -3}};
        List<io.github.pirut.bloodfeud.feud.Worksite> halls = new java.util.ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            io.github.pirut.bloodfeud.feud.Worksite w = new io.github.pirut.bloodfeud.feud.Worksite(live.feud().nextWorksite++, kinds[i],
                    io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + at[i][0], hz + at[i][1]));
            w.built = 1;
            pack.worksites.add(w);
            halls.add(w);
        }
        UUID id = pack.id;
        long start = level.getGameTime();
        int[] phase = {0};
        h.onEachTick(() -> {
            try {
                long t = level.getGameTime() - start;
                Live l = Live.get(server);
                Pack p = l.feud().pack(id);
                if (phase[0] == 0) {
                    for (io.github.pirut.bloodfeud.feud.Worksite w : halls) {
                        if (!l.works.standing(level, p, w)) {
                            if (t > 1600) h.fail(w.kind + " not built: " + l.works.report());
                            return;
                        }
                    }
                    for (io.github.pirut.bloodfeud.feud.Worksite w : halls) {
                        for (WorkBlueprint.Step st : l.works.steps(level, p, w)) {
                            if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL) continue;
                            if (!st.matches(level.getBlockState(st.pos()))) h.fail(w.kind + " not as built at " + st.pos() + ": " + level.getBlockState(st.pos()));
                        }
                    }
                    if (!io.github.pirut.bloodfeud.feud.Feud.hall(p, io.github.pirut.bloodfeud.feud.Worksite.Kind.FORGE)) h.fail("the forge doesn't count");
                    l.workers.setSight((sv, lv, o, r) -> true);
                    BloodFeud.LOG.info("[gametest] crafts: four halls built in {} ticks", t);
                    phase[0] = 1;
                } else if (phase[0] == 1) {
                    long keepers = l.workers.report().stream().filter(s -> s.startsWith("worker ")).count();
                    if (keepers < 3) {
                        if (t > 3000) h.fail("only " + keepers + " keepers at work: " + l.workers.report());
                        return;
                    }
                    // the pack's kit: every grunt armoured, none in plate, every one armed
                    p.armoured = p.grunts;
                    p.plated = 0;
                    p.armed = p.grunts;
                    Mob g = l.hireMiner(level, p, c);
                    if (g == null) h.fail("no grunt could be spawned");
                    net.minecraft.world.item.ItemStack chest = g.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
                    net.minecraft.world.item.ItemStack hand = g.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                    if (!chest.is(Items.LEATHER_CHESTPLATE)) h.fail("a kitted grunt came out without its armour: " + chest);
                    if (!(hand.is(Items.IRON_SWORD) || hand.is(Items.IRON_AXE))) h.fail("a kitted grunt came out unarmed: " + hand);
                    BloodFeud.LOG.info("[gametest] crafts: {} keepers at work; a grunt in {} with {}", keepers, chest, hand);
                    l.forgetGrunt(g.getUUID());
                    g.discard();
                    cleanUp.run();
                    h.succeed();
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /**
     * TRADE.md, AC-58: a caravan in sight is real: mules with its load in their chests, led by an escort that walks the
     * route; taking from a chest with a player by is robbery; killing the escort breaks it and leaves the mules and
     * their load.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 4 * MINUTES, batch = "caravans")
    public void caravansWalkAndCanBeRobbed(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        boolean strategyWas = BloodFeud.config().strategy, daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        live.configureStrategy(true);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(3000, 0, 0);
        Runnable cleanUp = () -> {
            forceAround(level, c.offset(80, 0, 0), 120, false);
            Live l = Live.get(server);
            l.configureStrategy(strategyWas);
            l.caravans.setSight(CampBuilder::seenByPlayer);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
        };
        forceAround(level, c.offset(80, 0, 0), 120, true);
        Pack a = live.bridgePack(Family.ILLAGERS, c.getX(), c.getZ(), 2, 12);
        Pack b = live.bridgePack(Family.BONES, c.getX() + 160, c.getZ(), 2, 8);
        for (Pack p : new Pack[]{a, b}) {
            java.util.Arrays.fill(p.stores, 0);
            int hx = p.homeX >> 4, hz = p.homeZ >> 4;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) p.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(hx + dx, hz + dz));
        }
        a.stores[Resource.WOOD.ordinal()] = 10;
        b.stores[Resource.ORE.ordinal()] = 6;
        live.caravans.setSight((sv, lv, o, r) -> true);
        live.feud().sendCaravan(a, b, Resource.WOOD.ordinal(), Resource.ORE.ordinal());
        io.github.pirut.bloodfeud.feud.Caravan cv = live.feud().caravanOf(a);
        if (cv == null) {
            cleanUp.run();
            h.fail("no caravan set out");
        }
        long start = level.getGameTime();
        int[] phase = {0};
        double[] progressAt = {0};
        ServerPlayer[] thief = {null};
        h.onEachTick(() -> {
            try {
                long t = level.getGameTime() - start;
                Live l = Live.get(server);
                List<String> rep = l.caravans.report();
                java.util.List<net.minecraft.world.entity.animal.horse.AbstractChestedHorse> mules = level.getEntitiesOfClass(
                        net.minecraft.world.entity.animal.horse.AbstractChestedHorse.class, new net.minecraft.world.phys.AABB(c).inflate(260),
                        e -> e.getTags().contains(Caravans.TAG));
                if (phase[0] == 0) {
                    if (mules.isEmpty() || !rep.stream().anyMatch(r -> r.contains("shown=true"))) {
                        if (t > 400) h.fail("the caravan didn't come into the world: " + rep);
                        return;
                    }
                    int logs = 0;
                    for (var m : mules) for (int i = 0; i < Caravans.SLOTS; i++) {
                        ItemStack st = m.getSlot(500 + i).get();
                        if (st.is(Items.OAK_LOG)) logs += st.getCount();
                    }
                    int want = (int) Math.round(cv.load[Resource.WOOD.ordinal()] * Caravans.perUnit(Resource.WOOD.ordinal()));
                    if (logs != want) h.fail("the chests hold " + logs + " logs for a load of " + want);
                    progressAt[0] = cv.progress;
                    BloodFeud.LOG.info("[gametest] caravans: shown with {} logs in {} mules: {}", logs, mules.size(), rep);
                    phase[0] = 1;
                } else if (phase[0] == 1) {
                    if (cv.progress < progressAt[0] + 24) {
                        if (t > 2400) h.fail("the caravan didn't walk: progress " + cv.progress + " " + rep);
                        return;
                    }
                    // a player by a mule takes from its chest
                    if (mules.isEmpty()) h.fail("the mules are gone: " + rep + " all mules: "
                            + level.getEntitiesOfClass(net.minecraft.world.entity.animal.horse.AbstractChestedHorse.class,
                            new net.minecraft.world.phys.AABB(c).inflate(400), e -> true).size());
                    var m = mules.stream().filter(x -> {
                        for (int i = 0; i < Caravans.SLOTS; i++) if (!x.getSlot(500 + i).get().isEmpty()) return true;
                        return false;
                    }).findFirst().orElse(mules.get(0));
                    thief[0] = h.makeMockServerPlayerInLevel();
                    thief[0].moveTo(m.getX() + 1, m.getY(), m.getZ());
                    // half of what the mule carries: the load is set by the price the packs settle, as little as 2
                    // logs (Feud.terms: 3 ore at a rate of at least 0.2), and something must be left for the last check
                    int in = 0;
                    for (int i = 0; i < Caravans.SLOTS; i++) in += m.getSlot(500 + i).get().getCount();
                    if (in < 2) h.fail("a mule with " + in + " items: nothing to take and leave");
                    int took = 0, want = in / 2;
                    for (int i = 0; i < Caravans.SLOTS && took < want; i++) {
                        ItemStack st = m.getSlot(500 + i).get();
                        int n = Math.min(want - took, st.getCount());
                        st.shrink(n);
                        took += n;
                    }
                    progressAt[0] = cv.carried();
                    BloodFeud.LOG.info("[gametest] caravans: walked to {} of {}; a player took {} items", cv.progress, cv.length, took);
                    phase[0] = 2;
                } else if (phase[0] == 2) {
                    if (!(cv.carried() < progressAt[0] - 1e-9)) {
                        if (t > 3200) h.fail("the robbery wasn't noticed: " + cv.carried() + " " + rep);
                        return;
                    }
                    if (!(l.feud().playerTie(a, thief[0].getUUID()).grudge > 0)) h.fail("the buyer doesn't hold it against the thief");
                    // the escort is cut down
                    for (Mob e : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(c).inflate(260),
                            e -> e.getTags().contains(Caravans.TAG) && !(e instanceof net.minecraft.world.entity.animal.horse.AbstractChestedHorse))) {
                        e.hurt(level.damageSources().playerAttack(thief[0]), 1000);
                    }
                    phase[0] = 3;
                } else {
                    if (l.feud().caravanOf(a) != null) {
                        if (t > 3600) h.fail("the caravan wasn't broken: " + rep);
                        return;
                    }
                    var left = level.getEntitiesOfClass(net.minecraft.world.entity.animal.horse.AbstractChestedHorse.class,
                            new net.minecraft.world.phys.AABB(c).inflate(260), e -> e.hasChest() && e.isTamed());
                    int items = 0;
                    for (var m : left) for (int i = 0; i < Caravans.SLOTS; i++) items += m.getSlot(500 + i).get().getCount();
                    if (left.isEmpty() || items == 0) h.fail("no mule left with its load: " + left.size() + " mules, " + items + " items");
                    BloodFeud.LOG.info("[gametest] caravans: broken; {} mules left with {} items; {}", left.size(), items, l.caravans.report().get(0));
                    for (var m : left) m.discard();
                    thief[0].discard();
                    cleanUp.run();
                    h.succeed();
                }
            } catch (RuntimeException e) {
                cleanUp.run();
                throw e;
            }
        });
    }

    /** Keeps the ground round a place ticking, entities included, as a player standing there does (or stops). */
    private static void forceAround(ServerLevel level, BlockPos at, int radius, boolean on) {
        int r = (radius + 15) >> 4;
        for (int x = (at.getX() >> 4) - r; x <= (at.getX() >> 4) + r; x++) {
            for (int z = (at.getZ() >> 4) - r; z <= (at.getZ() >> 4) + r; z++) level.setChunkForced(x, z, on);
        }
    }

    /** Records the blocks round {@code c} into {@code into}, or compares them with {@code with}: the first change, or null. */
    private static String snapshot(ServerLevel level, BlockPos c, int span, int low, int high, BlockState[] into, BlockState[] with) {
        int i = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -span; dx <= span; dx++) {
            for (int dz = -span; dz <= span; dz++) {
                for (int y = low; y <= high; y++) {
                    BlockState s = level.getBlockState(at.set(c.getX() + dx, y, c.getZ() + dz));
                    if (into != null) into[i] = s;
                    else if (with[i] != s) return at.toShortString() + " " + with[i] + " -> " + s;
                    i++;
                }
            }
        }
        return null;
    }

    /**
     * D-39: a zombie of the feud stays itself under water. A wild zombie and a pack's zombie are each held at the
     * bottom of a pool, both a few ticks short of starting to turn into a drowned. The wild one must turn (the test
     * really brings the change about); the pack's must still be the same zombie, and no drowned stands in its pool.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 900, batch = "form")
    public void packZombiesDontDrown(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        Live live = Live.get(server);
        // Far from the other tests' ground: a chunk is forced or not (no count), so a test that lets go of its chunks
        // when it ends would let go of these too if they were shared, and the zombies' entities would unload.
        BlockPos c = h.absolutePos(new BlockPos(4, 0, 4)).offset(-400, 0, -400);
        forceAround(level, c, 16, true);
        Integer y0 = SiteFinder.findSurfaceY(level, c.getX(), c.getZ());
        if (y0 == null) {
            forceAround(level, c, 16, false);
            h.fail("no surface at " + c);
        }
        int y = y0;
        BlockPos wildAt = pool(level, c.offset(-4, 0, 0), y), packAt = pool(level, c.offset(4, 0, 0), y);
        Pack pack = live.bridgePack(Family.ROTTEN, c.getX(), c.getZ(), 1, 6);
        // A mob put in a chunk whose entities aren't loaded yet is in no one's sight (level.getEntity finds nothing)
        // until they are: the zombies only go in once both pools' chunks have their entities loaded.
        Mob[] mobs = new Mob[2]; // the pack's grunt, the wild zombie
        java.util.Set<UUID> armed = new java.util.HashSet<>();
        long[] armedAt = {-1}, spawnedAt = {-1};
        long start = level.getGameTime();
        h.onEachTick(() -> {
            long t = level.getGameTime() - start;
            if (mobs[0] == null) {
                if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(wildAt))
                        || !level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(packAt))) {
                    if (t > 400) {
                        forceAround(level, c, 16, false);
                        h.fail("the pools' chunks never loaded their entities");
                    }
                    return;
                }
                Mob grunt = live.hireMiner(level, pack, packAt); // a grunt of the pack, tagged as one
                if (!(grunt instanceof Zombie)) {
                    forceAround(level, c, 16, false);
                    h.fail("the pack's grunt is not a zombie: " + grunt);
                }
                grunt.moveTo(packAt.getX() + 0.5, packAt.getY(), packAt.getZ() + 0.5);
                Zombie wild = EntityType.ZOMBIE.create(level);
                wild.moveTo(wildAt.getX() + 0.5, wildAt.getY(), wildAt.getZ() + 0.5);
                wild.finalizeSpawn(level, level.getCurrentDifficultyAt(wildAt), MobSpawnType.EVENT, null);
                wild.setPersistenceRequired();
                level.addFreshEntity(wild);
                mobs[0] = grunt;
                mobs[1] = wild;
                spawnedAt[0] = t;
                return;
            }
            Mob grunt = mobs[0], wild = mobs[1];
            UUID gruntId = grunt.getUUID(), wildId = wild.getUUID();
            // once each has its eyes under water: 590 ticks there already, so the change starts in 10
            for (UUID id : new UUID[]{gruntId, wildId}) {
                if (armed.contains(id) || !(level.getEntity(id) instanceof Zombie m)) continue;
                if (!m.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)) continue;
                CompoundTag tag = new CompoundTag();
                m.saveWithoutId(tag);
                tag.putInt("InWaterTime", 590);
                m.load(tag);
                armed.add(id);
                if (armed.size() == 2) armedAt[0] = t;
            }
            if (armedAt[0] < 0) {
                if (t - spawnedAt[0] > 200) {
                    forceAround(level, c, 16, false);
                    h.fail("the zombies never got their eyes under water: " + describe(level, wildId) + " " + why(wild)
                            + " / " + describe(level, gruntId) + " " + why(grunt));
                }
                return;
            }
            boolean wildTurned = level.getEntity(wildId) == null
                    && !level.getEntitiesOfClass(Drowned.class, new AABB(wildAt).inflate(3)).isEmpty();
            if (t - armedAt[0] < 600 && !wildTurned) return;
            try {
                if (!wildTurned) h.fail("the wild zombie never turned: the test doesn't bring the change about; " + describe(level, wildId) + " " + why(wild));
                if (!(level.getEntity(gruntId) instanceof Zombie z) || !z.isAlive() || z instanceof Drowned) {
                    h.fail("the pack's zombie was replaced: " + level.getEntity(gruntId));
                }
                if (!level.getEntitiesOfClass(Drowned.class, new AABB(packAt).inflate(3)).isEmpty()) {
                    h.fail("a drowned stands in the pack zombie's pool");
                }
                if (((Zombie) level.getEntity(gruntId)).isUnderWaterConverting()) h.fail("the pack's zombie is turning");
                BloodFeud.LOG.info("[gametest] the wild zombie drowned after {} ticks; the pack's stayed itself", t);
                h.succeed();
            } finally {
                for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(c).inflate(12))) m.discard();
                forceAround(level, c, 16, false);
            }
        });
    }

    /**
     * A pool 3 wide and 6 deep, glass round it, from the flat world's floor (4 under the surface) to 3 over it, so a
     * zombie that bobs up never gets its eyes out of the water; returns its bottom.
     */
    private static BlockPos pool(ServerLevel level, BlockPos at, int surface) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -4; dy <= 3; dy++) {
                    BlockPos p = new BlockPos(at.getX() + dx, surface + dy, at.getZ() + dz);
                    boolean wall = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == -4;
                    level.setBlockAndUpdate(p, (wall ? Blocks.GLASS : dy == 3 ? Blocks.AIR : Blocks.WATER).defaultBlockState());
                }
            }
        }
        return new BlockPos(at.getX(), surface - 3, at.getZ());
    }

    /** A zombie's state, for a failure message. */
    private static String describe(ServerLevel level, UUID id) {
        if (!(level.getEntity(id) instanceof Zombie z)) return id + " is gone (" + level.getEntity(id) + ")";
        CompoundTag tag = new CompoundTag();
        z.saveWithoutId(tag);
        return z.getType().toShortString() + " at " + z.blockPosition().toShortString() + " eyeInWater="
                + z.isEyeInFluid(net.minecraft.tags.FluidTags.WATER) + " turning=" + z.isUnderWaterConverting()
                + " inWaterTime=" + tag.getInt("InWaterTime") + " tags=" + z.getTags();
    }

    /** How a mob left the world, if it did. */
    private static String why(Mob m) {
        return "[removed=" + m.isRemoved() + " reason=" + m.getRemovalReason() + " dead=" + m.isDeadOrDying()
                + " lastDamage=" + (m.getLastDamageSource() == null ? "-" : m.getLastDamageSource().getMsgId())
                + " baby=" + m.isBaby() + " vehicle=" + m.getVehicle() + " at " + m.blockPosition().toShortString() + "]";
    }

    /**
     * Sieges: a pack's zombie that can't get at what it is after breaks through a plank wall, block by block, and
     * walks through; the planks drop. Behind the same wall in obsidian it breaks nothing. The cell is shut in with
     * obsidian so there is no way round, and what it is after is a villager that can't be hurt, standing in for a
     * player (the game-test server has none): {@link Sieges#work} is driven here as the mod's tick drives it.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 60 * 20, batch = "siege")
    public void siegersBreakThroughWood(GameTestHelper h) {
        siege(h, Blocks.OAK_PLANKS.defaultBlockState(), true);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 40 * 20, batch = "siege")
    public void siegersOfACampCantBreakObsidian(GameTestHelper h) {
        siege(h, Blocks.OBSIDIAN.defaultBlockState(), false);
    }

    private static void siege(GameTestHelper h, BlockState wall, boolean getsThrough) {
        ServerLevel level = h.getLevel();
        Live live = Live.get(level.getServer());
        // A 7 x 3 x 5 room (inside x 1..5 is cut in two by the wall at x 3), floor at y 1, shut in with obsidian.
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 6; z++) {
                for (int y = 1; y <= 5; y++) {
                    boolean shell = x == 0 || x == 6 || z == 0 || z == 6 || y == 1 || y == 5;
                    h.setBlock(new BlockPos(x, y, z), shell ? Blocks.OBSIDIAN.defaultBlockState()
                            : x == 3 ? wall : Blocks.AIR.defaultBlockState());
                }
            }
        }
        Zombie zombie = h.spawn(EntityType.ZOMBIE, new BlockPos(1, 2, 3));
        zombie.setBaby(false);
        zombie.setPersistenceRequired();
        var villager = h.spawn(EntityType.VILLAGER, new BlockPos(5, 2, 3));
        villager.setNoAi(true);
        villager.setInvulnerable(true);
        int wallX = h.absolutePos(new BlockPos(3, 2, 3)).getX();
        boolean east = h.absolutePos(new BlockPos(5, 2, 3)).getX() > wallX;
        long start = level.getGameTime();
        boolean[] cracked = {false};
        h.onEachTick(() -> {
            long t = level.getGameTime() - start;
            if (!zombie.isAlive()) h.fail("the zombie died");
            zombie.setTarget(villager);
            if (t % Sieges.PERIOD == 0) live.sieges.work(level, zombie, villager, 1, level.getGameTime());
            cracked[0] |= live.sieges.breaking(zombie.getUUID()) != null;
            int left = 0;
            for (int z = 1; z <= 5; z++) for (int y = 2; y <= 4; y++) if (h.getBlockState(new BlockPos(3, y, z)).is(wall.getBlock())) left++;
            if (!getsThrough) {
                if (left != 15 || cracked[0]) h.fail("a camp's zombie got at obsidian: " + left + " of 15 left");
                if (t >= 30 * 20) h.succeed();
                return;
            }
            boolean through = east ? zombie.getX() > wallX + 1 : zombie.getX() < wallX;
            if (!through) return;
            if (left > 13) h.fail("the zombie is past the wall with " + left + " of 15 planks standing");
            List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(zombie.blockPosition()).inflate(8),
                    e -> e.getItem().is(wall.getBlock().asItem()));
            if (drops.isEmpty()) h.fail("the broken planks did not drop");
            h.succeed();
        });
    }
}
