package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Worksite;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import io.github.pirut.bloodfeud.game.camp.CampBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Worksites in the world (WORKSITES.md, W2): finding room for each on its chunk, putting its blocks down (by a crew in
 * front of a player, quickly as far as the engine says it was built off screen), noticing what went missing, putting it
 * back as the pack mends it, and keeping its barrel's items in step with its stock. Only ever on loaded ground, read
 * straight from the loaded chunk (D-45); no ground is loaded for it. Every block a worksite puts down follows from its
 * blueprint, so only how many steps were taken is saved ({@link Placed}).
 */
final class Works {
    /** Steps put down quickly in a tick, all worksites together, and how many already-done steps may be looked at. */
    static final int OPS_PER_TICK = 6, LOOKS_PER_TICK = 48;
    /** Spots tried for a worksite's room in a tick, all worksites together. */
    static final int SITE_TRIES_PER_TICK = 2;
    /** A crew in sight puts a step down this often (ticks). */
    static final int CREW_STEP = 6;
    /** How far a crew may stand from a block it puts down. */
    static final double CREW_REACH = 7;
    /** Items in a barrel for one unit of stock. */
    static final int ITEMS_PER_UNIT = 8;
    /** The most of a pack's stores a hall's barrel shows, in units. */
    static final double HALL_SHOWN = 3;
    /** How near a player must be to a barrel to have taken from it. */
    static final double BARREL_RANGE = 6;
    /** How far round a spot only natural ground may be (never by a player's build). */
    static final int CLEAR = 2;
    /** A crew whose worksite nobody has seen for this long goes back into the pack. */
    static final long UNSEEN_LEAVE = 600;
    static final String CREW_TAG = "bloodfeud.workcrew";

    /** What the game put down for a worksite: with whose blocks (the family and colour it was built in), and how far. */
    static final class Placed {
        final String dimension;
        final Family family;
        int color;
        /** Steps of its blueprint taken so far. */
        int done;

        Placed(String dimension, Family family, int color, int done) {
            this.dimension = dimension;
            this.family = family;
            this.color = color;
            this.done = done;
        }
    }

    private static final class Crew {
        final UUID mob;
        final long site;
        long lastSeen;
        long nextStep;

        Crew(UUID mob, long site, long now) {
            this.mob = mob;
            this.site = site;
            this.lastSeen = now;
        }
    }

    private final Live live;
    private CampBuilder.Sight sight = CampBuilder::seenByPlayer;
    /** Each worksite's blueprint, worked out once for its spot. */
    private final Map<Long, List<WorkBlueprint.Step>> steps = new HashMap<>();
    private final Map<Long, Long> stepsFor = new HashMap<>();
    /** Where the search for room has got to, per worksite. */
    private final Map<Long, Integer> searched = new HashMap<>();
    /** Worksites with spots that couldn't be judged in this pass of the search (their ground wasn't loaded). */
    private final java.util.Set<Long> unknown = new java.util.HashSet<>();
    private final Map<Long, Integer> passes = new HashMap<>();
    /** Searches of a chunk that had spots it couldn't judge before it is given up. */
    static final int MAX_PASSES = 3;
    /** Why spots were turned down, and how often (for the bridge). */
    final Map<String, Integer> refusals = new java.util.TreeMap<>();
    /** How many of our items each barrel held at the last look. */
    private final Map<Long, Integer> barrelSeen = new HashMap<>();
    /** How many of each worksite's blocks were missing at the last look. */
    private final Map<Long, Integer> missingSeen = new HashMap<>();
    private final Map<Long, Crew> crews = new HashMap<>();
    private final Map<Long, Long> seenAt = new HashMap<>();
    private int cursor;
    /** For the bridge: steps put down quickly and by crews, worksites sited and given up, robberies, wrecks seen. */
    long fastSteps, crewSteps, sited, noRoom, robberies, wrecks, siteCalls, unloadedSkips;
    long nanos, maxNanos, ticks;

    Works(Live live) {
        this.live = live;
    }

    void setSight(CampBuilder.Sight sight) {
        this.sight = sight;
    }

    boolean isCrew(UUID mob) {
        for (Crew c : crews.values()) if (c.mob.equals(mob)) return true;
        return false;
    }

    // ---------------------------------------------------------------- each tick

    void tick(MinecraftServer server, long gt) {
        long t0 = System.nanoTime();
        try {
            Feud f = live.feud();
            if (!f.working()) {
                if (!crews.isEmpty()) clearAll(server);
                return;
            }
            List<Object[]> all = new ArrayList<>();
            for (Pack p : f.packs.values()) for (Worksite w : p.worksites) all.add(new Object[]{p, w});
            if (all.isEmpty()) return;
            int ops = OPS_PER_TICK, looks = LOOKS_PER_TICK, tries = SITE_TRIES_PER_TICK;
            for (int i = 0; i < all.size() && (ops > 0 || tries > 0); i++) {
                Object[] e = all.get(Math.floorMod(cursor + i, all.size()));
                Pack p = (Pack) e[0];
                Worksite w = (Worksite) e[1];
                ServerLevel level = live.level(p.dimension);
                if (level == null || level.getChunkSource().getChunkNow(Territory.cx(w.cell), Territory.cz(w.cell)) == null) {
                    if (w.pos == Worksite.NOWHERE) unloadedSkips++;
                    continue;
                }
                if (w.pos == Worksite.NOWHERE) {
                    if (tries > 0) {
                        tries--;
                        siteCalls++;
                        site(level, f, p, w);
                    }
                    continue;
                }
                if (ops <= 0) continue;
                int[] used = work(server, level, f, p, w, gt, ops, looks);
                ops -= used[0];
                looks -= used[1];
            }
            cursor++;
            if (gt % 20 == 9) crews(server, f, gt);
            if (gt % 40 == 21) barrels(f);
            live.data().worksBuilt.keySet().removeIf(id -> f.worksite(id) == null && !crews.containsKey(id));
        } finally {
            long took = System.nanoTime() - t0;
            nanos += took;
            maxNanos = Math.max(maxNanos, took);
            ticks++;
        }
    }

