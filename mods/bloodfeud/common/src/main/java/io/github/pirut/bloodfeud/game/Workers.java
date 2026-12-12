package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.Worksite;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import io.github.pirut.bloodfeud.game.camp.CampBuilder;
import io.github.pirut.bloodfeud.game.camp.SiteFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * A pack's workers at its worksites (WORKSITES.md, W3), and its pens' animals. While a player can see a whole worksite
 * with something in its stock, one of the pack's grunts works it and carries the stock home, as a miner does
 * ({@link Feud#take}, {@link Feud#delivered}, {@link Feud#loadLost}, {@link Feud#loadBack}): farmers harvest ripe crops
 * and plant them again, herders mind the animals, fishers fish off the jetty, lumberjacks fell real trees on the pack's
 * own ground and plant a sapling where each stood. Killed, a worker drops what it carried.
 */
final class Workers {
    static final String TAG = "bloodfeud.worker", HERD_TAG = "bloodfeud.herd";
    /** What a ripe crop, a cast, a while among the animals takes from the stock. */
    static final double HARVEST = 0.12, TEND = 0.04, CAST = 0.15, HERD_TAKE = 0.12;
    /** Less in the stock than this is not worth a trip. */
    static final double STOCK_MIN = 0.1;
    /** How far round a lumber camp its lumberjacks look for trees, and how many columns they read a tick. */
    static final int TREE_RANGE = 24, TREE_COLUMNS_PER_TICK = 12, MAX_LOGS = 64;
    /** Trees a lumber camp keeps in mind. */
    static final int TREES = 4;
    static final int PATHS_PER_TICK = 2;
    static final long UNSEEN_LEAVE = 600, LOST = 200, HIRE_INTERVAL = 100;
    static final double REACH = 2.5, HOME_REACH = 4.0, CALM_RANGE = 8.0;
    /** How far from its pen an animal may be led before it counts as taken. */
    static final double STRAYED = 16;

    enum State { GOING, WORKING, HOME }

    static final class Worker {
        final UUID id, pack;
        final long site;
        State state = State.GOING;
        BlockPos target;
        long since, lastSeen, lastPath = Long.MIN_VALUE / 2, limit = 600;
        int failedPaths;
        boolean cracked;

        Worker(UUID id, UUID pack, long site, long now) {
            this.id = id;
            this.pack = pack;
            this.site = site;
            this.since = now;
            this.lastSeen = now;
        }
    }

    /** What a lumber camp knows of the trees round it. */
    static final class Grove {
        final List<BlockPos> trees = new ArrayList<>();
        int cursor;
        long restUntil;
    }

    private final Live live;
    private final Random random = new Random();
    private CampBuilder.Sight sight = CampBuilder::seenByPlayer;
    private final Map<UUID, Worker> workers = new LinkedHashMap<>();
    private final Map<Long, Grove> groves = new HashMap<>();
    private final Map<Long, Long> seenAt = new HashMap<>(), nextHire = new HashMap<>();
    /** Each pen's animals, by the pen's worksite id. */
    private final Map<Long, Set<UUID>> herds = new HashMap<>();
    private int pathsThisTick, columnsThisTick;
    /** For the bridge. */
    long delivered, lost, harvested, replanted, felled, logsFelled, saplings, casts, born, herdLost, ticks, nanos, maxNanos;
    private static final int[][] TREE_RING = ring();
    /** Where the last trees were felled (for the tests: a sapling should stand there). */
    final List<BlockPos> felledAt = new ArrayList<>();
    /** How the last head of a herd was lost, for the bridge. */
    String lastLoss = "-";

    Workers(Live live) {
        this.live = live;
    }

    void setSight(CampBuilder.Sight sight) {
        this.sight = sight;
    }

    boolean isWorker(UUID mob) {
        return workers.containsKey(mob);
    }

    int count(UUID pack) {
        int n = 0;
        for (Worker w : workers.values()) if (w.pack.equals(pack)) n++;
        return n;
    }

    // ---------------------------------------------------------------- every tick

    void tick(MinecraftServer server, long gt) {
        long t0 = System.nanoTime();
        try {
            Feud f = live.feud();
            if (!f.working()) {
                if (!workers.isEmpty()) clearAll(server);
                return;
            }
            pathsThisTick = 0;
            columnsThisTick = 0;
            if (gt % 20 == 13) second(server, f, gt);
            if (gt % 40 == 27) herds(f, gt);
            groves(f);
            work(f, gt);
        } finally {
            long took = System.nanoTime() - t0;
            nanos += took;
            maxNanos = Math.max(maxNanos, took);
            ticks++;
        }
    }

    private void work(Feud f, long gt) {
        for (Iterator<Worker> it = workers.values().iterator(); it.hasNext(); ) {
            Worker wk = it.next();
            Object[] pw = f.worksite(wk.site);
            Pack p = pw == null ? f.pack(wk.pack) : (Pack) pw[0];
            Worksite w = pw == null ? null : (Worksite) pw[1];
            ServerLevel level = p == null ? null : live.level(p.dimension);
            Mob mob = level != null && level.getEntity(wk.id) instanceof Mob m && m.isAlive() ? m : null;
            if (mob == null) {
                if (p == null || gt - wk.lastSeen > LOST) {
                    if (p != null) f.loadBack(p, wk.id);
                    live.forgetGrunt(wk.id);
                    it.remove();
                    live.changed();
                }
                continue;
            }
            wk.lastSeen = gt;
            boolean keep = w != null && p.id.equals(wk.pack) && work(level, f, p, w, wk, mob, gt);
            if (!keep) {
                uncrack(level, wk, mob);
                if (p != null) f.loadBack(p, wk.id);
                leave(level, mob);
                it.remove();
                live.changed();
            }
        }
    }

    /** One worker's tick. False when it is done. */
    private boolean work(ServerLevel level, Feud f, Pack p, Worksite w, Worker wk, Mob mob, long gt) {
        if (fighting(mob)) {
            uncrack(level, wk, mob);
            return true;
        }
        if (w.kind.hall()) return keep(level, w, wk, mob, gt);
        double carried = carried(f, p, wk);
        switch (wk.state) {
            case GOING -> {
                if (wk.target == null) {
                    if (carried >= Feud.LOAD - 1e-9 || (w.stock[w.kind.gives.ordinal()] < 0.02 && carried > 0)) return goHome(wk, mob, p, gt);
                    if (w.stock[w.kind.gives.ordinal()] < 0.02) return false;
                    wk.target = spot(level, p, w);
                    if (wk.target == null) return carried > 0 ? goHome(wk, mob, p, gt) : gt - wk.since < 600;
                    wk.since = gt;
                    wk.failedPaths = 0;
                    wk.limit = Miners.walkLimit(mob, wk.target);
                }
                double d = mob.distanceToSqr(wk.target.getX() + 0.5, wk.target.getY() + 0.5, wk.target.getZ() + 0.5);
                if (d <= (REACH + 1) * (REACH + 1)) {
                    mob.getNavigation().stop();
                    wk.state = State.WORKING;
                    wk.since = gt;
                } else if (gt - wk.since > wk.limit || wk.failedPaths >= Miners.MAX_FAILED_PATHS) {
                    if (w.kind == Worksite.Kind.LUMBER) forgetTree(w, wk.target);
                    wk.target = null;
                    wk.since = gt;
                } else if (gt - wk.lastPath >= 20 && mob.getNavigation().isDone()) {
                    walk(mob, wk, wk.target, gt);
                }
            }
            case WORKING -> {
                if (mob.distanceToSqr(wk.target.getX() + 0.5, wk.target.getY() + 0.5, wk.target.getZ() + 0.5) > (REACH + 3) * (REACH + 3)) {
                    uncrack(level, wk, mob);
                    wk.state = State.GOING;
                    wk.since = gt;
                    wk.failedPaths = 0;
                    walk(mob, wk, wk.target, gt);
                    return true;
                }
                mob.getNavigation().stop();
                mob.getLookControl().setLookAt(wk.target.getX() + 0.5, wk.target.getY() + 0.5, wk.target.getZ() + 0.5);
                if (!labour(level, f, p, w, wk, mob, gt - wk.since)) return true;
                // a turn done: on to the next, or home with a full load
                uncrack(level, wk, mob);
                wk.target = null;
                wk.state = State.GOING;
                wk.since = gt;
            }
            case HOME -> {
                BlockPos home = home(level, p);
                double dx = mob.getX() - (home.getX() + 0.5), dz = mob.getZ() - (home.getZ() + 0.5);
                if (dx * dx + dz * dz <= HOME_REACH * HOME_REACH || gt - wk.since > wk.limit || wk.failedPaths >= Miners.MAX_FAILED_PATHS) {
                    if (f.delivered(p, wk.id) > 0) {
                        delivered++;
                        live.changed();
                    }
                    if (w.stock[w.kind.gives.ordinal()] < STOCK_MIN) return false;
                    wk.state = State.GOING;
                    wk.target = null;
                    wk.since = gt;
                } else if (gt - wk.lastPath >= 20 && mob.getNavigation().isDone()) {
                    walk(mob, wk, home, gt);
                }
            }
        }
        return true;
    }

    /**
     * A hall's keeper (CRAFTS.md): a smith at the anvil, a tanner at the racks, a granary hand, a lookout on its tower.
     * It carries nothing: the hall's work is in the pack's stores; it is there to be seen at it.
     */
    private boolean keep(ServerLevel level, Worksite w, Worker wk, Mob mob, long gt) {
        WorkBlueprint.Grid g = new WorkBlueprint.Grid(BlockPos.of(w.pos), Direction.from2DDataValue(w.facing));
        BlockPos stand = switch (w.kind) {
            case FORGE -> g.at(1, 1, 1);
            case TOWER -> g.at(1, 7, 1);
            default -> g.at(0, 1, 0);
        };
        BlockPos at = switch (w.kind) {
            case FORGE -> g.at(1, 1, 0); // the anvil
            case TANNERY -> g.at(0, 1, -1); // the racks
            case GRANARY -> g.at(-2, 1, -2); // the hay
            default -> null;
        };
        double d2 = mob.distanceToSqr(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        if (w.kind == Worksite.Kind.TOWER) {
            if (d2 > 2.5 * 2.5) {
                // up the ladder: it climbs from the foot of the tower straight to the lookout
                if (mob.distanceToSqr(stand.getX() + 0.5, stand.getY() - 7, stand.getZ() + 0.5) <= 4 * 4) {
                    mob.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
                    mob.getNavigation().stop();
                } else if (gt - wk.lastPath >= 40 && mob.getNavigation().isDone()) {
                    walk(mob, wk, stand.below(7), gt);
                }
                return true;
            }
            mob.getNavigation().stop();
            net.minecraft.world.entity.player.Player near = level.getNearestPlayer(mob, 32);
            if (near != null && !near.isSpectator()) mob.getLookControl().setLookAt(near, 30, 30);
            return true;
        }
        if (d2 > 2.0 * 2.0) {
            if (gt - wk.lastPath >= 40 && mob.getNavigation().isDone()) walk(mob, wk, stand, gt);
            return true;
        }
        mob.getNavigation().stop();
        if (at != null) mob.getLookControl().setLookAt(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        if ((gt + wk.id.hashCode()) % 20 == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
            if (w.kind == Worksite.Kind.FORGE && at != null) {
                level.playSound(null, at, SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.25f, 1.2f);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5, 6, 0.2, 0.1, 0.2, 0.05);
            } else if (w.kind == Worksite.Kind.TANNERY && at != null) {
                level.playSound(null, at, SoundEvents.WOOL_PLACE, SoundSource.NEUTRAL, 0.5f, 0.9f);
            }
        }
        return true;
    }

    private static double carried(Feud f, Pack p, Worker wk) {
        double c = 0;
        for (double v : f.load(p, wk.id)) c += v;
        return c;
    }

    /**
     * The work itself, {@code t} ticks into a turn at its target. True when the turn is over (something taken, or
     * nothing to do here).
     */
    private boolean labour(ServerLevel level, Feud f, Pack p, Worksite w, Worker wk, Mob mob, long t) {
        Resource r = w.kind.gives;
        switch (w.kind) {
            case FARM -> {
                if (t % 10 == 0) mob.swing(InteractionHand.MAIN_HAND);
                if (t < 30) return false;
                BlockState s = level.getBlockState(wk.target);
                if (WorkBlueprint.ripe(s)) { // harvest, and plant again: the crop starts over
                    level.levelEvent(2001, wk.target, Block.getId(s));
                    level.setBlock(wk.target, s.getBlock().defaultBlockState(), Block.UPDATE_ALL);
                    harvested++;
                    replanted++;
                    f.take(p, w, wk.id, r, HARVEST);
                } else {
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, wk.target.getX() + 0.5, wk.target.getY() + 0.5, wk.target.getZ() + 0.5, 3, 0.3, 0.2, 0.3, 0);
                    f.take(p, w, wk.id, r, TEND);
                }
                return true;
            }
            case PEN -> {
                if (t % 40 == 0) mob.swing(InteractionHand.MAIN_HAND);
                if (t < 60) return false;
                f.take(p, w, wk.id, r, HERD_TAKE);
                return true;
            }
            case FISHERY -> {
                if (t % 50 == 0) {
                    mob.swing(InteractionHand.MAIN_HAND);
                    BlockPos water = wk.target.relative(Direction.from2DDataValue(w.facing), 2);
                    level.sendParticles(ParticleTypes.SPLASH, water.getX() + 0.5, water.getY() + 0.2, water.getZ() + 0.5, 8, 0.3, 0.1, 0.3, 0.1);
                    level.playSound(null, water, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.NEUTRAL, 0.4f, 1.0f);
                }
                if (t < 100) return false;
                casts++;
                f.take(p, w, wk.id, r, CAST);
                if (w.stock[Resource.WATER.ordinal()] > 0) f.take(p, w, wk.id, Resource.WATER, CAST / 3);
                return true;
            }
            case LUMBER -> {
                BlockState s = level.getBlockState(wk.target);
                if (!s.is(BlockTags.LOGS)) {
                    forgetTree(w, wk.target);
                    return true;
                }
                if (t % 10 == 0) {
                    mob.swing(InteractionHand.MAIN_HAND);
                    level.playSound(null, wk.target, s.getSoundType().getHitSound(), SoundSource.NEUTRAL, 0.6f, 0.8f);
                }
                level.destroyBlockProgress(mob.getId(), wk.target, (int) Math.min(9, t / 8));
                wk.cracked = true;
                if (t < 80) return false;
                uncrack(level, wk, mob);
                int logs = fell(level, p, wk.target);
                forgetTree(w, wk.target);
                if (logs > 0) {
                    felled++;
                    logsFelled += logs;
                    f.take(p, w, wk.id, r, Math.min(Feud.LOAD, 0.1 + logs * 0.06));
                    live.changed();
                }
                return true;
            }
        }
        return true;
    }

    /** Where a worker works next: a ripe crop (or any), a spot in the pen, the jetty's end, the next tree. */
    private BlockPos spot(ServerLevel level, Pack p, Worksite w) {
        List<WorkBlueprint.Step> s = live.works.steps(level, p, w);
        if (s == null) return null;
        WorkBlueprint.Grid g = new WorkBlueprint.Grid(BlockPos.of(w.pos), Direction.from2DDataValue(w.facing));
        switch (w.kind) {
            case FARM -> {
                List<BlockPos> ripe = new ArrayList<>(), any = new ArrayList<>();
                for (WorkBlueprint.Step st : s) {
                    if (st.role() != WorkBlueprint.Role.CROP) continue;
                    BlockState now = level.getBlockState(st.pos());
                    if (WorkBlueprint.ripe(now)) ripe.add(st.pos());
                    else if (!now.isAir()) any.add(st.pos());
                }
                List<BlockPos> from = ripe.isEmpty() ? any : ripe;
                return from.isEmpty() ? null : from.get(random.nextInt(from.size()));
            }
            case PEN -> {
                return g.at(random.nextInt(5) - 2, 1, random.nextInt(5) - 2);
            }
            case FISHERY -> {
                return g.at(0, 1, WorkBlueprint.JETTY - 1);
            }
            case LUMBER -> {
                Grove gr = groves.get(w.id);
                if (gr == null || gr.trees.isEmpty()) return null;
                BlockPos camp = BlockPos.of(w.pos);
                gr.trees.sort(java.util.Comparator.comparingDouble(b -> b.distSqr(camp)));
                return gr.trees.get(0);
            }
        }
        return null;
    }

    private void forgetTree(Worksite w, BlockPos at) {
        Grove g = groves.get(w.id);
        if (g != null) g.trees.removeIf(b -> b.equals(at));
    }

    private static BlockPos home(ServerLevel level, Pack p) {
        if (p.siteSet) return new BlockPos(p.siteX, p.siteY, p.siteZ);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.homeX, p.homeZ);
        return new BlockPos(p.homeX, y, p.homeZ);
    }

    private boolean goHome(Worker wk, Mob mob, Pack p, long gt) {
        wk.state = State.HOME;
        wk.since = gt;
        wk.target = null;
        wk.failedPaths = 0;
        wk.limit = 3 * Miners.walkLimit(mob, home((ServerLevel) mob.level(), p));
        return true;
    }

    private void walk(Mob mob, Worker wk, BlockPos to, long gt) {
        if (pathsThisTick >= PATHS_PER_TICK) return;
        pathsThisTick++;
        wk.lastPath = gt;
        if (!mob.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1.0)) wk.failedPaths++;
    }

    private void uncrack(ServerLevel level, Worker wk, Mob mob) {
        if (!wk.cracked || wk.target == null) return;
        level.destroyBlockProgress(mob.getId(), wk.target, -1);
        wk.cracked = false;
    }

    private static boolean fighting(Mob m) {
        LivingEntity target = m.getTarget();
        if (target == null || !target.isAlive()) return false;
        if (target instanceof Player pl) {
            if (pl.isSpectator()) return false;
            if (m.getLastHurtByMob() != pl && m.distanceToSqr(pl) > CALM_RANGE * CALM_RANGE) {
                m.setTarget(null);
                m.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                m.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- trees

    /**
     * Fells a natural tree from its lowest log: every log of it comes down (its leaves are left to fall by
     * themselves), and a sapling of its kind goes where it stood. Nothing is felled that isn't plainly a tree: too many
     * logs, a log by something a player built, or no natural leaves. Returns the logs felled.
     */
    int fell(ServerLevel level, Pack p, BlockPos base) {
        List<BlockPos> logs = tree(level, p, base);
        if (logs == null) return 0;
        BlockState kind = level.getBlockState(base);
        logs.sort(java.util.Comparator.comparingInt((BlockPos b) -> b.getY()).reversed());
        for (int i = 0; i < logs.size(); i++) {
            BlockPos at = logs.get(i);
            if (i % 4 == 0) level.levelEvent(2001, at, Block.getId(level.getBlockState(at)));
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        BlockState sapling = sapling(kind);
        if (felledAt.size() > 64) felledAt.remove(0);
        felledAt.add(base);
        if (sapling != null && level.getBlockState(base).isAir() && sapling.canSurvive(level, base)) {
            level.setBlock(base, sapling, Block.UPDATE_ALL);
            saplings++;
        }
        return logs.size();
    }

    /** The logs of a natural tree standing on {@code base}, or null if it isn't plainly one (or not on the pack's ground). */
    static List<BlockPos> tree(ServerLevel level, Pack p, BlockPos base) {
        BlockState b = level.getBlockState(base);
        if (!b.is(BlockTags.LOGS)) return null;
        BlockState under = level.getBlockState(base.below());
        if (!(under.is(BlockTags.DIRT) || under.is(BlockTags.NYLIUM) || under.is(Blocks.MUD) || under.is(Blocks.MUDDY_MANGROVE_ROOTS))) return null;
        Block kind = b.getBlock();
        List<BlockPos> logs = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(base);
        seen.add(base);
        int leaves = 0;
        while (!todo.isEmpty()) {
            BlockPos at = todo.poll();
            logs.add(at);
            if (logs.size() > MAX_LOGS) return null;
            if (!p.cells.contains(Territory.key(at.getX() >> 4, at.getZ() >> 4))) return null; // not on its ground
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos n = at.offset(dx, dy, dz);
                        if (!seen.add(n)) continue;
                        if (level.getChunkSource().getChunkNow(n.getX() >> 4, n.getZ() >> 4) == null) return null;
                        BlockState s = level.getBlockState(n);
                        if (s.is(kind)) todo.add(n);
                        else if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) leaves++;
                        else if (s.is(BlockTags.WART_BLOCKS) || s.is(Blocks.SHROOMLIGHT)) leaves++; // a huge fungus's cap
                        else if (!Markers.natural(s) || level.getBlockEntity(n) != null) return null; // by a player's build
                    }
                }
            }
        }
        return leaves >= 4 ? logs : null;
    }

    /** The sapling of a log's tree, or null. */
    static BlockState sapling(BlockState log) {
        String id = BuiltInRegistries.BLOCK.getKey(log.getBlock()).getPath();
        String wood = id.replace("_log", "").replace("_stem", "");
        String name = switch (wood) {
            case "crimson" -> "crimson_fungus";
            case "warped" -> "warped_fungus";
            case "mangrove" -> "mangrove_propagule";
            default -> wood + "_sapling";
        };
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(name));
        return b == Blocks.AIR ? null : b.defaultBlockState();
    }

    /** Each tick, a few columns round each lumber camp in sight are read for trees. */
    private void groves(Feud f) {
        for (Pack p : f.packs.values()) {
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            for (Worksite w : p.worksites) {
                if (w.kind != Worksite.Kind.LUMBER || w.pos == Worksite.NOWHERE || !w.whole()) continue;
                Grove g = groves.computeIfAbsent(w.id, k -> new Grove());
                if (g.trees.size() >= TREES || live.gameTime() < g.restUntil || !seenAt.containsKey(w.id)) continue;
                BlockPos camp = BlockPos.of(w.pos);
                while (columnsThisTick < TREE_COLUMNS_PER_TICK && g.trees.size() < TREES) {
                    columnsThisTick++;
                    int[] off = TREE_RING[g.cursor];
                    if (++g.cursor >= TREE_RING.length) {
                        g.cursor = 0;
                        g.restUntil = live.gameTime() + 1200;
                    }
                    int x = camp.getX() + off[0], z = camp.getZ() + off[1];
                    if (!p.cells.contains(Territory.key(x >> 4, z >> 4)) || level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, top, z);
                    if (!level.getBlockState(at).is(BlockTags.LOGS)) continue;
                    while (level.getBlockState(at.below()).is(BlockTags.LOGS) && at.getY() > top - 32) at.move(Direction.DOWN);
                    BlockPos base = at.immutable();
                    if (g.trees.contains(base) || tree(level, p, base) == null) continue;
                    g.trees.add(base);
                }
                if (columnsThisTick >= TREE_COLUMNS_PER_TICK) return;
            }
        }
    }

    private static int[][] ring() {
        List<int[]> out = new ArrayList<>();
        for (int dx = -TREE_RANGE; dx <= TREE_RANGE; dx++) {
            for (int dz = -TREE_RANGE; dz <= TREE_RANGE; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 >= 16 && d2 <= TREE_RANGE * TREE_RANGE) out.add(new int[]{dx, dz});
            }
        }
        out.sort(java.util.Comparator.<int[]>comparingInt(o -> o[0] * o[0] + o[1] * o[1]).thenComparingDouble(o -> Math.atan2(o[1], o[0])));
        return out.toArray(new int[0][]);
    }

    // ---------------------------------------------------------------- every second: who goes out

    private void second(MinecraftServer server, Feud f, long gt) {
        for (Pack p : new ArrayList<>(f.packs.values())) {
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            for (Worksite w : p.worksites) {
                if (w.pos == Worksite.NOWHERE || !w.whole() || level.getChunkSource().getChunkNow(Territory.cx(w.cell), Territory.cz(w.cell)) == null) continue;
                if (!live.works.standing(level, p, w)) continue;
                BlockPos at = BlockPos.of(w.pos);
                boolean seen = sight.seen(server, level, at, WorkBlueprint.radius(w.kind) + 2);
                if (seen) seenAt.put(w.id, gt);
                else if (gt - seenAt.getOrDefault(w.id, Long.MIN_VALUE / 2) > UNSEEN_LEAVE) {
                    sendBackIn(f, p, w.id);
                    continue;
                }
                if (!seen || has(w.id) || (!w.kind.hall() && w.stock[w.kind.gives.ordinal()] < STOCK_MIN) || w.condition < 0.5) continue;
                if (gt < nextHire.getOrDefault(w.id, 0L)) continue;
                if (count(p.id) + live.miners.count(p.id) >= Math.max(1, p.grunts / 3) || p.grunts < 2) continue;
                if (w.kind == Worksite.Kind.LUMBER && (groves.get(w.id) == null || groves.get(w.id).trees.isEmpty())) continue;
                nextHire.put(w.id, gt + HIRE_INTERVAL);
                Mob mob = live.hireMiner(level, p, at.above());
                if (mob == null) continue;
                mob.addTag(TAG);
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(tool(w, p)));
                CampBuilder.outfitCrew(mob);
                workers.put(mob.getUUID(), new Worker(mob.getUUID(), p.id, w.id, gt));
            }
        }
        groves.keySet().removeIf(id -> f.worksite(id) == null);
    }

    private boolean has(long site) {
        for (Worker w : workers.values()) if (w.site == site) return true;
        return false;
    }

    private static Item tool(Worksite w, Pack p) {
        boolean iron = p.builtTier >= SettlementTier.STRONGHOLD.level;
        return switch (w.kind) {
            case FARM -> iron ? Items.IRON_HOE : Items.STONE_HOE;
            case PEN -> Items.WHEAT;
            case FISHERY -> Items.FISHING_ROD;
            case LUMBER -> iron ? Items.IRON_AXE : Items.STONE_AXE;
            case FORGE -> Items.IRON_AXE;
            case TANNERY -> Items.SHEARS;
            case GRANARY -> Items.WHEAT;
            case TOWER -> Items.SPYGLASS;
        };
    }

    private void sendBackIn(Feud f, Pack p, long site) {
        ServerLevel level = live.level(p.dimension);
        for (Iterator<Worker> it = workers.values().iterator(); it.hasNext(); ) {
            Worker wk = it.next();
            if (wk.site != site) continue;
            f.loadBack(p, wk.id);
            if (level != null && level.getEntity(wk.id) instanceof Mob mob) {
                uncrack(level, wk, mob);
                leave(level, mob);
            } else {
                live.forgetGrunt(wk.id);
            }
            it.remove();
            live.changed();
        }
    }

    private void leave(ServerLevel level, Mob mob) {
        live.forgetGrunt(mob.getUUID());
        if (level.getNearestPlayer(mob, 96) != null) {
            level.sendParticles(ParticleTypes.POOF, mob.getX(), mob.getY() + 0.8, mob.getZ(), 8, 0.3, 0.6, 0.3, 0.02);
        }
        mob.discard();
    }

    // ---------------------------------------------------------------- pens' animals

    /** The animal a pen keeps. */
    static EntityType<? extends Animal> animal(String variant) {
        return switch (variant) {
            case "sheep" -> EntityType.SHEEP;
            case "pig" -> EntityType.PIG;
            case "chicken" -> EntityType.CHICKEN;
            default -> EntityType.COW;
        };
    }

    static String herdTag(long site) {
        return HERD_TAG + "." + site;
    }

    /**
     * Every two seconds: each loaded, whole pen has as many of its animals as its herd (one born at a time); an
     * animal led far from its pen by a player was taken.
     */
    private void herds(Feud f, long gt) {
        Set<Long> pens = new HashSet<>();
        for (Pack p : f.packs.values()) {
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            for (Worksite w : p.worksites) {
                if (w.kind != Worksite.Kind.PEN || w.pos == Worksite.NOWHERE || !w.whole()) continue;
                pens.add(w.id);
                BlockPos at = BlockPos.of(w.pos);
                if (!level.isPositionEntityTicking(at) || !live.works.standing(level, p, w)) continue; // no fence yet, no animals
                Set<UUID> herd = herds.computeIfAbsent(w.id, k -> new HashSet<>());
                // the pen's animals as the world has them (after a restart, from their tags)
                AABB box = new AABB(at).inflate(STRAYED + 8);
                String tag = herdTag(w.id);
                for (Animal a : level.getEntitiesOfClass(Animal.class, box, e -> e.getTags().contains(tag))) herd.add(a.getUUID());
                for (Iterator<UUID> it = herd.iterator(); it.hasNext(); ) {
                    Entity e = level.getEntity(it.next());
                    if (e == null) continue; // not loaded, or gone (a death is told by onDeath)
                    if (!e.isAlive()) {
                        it.remove();
                        continue;
                    }
                    if (e.distanceToSqr(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5) > STRAYED * STRAYED) {
                        Entity holder = e instanceof Mob m ? m.getLeashHolder() : null;
                        ServerPlayer by = holder instanceof ServerPlayer sp ? sp : null;
                        e.removeTag(tag);
                        it.remove();
                        lastLoss = "strayed " + String.format(java.util.Locale.ROOT, "%.1f", Math.sqrt(e.distanceToSqr(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5)));
                        f.herdLost(p, w, by == null ? null : by.getUUID(), by == null ? null : by.getGameProfile().getName(), live.now());
                        herdLost++;
                        live.changed();
                    }
                }
                if (herd.size() < w.herd) {
                    WorkBlueprint.Grid g = new WorkBlueprint.Grid(at, Direction.from2DDataValue(w.facing));
                    BlockPos spawn = g.at(random.nextInt(3) - 1, 1, random.nextInt(3));
                    Animal a = animal(w.variant).create(level);
                    if (a != null) {
                        a.moveTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, random.nextFloat() * 360, 0);
                        a.finalizeSpawn(level, level.getCurrentDifficultyAt(spawn), MobSpawnType.BREEDING, null);
                        a.setPersistenceRequired();
                        a.addTag(HERD_TAG);
                        a.addTag(tag);
                        level.addFreshEntity(a);
                        herd.add(a.getUUID());
                        born++;
                    }
                }
            }
        }
        herds.keySet().removeIf(id -> !pens.contains(id));
    }

    /** An entity died: a worker drops its load; a pen's animal is a head of its herd lost. True if it was either. */
    boolean died(LivingEntity dead, DamageSource source) {
        Feud f = live.feud();
        if (dead instanceof Mob mob && workers.containsKey(mob.getUUID())) {
            Worker wk = workers.remove(mob.getUUID());
            Pack p = f.pack(wk.pack);
            if (p == null) return true;
            if (mob.level() instanceof ServerLevel level) uncrack(level, wk, mob);
            Object[] pw = f.worksite(wk.site);
            double[] load = f.loadLost(p, wk.id);
            double total = 0;
            for (double v : load) total += v;
            if (total > 0) lost++;
            if (pw != null) {
                Worksite w = (Worksite) pw[1];
                drop(mob, Works.item(w), load[w.kind.gives.ordinal()] * Works.ITEMS_PER_UNIT);
            }
            return true;
        }
        for (String t : dead.getTags()) {
            if (!t.startsWith(HERD_TAG + ".")) continue;
            long site;
            try {
                site = Long.parseLong(t.substring(HERD_TAG.length() + 1));
            } catch (NumberFormatException e) {
                continue;
            }
            Object[] pw = f.worksite(site);
            Set<UUID> herd = herds.get(site);
            if (herd != null) herd.remove(dead.getUUID());
            if (pw == null) return true;
            ServerPlayer by = source.getEntity() instanceof ServerPlayer sp ? sp : null;
            lastLoss = "died " + source.getMsgId();
            f.herdLost((Pack) pw[0], (Worksite) pw[1], by == null ? null : by.getUUID(), by == null ? null : by.getGameProfile().getName(), live.now());
            herdLost++;
            live.changed();
            return true;
        }
        return false;
    }

    private void drop(Mob mob, Item item, double amount) {
        int n = (int) Math.floor(amount);
        if (random.nextDouble() < amount - n) n++;
        while (n > 0) {
            int stack = Math.min(n, item.getDefaultMaxStackSize());
            mob.spawnAtLocation(new ItemStack(item, stack));
            n -= stack;
        }
    }

    /** At server stop (or the strategy off): every worker leaves, its load back at the face. */
    void clearAll(MinecraftServer server) {
        Feud f = live.feud();
        for (Worker wk : workers.values()) {
            Pack p = f.pack(wk.pack);
            if (p != null) f.loadBack(p, wk.id);
            ServerLevel level = p == null ? null : live.level(p.dimension);
            if (level != null && level.getEntity(wk.id) instanceof Mob mob) {
                uncrack(level, wk, mob);
                mob.discard();
            }
            live.forgetGrunt(wk.id);
        }
        workers.clear();
    }

    // ---------------------------------------------------------------- for the bridge

    List<String> report() {
        double n = Math.max(1, ticks);
        List<String> out = new ArrayList<>();
        out.add(String.format(java.util.Locale.ROOT,
                "workers out=%d delivered=%d lost=%d harvested=%d replanted=%d felled=%d logs=%d saplings=%d casts=%d born=%d herdLost=%d lastLoss=%s trees=%d meanMs=%.4f maxMs=%.3f",
                workers.size(), delivered, lost, harvested, replanted, felled, logsFelled, saplings, casts, born, herdLost, lastLoss.replace(' ', '_'),
                groves.values().stream().mapToInt(g -> g.trees.size()).sum(), nanos / n / 1e6, maxNanos / 1e6));
        Feud f = live.feud();
        for (Worker wk : workers.values()) {
            Object[] pw = f.worksite(wk.site);
            Pack p = f.pack(wk.pack);
            out.add("worker " + wk.id + " site=" + wk.site + " kind=" + (pw == null ? "-" : ((Worksite) pw[1]).kind.key()) + " state=" + wk.state
                    + String.format(java.util.Locale.ROOT, " load=%.3f", p == null ? 0 : carried(f, p, wk))
                    + " target=" + (wk.target == null ? "-" : wk.target.toShortString().replace(" ", "")));
        }
        return out;
    }
}
