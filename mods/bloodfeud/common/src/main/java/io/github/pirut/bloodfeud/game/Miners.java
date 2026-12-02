package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.game.camp.CampBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * A pack's miners (WORK.md). While a player can see a pack's settlement, a few of its grunts walk to real stone or ore
 * near it, dig there (cracks, swings and sounds: no block is ever removed or changed) and carry what they dug from the
 * pack's face ({@link Pack#face}) home to its stores. The engine keeps the accounts ({@link Feud#dig},
 * {@link Feud#delivered}, {@link Feud#loadLost}, {@link Feud#loadBack}); this only moves the mobs.
 */
final class Miners {
    /** Carried by a miner while it works. */
    static final String TAG = "bloodfeud.miner";
    /**
     * Faces are looked for from {@link #NEAR} to {@link #FAR} blocks of home, every column, and then, for packs with no
     * rock near them, out to {@link #FARTHEST} blocks, one column in {@link #FAR_STEP} each way (natural faces, cliffs and
     * caves, come in clusters, and this reads a ninth of the columns).
     */
    static final int NEAR = 8, FAR = 40, FARTHEST = 96, FAR_STEP = 3;
    /** How deep under the surface a column is read for a face. */
    static final int DEPTH = 16;
    /** Columns read for faces each tick, all packs together. */
    static final int SCAN_COLUMNS_PER_TICK = 8;
    /** After reading every column of its ground, a pack rests its search this long before it reads them again. */
    static final long SEARCH_REST = 1200;
    /** The columns faces are looked for in, nearest first: every one out to {@link #FAR}, then the far lattice. */
    static final int[][] RING = ring();
    /** Faces a pack keeps in mind, per kind. */
    static final int FACES = 4;
    /** Taken from the face into the load each second of digging. */
    static final double DIG_PER_SECOND = 0.1;
    /**
     * A walk to a face that takes longer than {@link #walkLimit} gives the face up; a walk home three times as long
     * delivers anyway. Mobs walk some 4 blocks a second; the limit leaves room for detours.
     */
    static long walkLimit(Mob mob, BlockPos to) {
        double dx = mob.getX() - (to.getX() + 0.5), dz = mob.getZ() - (to.getZ() + 0.5);
        return 600 + (long) (12 * Math.sqrt(dx * dx + dz * dz));
    }
    /** A pack nobody has seen for this long sends its miners back in. */
    static final long UNSEEN_LEAVE = 600;
    /** A miner not found for this long (unloaded) has left. */
    static final long LOST = 200;
    static final long HIRE_INTERVAL = 100;
    static final double REACH = 2.5, HOME_REACH = 4.0;
    /**
     * Paths asked for in a tick, all miners together: a path is worked out on the server thread (A*, as in the C0.3
     * test), so asking for one every second for every miner, failed or not, is what the miners' work cost (D-41).
     */
    static final int PATHS_PER_TICK = 2;
    /** A walk that finds no path this many times gives up its goal (a face: another one; home: delivers anyway). */
    static final int MAX_FAILED_PATHS = 3;
    /** How close a player may come before a miner drops its pick and fights. */
    static final double CALM_RANGE = 8.0;

    /** What a face is of. */
    enum Kind { STONE, ORE, RARE }

    enum State { SEEK, GOING, DIGGING, HOME }

    static final class Miner {
        final UUID id;
        final UUID pack;
        State state = State.SEEK;
        Resource digs;
        BlockPos face, stand;
        long since, lastSeen;
        /** When it last asked for a path, and how many of its asks for this walk found none. */
        long lastPath = Long.MIN_VALUE / 2;
        int failedPaths;
        /** How long the walk it is on may take. */
        long limit = 600;
        boolean cracked;

        Miner(UUID id, UUID pack, long now) {
            this.id = id;
            this.pack = pack;
            this.since = now;
            this.lastSeen = now;
        }
    }

    /** What a pack's miners know of its ground, and how its crew is doing. */
    static final class Site {
        final Map<Kind, List<BlockPos>> faces = new HashMap<>();
        /** The next column of {@link #RING} to read. */
        int cursor;
        long restUntil;
        long lastSeen = Long.MIN_VALUE / 2;
        long nextHire;
        BlockPos origin;
    }

    private final Live live;
    private final Map<UUID, Miner> miners = new LinkedHashMap<>();
    private final Map<UUID, Site> sites = new HashMap<>();
    private final Random random = new Random();
    private CampBuilder.Sight sight = CampBuilder::seenByPlayer;
    /** Columns read for faces so far and in the busiest tick, for the bridge. */
    long columnsRead, mostColumnsInATick, delivered, lost;
    /** Where the miners' time goes since the last perf reset: looking for faces, choosing who goes out, the miners' own work. */
    long scanNanos, scanMaxNanos, secondNanos, secondMaxNanos, workNanos, workMaxNanos, ticks;
    /** Test bridge only: off sends every miner back in and sends none out. */
    private boolean enabled = true;
    private int pathsThisTick;
    private int scanTurn;

    Miners(Live live) {
        this.live = live;
    }

    void setSight(CampBuilder.Sight sight) {
        this.sight = sight;
    }

    boolean isMiner(UUID mob) {
        return miners.containsKey(mob);
    }

    int count(UUID pack) {
        int n = 0;
        for (Miner m : miners.values()) if (m.pack.equals(pack)) n++;
        return n;
    }

    /** How many miners a pack sends: 2, 3 from a Stronghold, never more than a third of its grunts. */
    static int crewSize(Pack p) {
        int most = p.builtTier >= SettlementTier.STRONGHOLD.level ? 3 : 2;
        return Math.max(0, Math.min(most, p.grunts / 3));
    }

    /** Whether a pack has a settlement its miners can work from. */
    static boolean settled(Pack p) {
        return p.builtTier >= 1 && !p.ruined && p.siteSet && !p.settling;
    }

    static Kind kindFor(Resource r) {
        return switch (r) {
            case ORE -> Kind.ORE;
            case RARE_ORE -> Kind.RARE;
            default -> Kind.STONE;
        };
    }

    static boolean is(BlockState s, Kind kind) {
        return switch (kind) {
            case STONE -> s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER);
            case ORE -> s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES) || s.is(BlockTags.COAL_ORES);
            case RARE -> s.is(BlockTags.GOLD_ORES) || s.is(BlockTags.LAPIS_ORES) || s.is(BlockTags.REDSTONE_ORES)
                    || s.is(BlockTags.DIAMOND_ORES) || s.is(BlockTags.EMERALD_ORES);
        };
    }

    // ---------------------------------------------------------------- every tick

    void setEnabled(MinecraftServer server, boolean on) {
        if (!on) clearAll(server);
        enabled = on;
    }

    void resetStats() {
        scanNanos = scanMaxNanos = secondNanos = secondMaxNanos = workNanos = workMaxNanos = ticks = 0;
        mostColumnsInATick = 0;
    }

    void tick(MinecraftServer server, long gt) {
        Feud f = live.feud();
        if (f.strategist == null || !enabled) {
            if (!miners.isEmpty()) clearAll(server);
            return;
        }
        ticks++;
        pathsThisTick = 0;
        long t0 = System.nanoTime();
        if (gt % 20 == 3) second(server, f, gt);
        long t1 = System.nanoTime();
        scan(f, gt);
        long t2 = System.nanoTime();
        secondNanos += t1 - t0;
        secondMaxNanos = Math.max(secondMaxNanos, t1 - t0);
        scanNanos += t2 - t1;
        scanMaxNanos = Math.max(scanMaxNanos, t2 - t1);
        work(server, f, gt);
        long t3 = System.nanoTime();
        workNanos += t3 - t2;
        workMaxNanos = Math.max(workMaxNanos, t3 - t2);
    }

    private void work(MinecraftServer server, Feud f, long gt) {
        for (Iterator<Miner> it = miners.values().iterator(); it.hasNext(); ) {
            Miner m = it.next();
            Pack p = f.pack(m.pack);
            ServerLevel level = p == null ? null : live.level(p.dimension);
            Mob mob = level != null && level.getEntity(m.id) instanceof Mob e && e.isAlive() ? e : null;
            if (mob == null) {
                if (p == null || gt - m.lastSeen > LOST) { // gone without dying: its load goes back to the face
                    if (p != null) f.loadBack(p, m.id);
                    live.forgetGrunt(m.id);
                    it.remove();
                    live.changed();
                }
                continue;
            }
            m.lastSeen = gt;
            if (!work(level, f, p, m, mob, gt)) {
                uncrack(level, m, mob);
                f.loadBack(p, m.id);
                leave(level, mob);
                it.remove();
                live.changed();
            }
        }
    }

    /** One miner's tick. False when it is done and should go back into the pack. */
    private boolean work(ServerLevel level, Feud f, Pack p, Miner m, Mob mob, long gt) {
        Site site = sites.get(p.id);
        if (site == null || !settled(p)) return false;
        if (fighting(mob)) {
            uncrack(level, m, mob);
            return true;
        }
        switch (m.state) {
            case SEEK -> {
                double[] load = f.load(p, m.id);
                double carried = 0;
                for (double v : load) carried += v;
                m.digs = f.digFor(p);
                if (m.digs == null || carried >= Feud.LOAD - 1e-9) {
                    if (carried <= 0) return false;
                    goHome(m, mob, site, gt);
                    return true;
                }
                BlockPos[] at = pickFace(level, site, m.digs, mob);
                if (at == null) return carried > 0 ? goHome(m, mob, site, gt) : gt - m.since < 600;
                m.face = at[0];
                m.stand = at[1];
                m.state = State.GOING;
                m.since = gt;
                m.failedPaths = 0;
                m.limit = walkLimit(mob, m.stand);
                walk(mob, m, m.stand, gt);
            }
            case GOING -> {
                if (!is(level.getBlockState(m.face), kindOf(level, m.face))) return seekAgain(site, m, gt);
                if (mob.distanceToSqr(m.face.getX() + 0.5, m.face.getY() + 0.5, m.face.getZ() + 0.5) <= REACH * REACH + 1) {
                    mob.getNavigation().stop();
                    m.state = State.DIGGING;
                    m.since = gt;
                } else if (gt - m.since > m.limit) {
                    forget(site, m.face);
                    return seekAgain(site, m, gt);
                } else if (m.failedPaths >= MAX_FAILED_PATHS) { // no way there from here
                    forget(site, m.face);
                    return seekAgain(site, m, gt);
                } else if (gt - m.lastPath >= 20 && mob.getNavigation().isDone()) {
                    walk(mob, m, m.stand, gt);
                }
            }
            case DIGGING -> {
                BlockState s = level.getBlockState(m.face);
                if (s.isAir() || !(is(s, Kind.STONE) || is(s, Kind.ORE) || is(s, Kind.RARE))) {
                    uncrack(level, m, mob);
                    forget(site, m.face);
                    return seekAgain(site, m, gt);
                }
                if (mob.distanceToSqr(m.face.getX() + 0.5, m.face.getY() + 0.5, m.face.getZ() + 0.5) > (REACH + 2) * (REACH + 2)) {
                    uncrack(level, m, mob); // wandered off (its own goals): walk back to the face
                    m.state = State.GOING;
                    m.since = gt;
                    m.failedPaths = 0;
                    walk(mob, m, m.stand, gt);
                    return true;
                }
                mob.getNavigation().stop();
                mob.getLookControl().setLookAt(m.face.getX() + 0.5, m.face.getY() + 0.5, m.face.getZ() + 0.5);
                long t = gt - m.since;
                if (t % 10 == 0) {
                    mob.swing(InteractionHand.MAIN_HAND);
                    SoundType sound = s.getSoundType();
                    level.playSound(null, m.face, sound.getHitSound(), SoundSource.HOSTILE, sound.getVolume() * 0.5f, sound.getPitch() * 0.8f);
                }
                level.destroyBlockProgress(mob.getId(), m.face, (int) ((t / 4) % 10));
                m.cracked = true;
                if (t > 0 && t % 20 == 0) {
                    double got = m.digs == null ? 0 : f.dig(p, m.id, m.digs, DIG_PER_SECOND);
                    if (got < 1e-9) { // full, or the face is bare
                        uncrack(level, m, mob);
                        return goHome(m, mob, site, gt);
                    }
                }
            }
            case HOME -> {
                BlockPos home = site.origin;
                double dx = mob.getX() - (home.getX() + 0.5), dz = mob.getZ() - (home.getZ() + 0.5);
                if (dx * dx + dz * dz <= HOME_REACH * HOME_REACH || gt - m.since > m.limit
                        || m.failedPaths >= MAX_FAILED_PATHS) { // home, or no way home: it gets there all the same
                    if (f.delivered(p, m.id) > 0) {
                        delivered++;
                        live.changed();
                    }
                    m.state = State.SEEK;
                    m.since = gt;
                } else if (gt - m.lastPath >= 20 && mob.getNavigation().isDone()) {
                    walk(mob, m, home, gt);
                }
            }
        }
        return true;
    }

    private static Kind kindOf(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        for (Kind k : Kind.values()) if (is(s, k)) return k;
        return Kind.STONE;
    }

    /** Asks for a path to {@code to}, if this tick's paths aren't spent; a miner whose turn didn't come asks next tick. */
    private void walk(Mob mob, Miner m, BlockPos to, long gt) {
        if (pathsThisTick >= PATHS_PER_TICK) return;
        pathsThisTick++;
        m.lastPath = gt;
        if (!mob.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1.0)) m.failedPaths++;
    }

    private static boolean goHome(Miner m, Mob mob, Site site, long gt) {
        m.state = State.HOME;
        m.since = gt;
        m.limit = 3 * walkLimit(mob, site.origin);
        m.failedPaths = 0;
        m.face = null;
        return true;
    }

    private static boolean seekAgain(Site site, Miner m, long gt) {
        m.state = State.SEEK;
        m.since = gt;
        m.face = null;
        return true;
    }

    private static void forget(Site site, BlockPos face) {
        for (List<BlockPos> l : site.faces.values()) l.removeIf(b -> b.equals(face));
    }

    private void uncrack(ServerLevel level, Miner m, Mob mob) {
        if (!m.cracked || m.face == null) return;
        level.destroyBlockProgress(mob.getId(), m.face, -1);
        m.cracked = false;
    }

    /** A face of the kind {@code r} wants, or a stone face for ore (a seam behind the rock): {face, where to stand}. */
    private static BlockPos[] pickFace(ServerLevel level, Site site, Resource r, Mob mob) {
        Kind want = kindFor(r);
        BlockPos[] best = nearestFace(level, site.faces.get(want), want, mob);
        if (want != Kind.STONE && (best == null || far(site, best[0]))) {
            // no ore near: rock near home beats ore far off (a seam behind the rock); only with neither near do they go far
            BlockPos[] rock = nearestFace(level, site.faces.get(Kind.STONE), Kind.STONE, mob);
            if (rock != null && (best == null || !far(site, rock[0]))) best = rock;
        }
        return best;
    }

    /** Whether a face is out past {@link #FAR} from home. */
    static boolean far(Site site, BlockPos face) {
        double dx = face.getX() - site.origin.getX(), dz = face.getZ() - site.origin.getZ();
        return dx * dx + dz * dz > (double) FAR * FAR;
    }

    private static BlockPos[] nearestFace(ServerLevel level, List<BlockPos> faces, Kind kind, Mob mob) {
        if (faces == null) return null;
        BlockPos[] best = null;
        double bestD = Double.MAX_VALUE;
        for (Iterator<BlockPos> it = faces.iterator(); it.hasNext(); ) {
            BlockPos face = it.next();
            if (!level.hasChunk(face.getX() >> 4, face.getZ() >> 4)) continue;
            BlockPos stand = standFor(level, face, mob.getBbWidth(), mob.getBbHeight());
            if (stand == null || !is(level.getBlockState(face), kind)) {
                it.remove();
                continue;
            }
            double d = mob.distanceToSqr(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            if (d < bestD) {
                bestD = d;
                best = new BlockPos[]{face, stand};
            }
        }
        return best;
    }

    /** Whether a block has a side with nothing solid in it, where a mob could stand: a cheap test before {@link #standFor}. */
    static boolean open(ServerLevel level, BlockPos face) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = face.relative(d);
            if (!level.hasChunk(side.getX() >> 4, side.getZ() >> 4)) continue;
            if (level.getBlockState(side).getCollisionShape(level, side).isEmpty()) return true;
        }
        return false;
    }

    /** Where a mob can stand to dig at {@code face}: beside it, with the face at its feet or its head. */
    static BlockPos standFor(ServerLevel level, BlockPos face, float width, float height) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = face.relative(d);
            for (BlockPos stand : new BlockPos[]{side, side.below()}) {
                if (!level.hasChunk(stand.getX() >> 4, stand.getZ() >> 4)) continue;
                if (CampBuilder.safeToStand(level, stand, width, height)) return stand;
            }
        }
        return null;
    }

    private static boolean fighting(Mob m) {
        LivingEntity target = m.getTarget();
        if (target == null || !target.isAlive()) return false;
        if (target instanceof Player p) {
            if (p.isSpectator()) return false;
            if (m.getLastHurtByMob() != p && m.distanceToSqr(p) > CALM_RANGE * CALM_RANGE) { // mind the work
                m.setTarget(null);
                m.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                m.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- every second: who goes out

    private void second(MinecraftServer server, Feud f, long gt) {
        for (Pack p : new ArrayList<>(f.packs.values())) {
            Site site = sites.get(p.id);
            if (!settled(p)) {
                if (site != null) sendBackIn(server, f, p);
                continue;
            }
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            BlockPos origin = new BlockPos(p.siteX, p.siteY, p.siteZ);
            boolean seen = sight.seen(server, level, origin, FAR);
            if (site == null) {
                if (!seen || f.digFor(p) == null) continue;
                site = new Site();
                sites.put(p.id, site);
            }
            if (!origin.equals(site.origin)) { // a new site: start over
                site.faces.clear();
                site.cursor = 0;
                site.restUntil = 0;
                site.origin = origin;
            }
            if (seen) site.lastSeen = gt;
            else if (gt - site.lastSeen > UNSEEN_LEAVE) {
                sendBackIn(server, f, p);
                continue;
            }
            if (!seen || f.digFor(p) == null || gt < site.nextHire) continue;
            if (count(p.id) >= crewSize(p)) continue;
            if (site.faces.values().stream().allMatch(List::isEmpty)) continue; // nowhere to dig yet
            Mob mob = live.hireMiner(level, p, origin);
            site.nextHire = gt + HIRE_INTERVAL;
            if (mob == null) continue;
            mob.addTag(TAG);
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(p.builtTier >= SettlementTier.STRONGHOLD.level ? Items.IRON_PICKAXE : Items.STONE_PICKAXE));
            CampBuilder.outfitCrew(mob);
            miners.put(mob.getUUID(), new Miner(mob.getUUID(), p.id, gt));
        }
        sites.keySet().removeIf(id -> f.pack(id) == null);
    }

    /** Every miner of a pack leaves; what they carry goes back to the face. */
    private void sendBackIn(MinecraftServer server, Feud f, Pack p) {
        ServerLevel level = live.level(p.dimension);
        for (Iterator<Miner> it = miners.values().iterator(); it.hasNext(); ) {
            Miner m = it.next();
            if (!m.pack.equals(p.id)) continue;
            f.loadBack(p, m.id);
            if (level != null && level.getEntity(m.id) instanceof Mob mob) {
                uncrack(level, m, mob);
                leave(level, mob);
            } else {
                live.forgetGrunt(m.id);
            }
            it.remove();
            live.changed();
        }
        sites.remove(p.id);
    }

    private void leave(ServerLevel level, Mob mob) {
        live.forgetGrunt(mob.getUUID());
        if (level.getNearestPlayer(mob, 96) != null) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, mob.getX(), mob.getY() + 0.8, mob.getZ(),
                    8, 0.3, 0.6, 0.3, 0.02);
        }
        mob.discard();
    }

    // ---------------------------------------------------------------- looking for faces, a few columns a tick

    /**
     * Packs with no face at all read first, in turn, the whole budget shared among them; the others, which already
     * have somewhere to dig and only look for more (rare ore is seldom found, so their list is seldom full), get what
     * is left. Otherwise a pack with nothing near waits behind every other pack's endless search (D-42).
     */
    private void scan(Feud f, long gt) {
        int budget = SCAN_COLUMNS_PER_TICK, used = 0;
        List<Map.Entry<UUID, Site>> hungry = new ArrayList<>(), rest = new ArrayList<>();
        for (Map.Entry<UUID, Site> e : sites.entrySet()) {
            Site site = e.getValue();
            if (site.origin == null || gt < site.restUntil || gt - site.lastSeen > 40 || full(site)) continue;
            (none(site) ? hungry : rest).add(e);
        }
        for (List<Map.Entry<UUID, Site>> group : List.of(hungry, rest)) {
            for (int i = 0; i < group.size() && budget > 0; i++) {
                Map.Entry<UUID, Site> e = group.get((scanTurn + i) % group.size());
                Site site = e.getValue();
                Pack p = f.pack(e.getKey());
                ServerLevel level = p == null ? null : live.level(p.dimension);
                if (level == null) continue;
                int share = Math.max(2, budget / (group.size() - i)); // one pack alone uses the whole budget
                for (int k = 0; k < share && budget > 0 && !full(site); k++) {
                    budget--;
                    used++;
                    int[] off = RING[site.cursor];
                    int x = site.origin.getX() + off[0], z = site.origin.getZ() + off[1];
                    // with territory, miners dig on the pack's own ground (TERRITORY.md)
                    if (!f.territorial() || p.cells.size() < 2 || p.cells.contains(io.github.pirut.bloodfeud.feud.territory.Territory.key(x >> 4, z >> 4))) {
                        readColumn(level, site, x, z);
                    }
                    if (++site.cursor >= RING.length) { // read it all: rest, then read again (the ground may have changed)
                        site.cursor = 0;
                        site.restUntil = gt + SEARCH_REST;
                        break;
                    }
                }
            }
        }
        scanTurn++;
        columnsRead += used;
        mostColumnsInATick = Math.max(mostColumnsInATick, used);
    }

    private static boolean none(Site site) {
        for (List<BlockPos> l : site.faces.values()) if (!l.isEmpty()) return false;
        return true;
    }

    private static boolean full(Site site) {
        for (Kind k : Kind.values()) if (site.faces.getOrDefault(k, List.of()).size() < FACES) return false;
        return true;
    }

    private static int[][] ring() {
        java.util.Comparator<int[]> nearest = java.util.Comparator.<int[]>comparingInt(o -> o[0] * o[0] + o[1] * o[1])
                .thenComparingDouble(o -> Math.atan2(o[1], o[0]));
        List<int[]> near = new ArrayList<>(), far = new ArrayList<>();
        for (int dx = -FARTHEST; dx <= FARTHEST; dx++) {
            for (int dz = -FARTHEST; dz <= FARTHEST; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 >= NEAR * NEAR && d2 <= FAR * FAR) near.add(new int[]{dx, dz});
                else if (d2 > FAR * FAR && d2 <= FARTHEST * FARTHEST && dx % FAR_STEP == 0 && dz % FAR_STEP == 0) far.add(new int[]{dx, dz});
            }
        }
        near.sort(nearest);
        far.sort(nearest);
        near.addAll(far);
        return near.toArray(new int[0][]);
    }


    private static void readColumn(ServerLevel level, Site site, int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) return;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = top; y > top - DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            for (Kind k : Kind.values()) {
                if (!is(s, k)) continue;
                List<BlockPos> faces = site.faces.computeIfAbsent(k, kk -> new ArrayList<>());
                if (faces.size() >= FACES || faces.contains(at)) break;
                // a few reads first: rock with nothing open beside it (most of it, under ground) is no face, and
                // standFor reads dozens of blocks (D-41); then a zombie's box: the miners are grunts of every family
                if (open(level, at) && standFor(level, at, 0.6f, 1.95f) != null) faces.add(at.immutable());
                break;
            }
        }
    }

    // ---------------------------------------------------------------- deaths and stops

    /**
     * A miner died: its load falls where it died and the pack has lost it. True if it was a miner. The grunt it was is
     * the caller's business, as for any member.
     */
    boolean died(Mob mob) {
        Miner m = miners.remove(mob.getUUID());
        if (m == null) return false;
        Feud f = live.feud();
        Pack p = f.pack(m.pack);
        if (p == null) return true;
        if (mob.level() instanceof ServerLevel level) uncrack(level, m, mob);
        double[] load = f.loadLost(p, m.id);
        drop(mob, Items.COBBLESTONE, load[Resource.STONE.ordinal()] * 8);
        drop(mob, Items.RAW_IRON, load[Resource.ORE.ordinal()] * 2);
        drop(mob, Items.DIAMOND, load[Resource.RARE_ORE.ordinal()]);
        double total = 0;
        for (double v : load) total += v;
        if (total > 0) lost++;
        return true;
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

    /** At server stop (or the strategy turned off): every miner leaves, its load back at the face. */
    void clearAll(MinecraftServer server) {
        Feud f = live.feud();
        for (Miner m : miners.values()) {
            Pack p = f.pack(m.pack);
            if (p == null) continue;
            f.loadBack(p, m.id);
            ServerLevel level = live.level(p.dimension);
            if (level != null && level.getEntity(m.id) instanceof Mob mob) {
                uncrack(level, m, mob);
                live.forgetGrunt(m.id);
                mob.discard();
            } else {
                live.forgetGrunt(m.id);
            }
        }
        miners.clear();
        sites.clear();
    }

    // ---------------------------------------------------------------- for the bridge

    List<String> report() {
        Feud f = live.feud();
        List<String> out = new ArrayList<>();
        double n = Math.max(1, ticks);
        out.add("mine miners=" + miners.size() + " sites=" + sites.size() + " delivered=" + delivered + " lost=" + lost
                + " columns=" + columnsRead + " mostColumnsInATick=" + mostColumnsInATick + " enabled=" + enabled
                + String.format(java.util.Locale.ROOT,
                " scanMeanMs=%.4f scanMaxMs=%.3f secondMeanMs=%.4f secondMaxMs=%.3f workMeanMs=%.4f workMaxMs=%.3f",
                scanNanos / n / 1e6, scanMaxNanos / 1e6, secondNanos / n / 1e6, secondMaxNanos / 1e6,
                workNanos / n / 1e6, workMaxNanos / 1e6));
        for (Pack p : f.packs.values()) {
            Site site = sites.get(p.id);
            double face = 0, held = 0;
            for (Resource r : Resource.values()) {
                face += p.face[r.ordinal()];
                held += Feud.held(p, r);
            }
            if (site == null && face <= 0 && p.loads.isEmpty()) continue;
            Resource digs = f.digFor(p);
            StringBuilder sb = new StringBuilder("pack ").append(p.id).append(" settled=").append(settled(p))
                    .append(" grunts=").append(p.grunts).append(" digs=").append(digs == null ? "-" : digs.key())
                    .append(" miners=").append(count(p.id)).append(" faces=");
            if (site == null) sb.append("-");
            else for (Kind k : Kind.values()) sb.append(k.name().toLowerCase(java.util.Locale.ROOT)).append(':')
                    .append(site.faces.getOrDefault(k, List.of()).size()).append(k == Kind.RARE ? "" : ",");
            if (site != null) {
                int farFaces = 0;
                for (List<BlockPos> l : site.faces.values()) for (BlockPos b : l) if (far(site, b)) farFaces++;
                sb.append(" farFaces=").append(farFaces).append(" read=").append(site.cursor).append('/').append(RING.length);
            }
            for (Resource r : new Resource[]{Resource.STONE, Resource.ORE, Resource.RARE_ORE}) {
                String k = r == Resource.RARE_ORE ? "rare" : r.key();
                double carried = 0;
                for (double[] l : p.loads.values()) carried += l[r.ordinal()];
                sb.append(String.format(java.util.Locale.ROOT, " %s=%.3f/%.3f/%.3f", k, p.stores[r.ordinal()], p.face[r.ordinal()], carried));
            }
            sb.append(String.format(java.util.Locale.ROOT, " held=%.4f", held));
            out.add(sb.toString());
        }
        return out;
    }

    /** Where each miner is and what it does, for the bridge. */
    List<String> who() {
        List<String> out = new ArrayList<>();
        Feud f = live.feud();
        for (Miner m : miners.values()) {
            Pack p = f.pack(m.pack);
            double load = 0;
            if (p != null) for (double v : f.load(p, m.id)) load += v;
            out.add("miner " + m.id + " pack=" + m.pack + " state=" + m.state + String.format(java.util.Locale.ROOT, " load=%.3f", load)
                    + " digs=" + (m.digs == null ? "-" : m.digs.key())
                    + " face=" + (m.face == null ? "-" : m.face.toShortString()));
        }
        return out;
    }
}