    /** A loaded worksite's turn: put down what is due, notice what is missing. Returns {steps put down, looks taken}. */
    private int[] work(MinecraftServer server, ServerLevel level, Feud f, Pack p, Worksite w, long gt, int ops, int looks) {
        List<WorkBlueprint.Step> s = steps(level, p, w);
        if (s == null) return new int[]{0, 0};
        Placed placed = placed(p, w);
        if (placed.color != p.color) rebanner(level, p, w, placed, s);
        int counted = WorkBlueprint.counted(s);
        // as far as it was built off screen, quickly; further only by a crew in sight
        int target = w.whole() ? s.size() : (int) Math.floor(w.built * s.size());
        int put = 0, looked = 0;
        while (placed.done < target && put < ops && looked < looks) {
            WorkBlueprint.Step st = s.get(placed.done);
            looked++;
            if (!loaded(level, st.pos())) return new int[]{put, looked};
            if (place(level, st)) put++;
            placed.done++;
            fastSteps++;
            live.changed();
        }
        if (placed.done >= s.size() && !w.whole()) f.building(w, 1);
        // what is left of it, once in a while
        if (placed.done >= s.size() && (gt + w.id) % 100 == 0) {
            int missing = 0;
            List<WorkBlueprint.Step> gone = new ArrayList<>();
            for (WorkBlueprint.Step st : s) {
                if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL) continue;
                if (!loaded(level, st.pos())) return new int[]{put, looked + s.size()};
                if (!st.matches(level.getBlockState(st.pos()))) {
                    gone.add(st);
                    if (st.role() != WorkBlueprint.Role.CROP) missing++;
                }
            }
            // only new losses count: blocks still missing that the pack has since mended are on their way back
            int seenBefore = missingSeen.getOrDefault(w.id, 0);
            double standing = 1 - missing / (double) Math.max(1, counted);
            if (missing > seenBefore && standing < w.condition - 1e-9) {
                f.wrecked(p, w, null, null, standing, live.now());
                wrecks++;
                live.changed();
            }
            missingSeen.put(w.id, missing);
            // put back what the pack has mended (and replant crops, which cost nothing), quickly while unseen
            if (!seen(server, level, w, gt)) {
                int allowed = (int) Math.floor((1 - w.condition) * counted + 1e-9);
                int back = 0;
                for (WorkBlueprint.Step st : gone) {
                    if (st.role() != WorkBlueprint.Role.CROP && missing - back <= allowed) continue;
                    if (place(level, st) && st.role() != WorkBlueprint.Role.CROP) back++;
                }
                if (back > 0) {
                    f.mended(w, 1 - (missing - back) / (double) Math.max(1, counted));
                    missingSeen.put(w.id, missing - back);
                }
            }
        }
        return new int[]{put, looked};
    }

    private boolean seen(MinecraftServer server, ServerLevel level, Worksite w, long gt) {
        boolean seen = sight.seen(server, level, BlockPos.of(w.pos), WorkBlueprint.radius(w.kind) + 2);
        if (seen) seenAt.put(w.id, gt);
        return seen;
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    /**
     * Puts a step's block down unless a player's block is in the way (which stays: the step is skipped). Returns
     * whether anything changed.
     */
    static boolean place(ServerLevel level, WorkBlueprint.Step st) {
        BlockPos at = st.pos();
        BlockState now = level.getBlockState(at);
        if (st.role() == WorkBlueprint.Role.CLEAR) {
            if (now.isAir() || !Markers.natural(now) || now.is(Blocks.WATER) || now.is(Blocks.LAVA)) return false;
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            return true;
        }
        if (st.role() == WorkBlueprint.Role.FILL) {
            if (st.matches(now) || !(now.isAir() || (now.canBeReplaced() && Markers.natural(now)))) return false;
            level.setBlock(at, st.state(), Block.UPDATE_ALL);
            return true;
        }
        if (st.matches(now) && !(st.state().is(Blocks.FARMLAND) && now.is(Blocks.DIRT))) return false;
        if (!now.isAir() && !Markers.natural(now) && !ours(now) && level.getBlockEntity(at) != null) return false;
        if (!now.isAir() && !Markers.natural(now) && !ours(now)) return false;
        BlockState s = st.state();
        if (st.role() == WorkBlueprint.Role.PART) s = Block.updateFromNeighbourShapes(s, level, at);
        level.setBlock(at, s, Block.UPDATE_ALL);
        return true;
    }

    /** Blocks a worksite may put down over its own earlier ones (a crop, a trodden farmland, a banner). */
    private static boolean ours(BlockState s) {
        return s.is(Blocks.FARMLAND) || s.is(BlockTags.CROPS) || s.is(Blocks.NETHER_WART) || s.is(BlockTags.BANNERS)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.COARSE_DIRT);
    }

    /** Whether every block of a worksite has been put down in the world (its animals and workers wait for it). */
    boolean standing(ServerLevel level, Pack p, Worksite w) {
        List<WorkBlueprint.Step> s = steps(level, p, w);
        Placed pl = live.data().worksBuilt.get(w.id);
        return s != null && pl != null && pl.done >= s.size();
    }

    private Placed placed(Pack p, Worksite w) {
        return live.data().worksBuilt.computeIfAbsent(w.id, k -> new Placed(p.dimension, p.family, p.color, 0));
    }

    /** A worksite under a new pack's colours: its banner changes (its other blocks stay as they were built). */
    private void rebanner(ServerLevel level, Pack p, Worksite w, Placed placed, List<WorkBlueprint.Step> s) {
        placed.color = p.color;
        steps.remove(w.id);
        for (WorkBlueprint.Step st : s) {
            if (st.role() != WorkBlueprint.Role.BANNER || !loaded(level, st.pos())) continue;
            if (level.getBlockState(st.pos()).getBlock() instanceof net.minecraft.world.level.block.BannerBlock) {
                level.setBlock(st.pos(), WorkBlueprint.banner(p.color, Direction.from2DDataValue(w.facing)), Block.UPDATE_ALL);
            }
        }
        live.changed();
    }

    List<WorkBlueprint.Step> steps(ServerLevel level, Pack p, Worksite w) {
        if (w.pos == Worksite.NOWHERE) return null;
        List<WorkBlueprint.Step> s = steps.get(w.id);
        if (s != null && stepsFor.getOrDefault(w.id, Long.MIN_VALUE) == w.pos) return s;
        Placed placed = placed(p, w);
        s = WorkBlueprint.steps(w.kind, BlockPos.of(w.pos), Direction.from2DDataValue(w.facing), placed.family, placed.color,
                w.variant, level.dimensionType().ultraWarm());
        steps.put(w.id, s);
        stepsFor.put(w.id, w.pos);
        return s;
    }

    // ---------------------------------------------------------------- room for a worksite

    /** Tries the next spot of a worksite's chunk; with none left, the engine is told there is no room. */
    private void site(ServerLevel level, Feud f, Pack p, Worksite w) {
        List<int[]> spots = candidates(w.kind);
        int i = searched.getOrDefault(w.id, 0);
        if (i >= spots.size()) {
            searched.remove(w.id);
            // some spots couldn't be judged (ground not loaded): all again, a few times, then the chunk is given up
            if (unknown.remove(w.id) && passes.merge(w.id, 1, Integer::sum) < MAX_PASSES) return;
            passes.remove(w.id);
            f.noRoom(p, w);
            noRoom++;
            live.changed();
            return;
        }
        int x = Territory.cx(w.cell) * 16 + spots.get(i)[0], z = Territory.cz(w.cell) * 16 + spots.get(i)[1];
        Object[] found = room(level, w.kind, x, z, p);
        searched.put(w.id, i + 1);
        if (found == NOT_LOADED) { // the ground round it isn't loaded: no room isn't known yet
            unknown.add(w.id);
            refusals.merge("unloaded", 1, Integer::sum);
            return;
        }
        if (found == null) return;
        BlockPos pos = (BlockPos) found[0];
        Direction facing = (Direction) found[1];
        f.sited(w, pos.asLong(), facing.get2DDataValue(), (String) found[2]);
        searched.remove(w.id);
        unknown.remove(w.id);
        sited++;
        live.changed();
    }

    /** Spots in a chunk to try, middle first: the whole footprint within the chunk (a fishery: any shore column). */
    static List<int[]> candidates(Worksite.Kind kind) {
        int r = kind == Worksite.Kind.FISHERY ? 0 : WorkBlueprint.radius(kind);
        List<int[]> out = new ArrayList<>();
        for (int x = r; x <= 15 - r; x++) for (int z = r; z <= 15 - r; z++) out.add(new int[]{x, z});
        out.sort(java.util.Comparator.comparingDouble(o -> Math.hypot(o[0] - 7.5, o[1] - 7.5)));
        return out;
    }

    /** Why the last spot was turned down, for the bridge. */
    String refusedWhy = "-";

    private Object[] refused(String why) {
        refusedWhy = why;
        int cut = why.indexOf(' ');
        refusals.merge(cut < 0 ? why : why.substring(0, cut), 1, Integer::sum);
        return null;
    }

    /** What {@link #room} says when the ground round a spot isn't all loaded. */
    static final Object[] NOT_LOADED = new Object[0];

    /** {spot, facing, variant} if a worksite of this kind fits at (x, z), null if not, {@link #NOT_LOADED} if unknown. */
    Object[] room(ServerLevel level, Worksite.Kind kind, int x, int z, Pack p) {
        LevelChunk here = chunk(level, x, z);
        if (here == null) return NOT_LOADED;
        int y = here.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15); // a chunk gives the top block itself
        BlockPos ground = new BlockPos(x, y, z);
        boolean nether = level.dimensionType().ultraWarm();
        if (crowded(level, ground, kind)) return refused("crowded");
        if (bySettlement(p, ground, kind)) return refused("settlement");
        if (kind == Worksite.Kind.FISHERY) {
            Object[] at = shore(level, ground);
            return at == null ? refused("noshore") : at;
        }
        int r = WorkBlueprint.radius(kind);
        for (int dx = -r - CLEAR; dx <= r + CLEAR; dx++) {
            for (int dz = -r - CLEAR; dz <= r + CLEAR; dz++) {
                LevelChunk c = chunk(level, x + dx, z + dz);
                if (c == null) return NOT_LOADED;
                boolean inside = Math.abs(dx) <= r && Math.abs(dz) <= r;
                int top = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (x + dx) & 15, (z + dz) & 15); // a chunk gives the top block itself
                BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x + dx, top, z + dz);
                BlockState g = c.getBlockState(at);
                if (inside) {
                    if (Math.abs(top - y) > WorkBlueprint.LEVEL) return refused("steep"); // too steep to level
                    if (!Markers.firm(g) || !g.getFluidState().isEmpty()) return refused("ground " + g);
                    if (kind == Worksite.Kind.FARM && !nether && !g.is(BlockTags.DIRT) && !g.is(Blocks.GRASS_BLOCK)) return refused("not earth " + g);
                    for (int ly = y + 1; ly <= y + 3; ly++) {
                        BlockState s = c.getBlockState(at.setY(ly));
                        if (!s.getFluidState().isEmpty()) return refused("in the way " + s);
                        if (ly <= top) { // ground above the level: cut away, if it is plain earth or rock
                            if (!Markers.firm(s)) return refused("in the way " + s);
                        } else if (!(s.isAir() || s.canBeReplaced() || s.is(BlockTags.LEAVES))) {
                            return refused("in the way " + s);
                        }
                    }
                }
                for (int ly = Math.min(top, y) - 1; ly <= y + 3; ly++) {
                    at.setY(ly);
                    if (c.getBlockEntity(at) != null || !Markers.natural(c.getBlockState(at))) return refused("built " + c.getBlockState(at) + "@" + at.toShortString());
                }
            }
        }
        String variant = switch (kind) {
            case FARM -> nether ? "nether_wart" : crop(level.getBiome(ground));
            case PEN -> animal(level.getBiome(ground));
            case LUMBER -> wood(level, ground);
            default -> "";
        };
        if (variant == null) return refused("no trees"); // a lumber camp with no trees round it
        return new Object[]{ground, towardHome(ground, p), variant};
    }

    /** Whether another worksite (any pack's) stands, or will stand, too close to one of this kind at {@code at}. */
    private boolean crowded(ServerLevel level, BlockPos at, Worksite.Kind kind) {
        String dim = Live.dim(level);
        int reach = WorkBlueprint.radius(kind) + (kind == Worksite.Kind.FISHERY ? WorkBlueprint.JETTY : 0) + CLEAR;
        for (Pack o : live.feud().packs.values()) {
            if (!o.dimension.equals(dim)) continue;
            for (Worksite w : o.worksites) {
                if (w.pos == Worksite.NOWHERE) continue;
                BlockPos b = BlockPos.of(w.pos);
                int other = WorkBlueprint.radius(w.kind) + (w.kind == Worksite.Kind.FISHERY ? WorkBlueprint.JETTY : 0);
                if (Math.abs(b.getX() - at.getX()) <= reach + other && Math.abs(b.getZ() - at.getZ()) <= reach + other) return true;
            }
        }
        return false;
    }

    /** How far from a settlement's middle no worksite stands: the largest settlement, a town, and a margin. */
    static final int SETTLEMENT_CLEAR = io.github.pirut.bloodfeud.feud.SettlementTier.TOWN.radius + 3;

    /** Whether a worksite here would stand where the pack's settlement is, or will be when it grows. */
    static boolean bySettlement(Pack p, BlockPos at, Worksite.Kind kind) {
        int cx = p.siteSet ? p.siteX : p.campX(), cz = p.siteSet ? p.siteZ : p.campZ();
        int reach = WorkBlueprint.radius(kind) + (kind == Worksite.Kind.FISHERY ? WorkBlueprint.JETTY : 0);
        return Math.max(Math.abs(at.getX() - cx), Math.abs(at.getZ() - cz)) - reach < SETTLEMENT_CLEAR;
    }

    private static Direction towardHome(BlockPos at, Pack p) {
        int dx = p.campX() - at.getX(), dz = p.campZ() - at.getZ();
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** How far round a shore spot the ground must be loaded to judge it. */
    private static final int JETTY_REACH = WorkBlueprint.JETTY + CLEAR;

    /** A shore: firm natural ground at the water's level with open water in front for a jetty, and room behind. */
    private static Object[] shore(ServerLevel level, BlockPos ground) {
        for (int dx = -JETTY_REACH; dx <= JETTY_REACH; dx += JETTY_REACH)
            for (int dz = -JETTY_REACH; dz <= JETTY_REACH; dz += JETTY_REACH)
                if (chunk(level, ground.getX() + dx, ground.getZ() + dz) == null) return NOT_LOADED;
        LevelChunk c = chunk(level, ground.getX(), ground.getZ());
        BlockState g = c.getBlockState(ground);
        if (!Markers.firm(g) || !g.getFluidState().isEmpty()) return null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            WorkBlueprint.Grid grid = new WorkBlueprint.Grid(ground, d);
            boolean ok = true;
            for (int lz = 1; lz <= WorkBlueprint.JETTY && ok; lz++) {
                for (int lx = 0; lx <= 1 && ok; lx++) {
                    BlockPos at = grid.at(lx, 0, lz);
                    if (!loaded(level, at)) ok = false;
                    else {
                        BlockState s = level.getBlockState(at);
                        ok = s.is(Blocks.WATER) && s.getFluidState().isSource() && level.getBlockState(at.above()).isAir();
                    }
                }
            }
            if (!ok) continue;
            // room on the shore for the barrel and the banner's pillar, and nothing built round them
            for (BlockPos at : new BlockPos[]{grid.at(0, 0, -1), grid.at(-1, 0, 0)}) {
                if (!loaded(level, at)) {
                    ok = false;
                    break;
                }
                BlockState s = level.getBlockState(at);
                if (!Markers.firm(s) || !level.getBlockState(at.above()).isAir() || !level.getBlockState(at.above(2)).isAir()) ok = false;
            }
            if (!ok) continue;
            for (int dx = -CLEAR; dx <= CLEAR && ok; dx++)
                for (int dz = -CLEAR; dz <= CLEAR && ok; dz++)
                    for (int dy = -1; dy <= 3 && ok; dy++) {
                        BlockPos at = ground.offset(dx, dy, dz);
                        if (!loaded(level, at) || level.getBlockEntity(at) != null || !Markers.natural(level.getBlockState(at))) ok = false;
                    }
            if (!ok) continue;
            Holder<Biome> b = level.getBiome(ground);
            String fish = b.is(BiomeTags.IS_RIVER) || b.value().getBaseTemperature() < 0.3 ? "salmon" : "cod";
            return new Object[]{ground, d, fish};
        }
        return null;
    }

    private static LevelChunk chunk(ServerLevel level, int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    /** The crop a farm grows, by the land: carrots in the cold, potatoes by forests, beetroot in dry land, wheat else. */
    static String crop(Holder<Biome> b) {
        if (b.value().getBaseTemperature() < 0.3) return "carrots";
        if (b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA)) return "potatoes";
        if (b.is(BiomeTags.IS_SAVANNA) || !b.value().hasPrecipitation()) return "beetroots";
        return "wheat";
    }

    /** The animal a pen keeps: cows on open grass, sheep on hills and in the cold, pigs by forests, chickens else. */
    static String animal(Holder<Biome> b) {
        if (b.is(Biomes.PLAINS) || b.is(Biomes.SUNFLOWER_PLAINS) || b.is(Biomes.MEADOW) || b.is(BiomeTags.IS_SAVANNA)) return "cow";
        if (b.is(BiomeTags.IS_HILL) || b.is(Biomes.WINDSWEPT_HILLS) || b.value().getBaseTemperature() < 0.3) return "sheep";
        if (b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA)) return "pig";
        return "chicken";
    }

    /** The wood of the trees round a spot ("oak", "spruce", "crimson"...), or null with too few trees near. */
    static String wood(ServerLevel level, BlockPos at) {
        Map<String, Integer> found = new HashMap<>();
        int trees = 0;
        for (int dx = -12; dx <= 12; dx++) {
            for (int dz = -12; dz <= 12; dz++) {
                LevelChunk c = chunk(level, at.getX() + dx, at.getZ() + dz);
                if (c == null) continue;
                int top = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (at.getX() + dx) & 15, (at.getZ() + dz) & 15); // a chunk gives the top block itself
                BlockState s = c.getBlockState(new BlockPos(at.getX() + dx, top, at.getZ() + dz));
                if (!s.is(BlockTags.LOGS)) continue;
                String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
                if (id.startsWith("stripped_")) continue;
                String kind = id.replace("_log", "").replace("_stem", "").replace("_wood", "").replace("_hyphae", "");
                found.merge(kind, 1, Integer::sum);
                trees++;
            }
        }
        if (trees < 3) return null;
        return found.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse("oak");
    }

    // ---------------------------------------------------------------- crews in sight

    /** Once a second: worksites in sight with work to do get a crew; crews put blocks down; crews with nothing to do leave. */
    private void crews(MinecraftServer server, Feud f, long gt) {
        for (Pack p : f.packs.values()) {
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            for (Worksite w : p.worksites) {
                if (w.pos == Worksite.NOWHERE || crews.containsKey(w.id)) continue;
                if (!loaded(level, BlockPos.of(w.pos)) || !due(level, p, w)) continue;
                if (!seen(server, level, w, gt) || p.grunts < 2) continue;
                Mob mob = live.hireMiner(level, p, BlockPos.of(w.pos).above());
                if (mob == null) continue;
                mob.addTag(CREW_TAG);
                mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_AXE));
                crews.put(w.id, new Crew(mob.getUUID(), w.id, gt));
            }
        }
        for (Iterator<Map.Entry<Long, Crew>> it = crews.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Crew> e = it.next();
            Crew c = e.getValue();
            Object[] pw = f.worksite(e.getKey());
            Pack p = pw == null ? null : (Pack) pw[0];
            Worksite w = pw == null ? null : (Worksite) pw[1];
            ServerLevel level = p == null ? null : live.level(p.dimension);
            Mob mob = level != null && level.getEntity(c.mob) instanceof Mob m && m.isAlive() ? m : null;
            if (mob == null) {
                if (p == null || gt - c.lastSeen > 200) {
                    live.forgetGrunt(c.mob);
                    it.remove();
                }
                continue;
            }
            c.lastSeen = gt;
            boolean seen = seen(server, level, w, gt);
            if (!due(level, p, w) || (!seen && gt - seenAt.getOrDefault(w.id, gt) > UNSEEN_LEAVE)) {
                leave(level, mob);
                it.remove();
            }
        }
    }

    /** Every few ticks: each crew puts its next block down, from where it stands or after walking closer. */
    void crewTick(MinecraftServer server, long gt) {
        Feud f = live.feud();
        for (Crew c : crews.values()) {
            if (gt < c.nextStep) continue;
            Object[] pw = f.worksite(c.site);
            if (pw == null) continue;
            Pack p = (Pack) pw[0];
            Worksite w = (Worksite) pw[1];
            ServerLevel level = live.level(p.dimension);
            if (level == null || !(level.getEntity(c.mob) instanceof Mob mob) || !mob.isAlive()) continue;
            List<WorkBlueprint.Step> s = steps(level, p, w);
            if (s == null) continue;
            Placed placed = placed(p, w);
            WorkBlueprint.Step next = null;
            if (placed.done < s.size()) {
                // skip what needs nothing (air already clear, a block already right)
                while (placed.done < s.size()) {
                    WorkBlueprint.Step st = s.get(placed.done);
                    if (!loaded(level, st.pos())) break;
                    BlockState now = level.getBlockState(st.pos());
                    boolean nothing = st.role() == WorkBlueprint.Role.CLEAR ? now.isAir() || !Markers.natural(now)
                            : st.role() == WorkBlueprint.Role.FILL ? !(now.isAir() || now.canBeReplaced())
                            : st.matches(now) && !now.is(Blocks.DIRT);
                    if (!nothing) {
                        next = st;
                        break;
                    }
                    placed.done++;
                }
            } else {
                next = missing(level, w, s);
            }
            if (next == null) {
                if (placed.done >= s.size()) f.building(w, 1);
                continue;
            }
            double d = mob.distanceToSqr(next.pos().getX() + 0.5, next.pos().getY() + 0.5, next.pos().getZ() + 0.5);
            if (d > CREW_REACH * CREW_REACH) {
                if (mob.getNavigation().isDone()) mob.getNavigation().moveTo(next.pos().getX() + 0.5, next.pos().getY() + 1, next.pos().getZ() + 0.5, 1.0);
                c.nextStep = gt + 20;
                continue;
            }
            mob.getLookControl().setLookAt(next.pos().getX() + 0.5, next.pos().getY() + 0.5, next.pos().getZ() + 0.5);
            mob.swing(InteractionHand.MAIN_HAND);
            if (place(level, next)) {
                BlockState put = level.getBlockState(next.pos());
                SoundType sound = (put.isAir() ? level.getBlockState(next.pos()) : put).getSoundType();
                level.playSound(null, next.pos(), sound.getPlaceSound(), SoundSource.BLOCKS, sound.getVolume() * 0.6f, sound.getPitch());
            }
            if (placed.done < s.size()) {
                placed.done++;
                f.building(w, placed.done / (double) s.size());
            } else if (next.role() != WorkBlueprint.Role.CROP) {
                f.mended(w, standing(level, s));
                missingSeen.merge(w.id, -1, (x, y) -> Math.max(0, x + y));
            }
            crewSteps++;
            live.changed();
            c.nextStep = gt + CREW_STEP;
        }
    }

    /** Whether a worksite has work for a crew: not all put down, or something missing the pack has mended. */
    private boolean due(ServerLevel level, Pack p, Worksite w) {
        List<WorkBlueprint.Step> s = steps(level, p, w);
        if (s == null) return false;
        if (placed(p, w).done < s.size()) return true;
        return missing(level, w, s) != null;
    }

    /** The first missing block the pack has mended (or a crop to replant), or null. */
    private static WorkBlueprint.Step missing(ServerLevel level, Worksite w, List<WorkBlueprint.Step> s) {
        int counted = WorkBlueprint.counted(s), missing = 0;
        WorkBlueprint.Step first = null, crop = null;
        for (WorkBlueprint.Step st : s) {
            if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL || !loaded(level, st.pos())) continue;
            if (st.matches(level.getBlockState(st.pos()))) continue;
            if (st.role() == WorkBlueprint.Role.CROP) {
                if (crop == null) crop = st;
                continue;
            }
            missing++;
            if (first == null) first = st;
        }
        int allowed = (int) Math.floor((1 - w.condition) * counted + 1e-9);
        if (first != null && missing > allowed) return first;
        return crop;
    }

    private static double standing(ServerLevel level, List<WorkBlueprint.Step> s) {
        int counted = 0, missing = 0;
        for (WorkBlueprint.Step st : s) {
            if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL || st.role() == WorkBlueprint.Role.CROP) continue;
            counted++;
            if (loaded(level, st.pos()) && !st.matches(level.getBlockState(st.pos()))) missing++;
        }
        return 1 - missing / (double) Math.max(1, counted);
    }

    private void leave(ServerLevel level, Mob mob) {
        live.forgetGrunt(mob.getUUID());
        if (level.getNearestPlayer(mob, 96) != null) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, mob.getX(), mob.getY() + 0.8, mob.getZ(), 8, 0.3, 0.6, 0.3, 0.02);
        }
        mob.discard();
    }

    /** At server stop (or the strategy off): every crew leaves. */
    void clearAll(MinecraftServer server) {
        Feud f = live.feud();
        for (Crew c : crews.values()) {
            Object[] pw = f.worksite(c.site);
            ServerLevel level = pw == null ? null : live.level(((Pack) pw[0]).dimension);
            if (level != null && level.getEntity(c.mob) instanceof Mob mob) mob.discard();
            live.forgetGrunt(c.mob);
        }
        crews.clear();
    }

    void died(Mob mob) {
        crews.values().removeIf(c -> c.mob.equals(mob.getUUID()));
    }

    // ---------------------------------------------------------------- players against worksites (W4)

    /**
     * A player broke a block. If it was a worksite's: a ripe crop is robbery (the crop's share of the stock), the
     * barrel is robbery of everything in it and a wreck, anything else a wreck; the pack knows who did it.
     */
    void playerBroke(ServerPlayer pl, ServerLevel level, BlockPos pos, BlockState was) {
        Feud f = live.feud();
        if (!f.working()) return;
        String dim = Live.dim(level);
        for (Pack p : f.packs.values()) {
            if (!p.dimension.equals(dim)) continue;
            for (Worksite w : p.worksites) {
                if (w.pos == Worksite.NOWHERE || BlockPos.of(w.pos).distSqr(pos) > 14 * 14) continue;
                List<WorkBlueprint.Step> s = steps(level, p, w);
                if (s == null) continue;
                WorkBlueprint.Step hit = null;
                for (WorkBlueprint.Step st : s) if (st.role() != WorkBlueprint.Role.CLEAR && st.role() != WorkBlueprint.Role.FILL && st.pos().equals(pos)) hit = st;
                if (hit == null) continue;
                String name = pl.getGameProfile().getName();
                Resource r = w.kind.gives;
                if (hit.role() == WorkBlueprint.Role.CROP) {
                    if (WorkBlueprint.ripe(was) && f.robbed(p, w, pl.getUUID(), name, r, Workers.HARVEST, live.now()) >= 0) robberies++;
                    live.changed();
                    return;
                }
                if (hit.role() == WorkBlueprint.Role.BARREL) {
                    f.robbed(p, w, pl.getUUID(), name, r, w.stock[r.ordinal()], live.now()); // its items fell out for them
                    barrelSeen.remove(w.id);
                    robberies++;
                }
                int missing = 0, counted = 0;
                for (WorkBlueprint.Step st : s) {
                    if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL || st.role() == WorkBlueprint.Role.CROP) continue;
                    counted++;
                    if (loaded(level, st.pos()) && !st.matches(level.getBlockState(st.pos()))) missing++;
                }
                f.wrecked(p, w, pl.getUUID(), name, Math.min(w.condition, 1 - missing / (double) Math.max(1, counted)), live.now());
                missingSeen.put(w.id, missing);
                wrecks++;
                live.changed();
                return;
            }
        }
    }

    // ---------------------------------------------------------------- barrels

    /** What a worksite keeps in its barrel for a unit of its stock. */
    static Item item(Worksite w) {
        return switch (w.kind) {
            case FARM -> switch (w.variant) {
                case "carrots" -> Items.CARROT;
                case "potatoes" -> Items.POTATO;
                case "beetroots" -> Items.BEETROOT;
                case "nether_wart" -> Items.NETHER_WART;
                default -> Items.WHEAT;
            };
            case PEN -> switch (w.variant) {
                case "cow" -> Items.BEEF;
                case "sheep" -> Items.MUTTON;
                case "pig" -> Items.PORKCHOP;
                default -> Items.CHICKEN;
            };
            case FISHERY -> w.variant.equals("salmon") ? Items.SALMON : Items.COD;
            case LUMBER -> WorkBlueprint.log(w.variant).asItem();
            case GRANARY -> Items.BREAD;
            case TANNERY -> Items.LEATHER;
            case FORGE -> Items.IRON_INGOT;
            case TOWER -> Items.ARROW;
        };
    }

    /**
     * Every two seconds: each loaded barrel shows its worksite's stock (only its own kind of item is ever added or
     * taken, never anything else a player put in). Items gone while a player stood by were taken by that player: the
     * pack was robbed (WORKSITES.md). Items a player put in are the pack's now.
     */
    private void barrels(Feud f) {
        for (Pack p : f.packs.values()) {
            ServerLevel level = live.level(p.dimension);
            if (level == null) continue;
            for (Worksite w : p.worksites) {
                if (w.pos == Worksite.NOWHERE || !w.whole()) continue;
                List<WorkBlueprint.Step> s = steps(level, p, w);
                WorkBlueprint.Step barrel = null;
                for (WorkBlueprint.Step st : s) if (st.role() == WorkBlueprint.Role.BARREL) barrel = st;
                if (barrel == null || !loaded(level, barrel.pos())) continue;
                if (!(level.getBlockEntity(barrel.pos()) instanceof BarrelBlockEntity be)) continue;
                Item item = item(w);
                Resource r = w.kind.gives;
                int have = count(be, item);
                Integer last = barrelSeen.get(w.id);
                ServerPlayer by = nearest(level, barrel.pos());
                if (last != null && have < last && by != null) {
                    double took = f.robbed(p, w, by.getUUID(), by.getGameProfile().getName(), r, (last - have) / (double) ITEMS_PER_UNIT, live.now());
                    if (took > 0) {
                        robberies++;
                        live.changed();
                    }
                } else if (last != null && have > last) {
                    if (w.kind.hall()) p.stores[r.ordinal()] += (have - last) / (double) ITEMS_PER_UNIT;
                    else w.stock[r.ordinal()] += (have - last) / (double) ITEMS_PER_UNIT;
                }
                // a hall's barrel shows (some of) what the pack keeps for its craft; a worksite's, its own stock
                double held = w.kind.hall() ? Math.min(p.stores[r.ordinal()], HALL_SHOWN) : w.stock[r.ordinal()];
                int want = (int) Math.round(held * ITEMS_PER_UNIT);
                boolean open = false;
                for (ServerPlayer pl : level.players()) {
                    if (pl.containerMenu instanceof net.minecraft.world.inventory.ChestMenu m && m.getContainer() == be) open = true;
                }
                if (!open && want != have) {
                    set(be, item, want);
                    have = count(be, item);
                }
                barrelSeen.put(w.id, have);
            }
        }
    }

    private static ServerPlayer nearest(ServerLevel level, BlockPos at) {
        ServerPlayer best = null;
        double bestD = BARREL_RANGE * BARREL_RANGE;
        for (ServerPlayer pl : level.players()) {
            if (pl.isSpectator()) continue;
            double d = pl.distanceToSqr(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
            if (d <= bestD) {
                bestD = d;
                best = pl;
            }
        }
        return best;
    }

    static int count(BarrelBlockEntity be, Item item) {
        int n = 0;
        for (int i = 0; i < be.getContainerSize(); i++) if (be.getItem(i).is(item)) n += be.getItem(i).getCount();
        return n;
    }

    /** Sets how many of {@code item} the barrel holds, touching nothing else. */
    static void set(BarrelBlockEntity be, Item item, int want) {
        int have = count(be, item);
        for (int i = be.getContainerSize() - 1; i >= 0 && have > want; i--) {
            ItemStack st = be.getItem(i);
            if (!st.is(item)) continue;
            int take = Math.min(st.getCount(), have - want);
            st.shrink(take);
            if (st.isEmpty()) be.setItem(i, ItemStack.EMPTY);
            have -= take;
        }
        for (int i = 0; i < be.getContainerSize() && have < want; i++) {
            ItemStack st = be.getItem(i);
            if (st.isEmpty()) {
                int put = Math.min(item.getDefaultMaxStackSize(), want - have);
                be.setItem(i, new ItemStack(item, put));
                have += put;
            } else if (st.is(item) && st.getCount() < st.getMaxStackSize()) {
                int put = Math.min(st.getMaxStackSize() - st.getCount(), want - have);
                st.grow(put);
                have += put;
            }
        }
        be.setChanged();
    }

    // ---------------------------------------------------------------- taking down (the bridge only), saving, report

    /** Takes a worksite's blocks away, those still as it put them. Ground it laid stays (as earth). */
    void takeDown(ServerLevel level, Pack p, Worksite w) {
        List<WorkBlueprint.Step> s = steps(level, p, w);
        if (s == null) return;
        for (int i = s.size() - 1; i >= 0; i--) {
            WorkBlueprint.Step st = s.get(i);
            if (st.role() == WorkBlueprint.Role.CLEAR || st.role() == WorkBlueprint.Role.FILL || st.role() == WorkBlueprint.Role.GROUND || !loaded(level, st.pos())) continue;
            BlockState now = level.getBlockState(st.pos());
            if (st.matches(now)) level.setBlock(st.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        live.data().worksBuilt.remove(w.id);
        steps.remove(w.id);
    }

    static ListTag save(Map<Long, Placed> placed) {
        ListTag out = new ListTag();
        for (Map.Entry<Long, Placed> e : placed.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("id", e.getKey());
            t.putString("dim", e.getValue().dimension);
            t.putString("family", e.getValue().family.key());
            t.putInt("color", e.getValue().color);
            t.putInt("done", e.getValue().done);
            out.add(t);
        }
        return out;
    }

    static void load(ListTag list, Map<Long, Placed> into) {
        into.clear();
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            Family family = Family.byKey(t.getString("family"));
            if (family == null) continue;
            into.put(t.getLong("id"), new Placed(t.getString("dim"), family, t.getInt("color"), Math.max(0, t.getInt("done"))));
        }
    }

    List<String> report() {
        Feud f = live.feud();
        List<String> out = new ArrayList<>();
        double n = Math.max(1, ticks);
        out.add(String.format(java.util.Locale.ROOT,
                "works fastSteps=%d crewSteps=%d sited=%d noRoom=%d robberies=%d wrecks=%d crews=%d meanMs=%.4f maxMs=%.3f refused=%s",
                fastSteps, crewSteps, sited, noRoom, robberies, wrecks, crews.size(), nanos / n / 1e6, maxNanos / 1e6, refusedWhy.replace(' ', '_'))
                + " refusals=" + refusals.toString().replace(" ", "") + " siteCalls=" + siteCalls + " unloadedSkips=" + unloadedSkips);
        for (Pack p : f.packs.values()) {
            for (Worksite w : p.worksites) {
                Placed pl = live.data().worksBuilt.get(w.id);
                List<WorkBlueprint.Step> s = steps.get(w.id);
                out.add(String.format(java.util.Locale.ROOT,
                        "site %d pack=%s kind=%s cell=%d,%d pos=%s facing=%d variant=%s built=%.2f condition=%.2f herd=%d done=%d/%d stock=%.2f crew=%s searched=%d unknown=%s loaded=%s",
                        w.id, p.id, w.kind.key(), Territory.cx(w.cell), Territory.cz(w.cell),
                        w.pos == Worksite.NOWHERE ? "-" : BlockPos.of(w.pos).toShortString().replace(" ", ""), w.facing, w.variant.isEmpty() ? "-" : w.variant,
                        w.built, w.condition, w.herd, pl == null ? 0 : pl.done, s == null ? 0 : s.size(), w.stocked(), crews.containsKey(w.id),
                        searched.getOrDefault(w.id, 0), unknown.contains(w.id),
                        live.level(p.dimension) != null && live.level(p.dimension).getChunkSource().getChunkNow(Territory.cx(w.cell), Territory.cz(w.cell)) != null));
            }
        }
        return out;
    }
}
