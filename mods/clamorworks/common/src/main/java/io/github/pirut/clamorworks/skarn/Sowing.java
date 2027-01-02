package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.ChunkMarks;
import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Ore, oil and nests for land that is made without asking mods: that of Earth Platform, and of Chunks3's own Cubic worlds. What world generation does
 * in ordinary worlds is done here the first time a piece of land is loaded, once for every chunk: the same features, as often, worked out from
 * the seed alone, so it makes no difference who comes from where. Land that was there before the mod gets its share in the same way.
 *
 * <p>Nothing is put into water, onto cliffs, on or near buildings (a village, a real city, somebody's home), and only the ore near the start of the
 * world comes however the land is. Where people begin far away from each other, as they can on the Earth, each of these places has such ore, and
 * is as calm.
 */
final class Sowing extends SavedData {
    private static final String NAME = "clamorworks_sown";
    /** Chunks round a player that are looked after, how many are looked at in a tick, and how many that have something to come are worked on. */
    private static final int REACH = 10, LOOKS = 24, WORKS = 2;
    /** Somebody who begins farther than this from every other start has one of their own. */
    private static final int APART = 1500;
    /** Of 144 places looked at in nine chunks: so many on something built, and it counts as settled. */
    private static final int SETTLED = 10;
    /** Of 17 places in and round a patch of ore: how many may be wet, built on or too steep. */
    private static final int ROUGH = 5;

    private static final int[][] NEAR = near();

    private static int[][] near() {
        List<int[]> all = new ArrayList<>();
        for (int x = -REACH; x <= REACH; x++) for (int z = -REACH; z <= REACH; z++) if (x * x + z * z <= REACH * REACH + 1) all.add(new int[] {x, z});
        all.sort(Comparator.comparingInt(d -> d[0] * d[0] + d[1] * d[1]));
        return all.toArray(int[][]::new);
    }

    /** The chunks that have had their share. */
    private final ChunkMarks done = new ChunkMarks();
    private final List<Home> homes = new ArrayList<>();
    /** Who has begun already. */
    private final Set<UUID> met = new HashSet<>();
    /** From the saved file, which knows nothing of levels: x, z, and the lodes there if they were planned. */
    private final List<CompoundTag> saved = new ArrayList<>();
    private int cursor;
    private boolean overworld;

    static Sowing of(ServerLevel level) {
        Sowing s = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Sowing::new, Sowing::load, DataFixTypes.LEVEL), NAME);
        for (CompoundTag t : s.saved) s.homes.add(new Home(level, new BlockPos(t.getInt("x"), 64, t.getInt("z")), t.contains("lodes") ? spots(t.getIntArray("lodes")) : null));
        s.saved.clear();
        s.tell(level);
        return s;
    }

    /** Whether a level's land has to be sown: it is kept in cubes, and isn't put together from land of the game's own. */
    private static boolean here(ServerLevel level) {
        return Home.sown(level);
    }

    static void tickAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) if (here(level)) of(level).tick(level);
    }

    // ------------------------------------------------------------------ where people began

    /** The first start of each level, for other threads than the server's own, which alone may touch saved data. */
    private static final Map<ServerLevel, BlockPos> FIRST = Collections.synchronizedMap(new WeakHashMap<>());

    private void tell(ServerLevel level) {
        if (!homes.isEmpty() && !FIRST.containsKey(level)) FIRST.put(level, homes.get(0).start);
    }

    /** Where {@link #first} is. Any thread. */
    static BlockPos start(ServerLevel level) {
        if (level.getServer().isSameThread()) return of(level).first(level).start;
        BlockPos known = FIRST.get(level);
        return known != null ? known : middle(level.getSharedSpawnPos());
    }

    private static BlockPos middle(BlockPos at) {
        return new BlockPos((at.getX() >> 4 << 4) + 8, 64, (at.getZ() >> 4 << 4) + 8);
    }

    /** The first place where anybody began; the spawn point if nobody has yet. */
    Home first(ServerLevel level) {
        if (homes.isEmpty()) begin(level, level.getSharedSpawnPos());
        return homes.get(0);
    }

    Home nearest(ServerLevel level, int x, int z) {
        Home best = first(level);
        for (Home h : homes) if (away(h, x, z) < away(best, x, z)) best = h;
        return best;
    }

    private static double away(Home h, int x, int z) {
        return Math.hypot(h.start.getX() - x, h.start.getZ() - z);
    }

    private void begin(ServerLevel level, BlockPos at) {
        homes.add(new Home(level, middle(at), null));
        tell(level);
        setDirty();
    }

    /** Whether nests are planned here: where the land is like the Overworld's. Somebody's dimension in the sky has none. */
    boolean sows(ServerLevel level) {
        for (Home h : homes) look(level, h.start);
        return overworld;
    }

    private void look(ServerLevel level, BlockPos at) {
        if (overworld) return;
        BlockPos ground = at.atY(surface(level, at.getX(), at.getZ()) - 1);
        if (!level.isLoaded(ground) || !level.getBiome(ground).is(BiomeTags.IS_OVERWORLD)) return;
        overworld = true;
        setDirty();
    }

    /** The spawn point of an Overworld is where people begin. In other levels that is known when somebody stands there. */
    private void spawn(ServerLevel level) {
        if (homes.isEmpty() && level.dimension() == Level.OVERWORLD) begin(level, level.getSharedSpawnPos());
    }

    private void meet(ServerLevel level) {
        spawn(level);
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || met.contains(p.getUUID())) continue;
            BlockPos at = p.blockPosition();
            int y = Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ(), at.getY());
            // Not in the middle of a flight, or while the land is still on its way
            if (!level.isLoaded(at.atY(y - 1)) || Math.abs(at.getY() - y) > 24) continue;
            met.add(p.getUUID());
            look(level, at);
            setDirty();
            if (homes.isEmpty() || away(nearest(level, at.getX(), at.getZ()), at.getX(), at.getZ()) > APART) begin(level, at);
        }
    }

    // ------------------------------------------------------------------ every tick

    private void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 20 == 0) meet(level);
        if (homes.isEmpty()) return;
        int works = WORKS;
        if (!level.players().isEmpty()) {
            cursor = (cursor + LOOKS) % NEAR.length;
            for (ServerPlayer p : level.players()) {
                int cx = p.chunkPosition().x, cz = p.chunkPosition().z;
                for (int i = 0; i < LOOKS && works > 0; i++) {
                    int[] d = NEAR[(cursor + i) % NEAR.length];
                    if (!done.has(cx + d[0], cz + d[1]) && visit(level, cx + d[0], cz + d[1])) works--;
                }
            }
        }
        // And land that is kept loaded with nobody there
        if (now % 10 == 5 && !level.getForcedChunks().isEmpty()) {
            works = WORKS * 4;
            for (LongIterator i = level.getForcedChunks().iterator(); i.hasNext() && works > 0; ) {
                long c = i.nextLong();
                if (!done.has(ChunkPos.getX(c), ChunkPos.getZ(c)) && visit(level, ChunkPos.getX(c), ChunkPos.getZ(c))) works--;
            }
        }
    }

    /** What is to come somewhere. {@code seed}: for its own dice. */
    private record Seed(Holder<PlacedFeature> what, BlockPos at, long seed, boolean home) {}

    /** Gives a chunk its share if all the land it needs is there. Returns whether anything was to be put there. */
    private boolean visit(ServerLevel level, int cx, int cz) {
        int x = (cx << 4) + 8, z = (cz << 4) + 8;
        if (!there(level, x, z)) return false;
        look(level, new BlockPos(x, 0, z));
        Home home = nearest(level, x, z);
        // The ore near the start goes first, and nothing else may lie in its way
        if (away(home, x, z) < HomeLodes.FAR + HomeLodes.WIDE + 32 && !home.ready()) return false;
        List<Seed> seeds = seeds(level, home, cx, cz);
        if (!seeds.isEmpty()) {
            for (int i = 0; i < 9; i++) {
                int nx = (cx - 1 + i % 3) * 16, nz = (cz - 1 + i / 3) * 16;
                if (!there(level, nx + 2, nz + 2) || !there(level, nx + 13, nz + 2) || !there(level, nx + 2, nz + 13) || !there(level, nx + 13, nz + 13)) return false;
            }
            boolean settled = settled(level, cx, cz);
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            for (Seed s : seeds) {
                if (!s.home && settled || !grows(level, s.what, s.at)) continue;
                if (!s.home && !(s.what.value().feature().value().feature() instanceof GeodeFeature) && rough(level, s.at)) continue;
                boolean put = s.what.value().feature().value().place(level, generator, RandomSource.create(s.seed), s.at.atY(surface(level, s.at.getX(), s.at.getZ())));
                if (put) counts.merge(s.what.unwrapKey().map(k -> k.location().getPath()).orElse("?"), 1, Integer::sum);
            }
        }
        done.put(cx, cz);
        setDirty();
        return !seeds.isEmpty();
    }

    /** What world generation would have put into a chunk, and where: its placement rules, without those that need a generator that knows them. */
    private static List<Seed> seeds(ServerLevel level, Home home, int cx, int cz) {
        List<Seed> out = new ArrayList<>();
        BlockPos corner = new BlockPos(cx << 4, 0, cz << 4);
        Registry<PlacedFeature> all = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0));
        long decoration = random.setDecorationSeed(level.getSeed(), corner.getX(), corner.getZ());
        PlacementContext context = new PlacementContext(level, level.getChunkSource().getGenerator(), java.util.Optional.empty());
        int n = 0;
        for (SkarnContent.Placed p : SkarnContent.placedFeatures()) {
            random.setFeatureSeed(decoration, n++, p.step().ordinal());
            Holder<PlacedFeature> what = all.getHolder(p.key()).orElse(null);
            if (what == null) continue;
            var feature = what.value().feature().value().feature();
            if (feature instanceof HomeLodeFeature) {
                if (home.near(cx * 16 + 8, cz * 16 + 8, 12)) out.add(new Seed(what, corner, random.nextLong(), true));
                continue;
            }
            if (feature instanceof GeodeFeature) {
                if (nest(level, home, cx, cz)) out.add(new Seed(what, corner, random.nextLong(), false));
                continue;
            }
            List<BlockPos> at = List.of(corner);
            for (PlacementModifier m : what.value().placement()) {
                // The ground is found below, and whether the biome has any, without the level's own generator, which knows neither
                if (m.type() == PlacementModifierType.HEIGHTMAP || m.type() == PlacementModifierType.BIOME_FILTER) continue;
                List<BlockPos> next = new ArrayList<>();
                for (BlockPos b : at) m.getPositions(context, random, b).forEach(next::add);
                at = next;
            }
            for (BlockPos b : at) out.add(new Seed(what, b, random.nextLong(), false));
        }
        return out;
    }

    private static boolean nest(ServerLevel level, Home home, int cx, int cz) {
        NestFields.Plan plan = SkarnConfig.skarn() ? NestFields.round(level.getSeed(), cx * 16 + 8, cz * 16 + 8, home.start) : null;
        if (plan != null) for (int i = 0; i < plan.size(); i++) if (plan.geodes()[i * 2] >> 4 == cx && plan.geodes()[i * 2 + 1] >> 4 == cz) return true;
        return false;
    }

    /** Whether the biome there has it: the loaders add our features to biomes here as anywhere, only nobody asks for them. */
    private static boolean grows(ServerLevel level, Holder<PlacedFeature> what, BlockPos at) {
        return level.getBiome(at.atY(surface(level, at.getX(), at.getZ()))).value().getGenerationSettings().hasFeature(what.value());
    }

    private static int surface(ServerLevel level, int x, int z) {
        return Lands.surface(level, Heightmap.Types.WORLD_SURFACE, x, z, Lands.height(level, Lands.OPEN));
    }

    private static boolean there(ServerLevel level, int x, int z) {
        return level.isLoaded(new BlockPos(x, surface(level, x, z) - 1, z));
    }

    /** What has been put down since the server started, for tests: how many chunks, and of each kind how many. */
    private final Map<String, Integer> counts = new TreeMap<>();

    String describe(ServerLevel level) {
        spawn(level);
        return " starts=" + homes.size() + " chunks_sown=" + done.size() + " put=" + counts.toString().replace(" ", "");
    }

    // ------------------------------------------------------------------ what the land is like

    /** Whether people live in or next to a chunk: houses, streets, fields, or anything like a chest. */
    private static boolean settled(ServerLevel level, int cx, int cz) {
        int built = 0;
        for (int i = 0; i < 9; i++) {
            int nx = cx - 1 + i % 3, nz = cz - 1 + i / 3;
            for (int k = 0; k < 16; k++) if (built(level, nx * 16 + 2 + (k & 3) * 4, nz * 16 + 2 + (k >> 2) * 4)) built++;
        }
        if (built >= SETTLED) return true;
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                int mx = (cx + x) * 16 + 8, mz = (cz + z) * 16 + 8, ground = Lands.ground(level, mx, mz, false), y = ground == Lands.NONE ? surface(level, mx, mz) - 1 : ground;
                for (BlockEntity be : Chunks.things(level, cx + x, cz + z, y, 24)) {
                    // Not bees, nor what has been sown next door, nor the chest of a dungeon under it all
                    if (!(be instanceof BeehiveBlockEntity) && !(be instanceof GeodeBlockEntity) && be.getBlockPos().getY() > y - 8) return true;
                }
            }
        }
        return false;
    }

    private static boolean built(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, surface(level, x, z) - 1, z);
        BlockState s = level.getBlockState(p);
        for (int i = 0; i < 40 && Ground.isOpen(s) && s.getFluidState().isEmpty(); i++) s = level.getBlockState(p.move(0, -1, 0));
        if (!s.getFluidState().isEmpty()) return false;
        int ground = Lands.ground(level, x, z, false);
        // Bricks of natural stone are what people build with; and what looks like ground well above it is a roof
        return !natural(s) || ground != Lands.NONE && p.getY() > ground + 3;
    }

    private static boolean natural(BlockState s) {
        return Ground.isLand(s) && !s.is(Blocks.COBBLESTONE) || s.getBlock() instanceof LodeBlock || s.getBlock() instanceof SeepBlock || s.is(Blocks.PACKED_MUD)
                || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.DRIPSTONE_BLOCK);
    }

    /** Whether too much of the land where a patch would lie is wet, or too steep: a slope or a cliff. */
    private static boolean rough(ServerLevel level, BlockPos at) {
        int middle = Ground.find(level, at.getX(), at.getZ()), bad = 0;
        if (middle == Ground.NONE) return true;
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 4, r = i < 8 ? 4 : 8;
            int y = Ground.find(level, at.getX() + (int) Math.round(Math.cos(a) * r), at.getZ() + (int) Math.round(Math.sin(a) * r));
            if (y == Ground.NONE || Math.abs(y - middle) > (i < 8 ? 3 : 5)) bad++;
        }
        return bad > ROUGH;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("done", done.save());
        ListTag starts = new ListTag();
        starts.addAll(saved);
        for (Home h : homes) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", h.start.getX());
            t.putInt("z", h.start.getZ());
            if (h.known() != null) t.putIntArray("lodes", h.known().stream().flatMapToInt(s -> java.util.stream.IntStream.of(s.kind(), s.x(), s.z(), s.radius(), s.dry() ? 1 : 0)).toArray());
            starts.add(t);
        }
        tag.put("starts", starts);
        ListTag who = new ListTag();
        for (UUID id : met) {
            CompoundTag t = new CompoundTag();
            t.putUUID("id", id);
            who.add(t);
        }
        tag.put("met", who);
        tag.putBoolean("overworld", overworld);
        return tag;
    }

    private static List<HomeLodes.Spot> spots(int[] n) {
        List<HomeLodes.Spot> out = new ArrayList<>();
        for (int i = 0; i + 4 < n.length; i += 5) out.add(new HomeLodes.Spot(n[i], n[i + 1], n[i + 2], n[i + 3], n[i + 4] != 0));
        return List.copyOf(out);
    }

    private static Sowing load(CompoundTag tag, HolderLookup.Provider registries) {
        Sowing s = new Sowing();
        s.done.load(tag.getLongArray("done"));
        ListTag starts = tag.getList("starts", Tag.TAG_COMPOUND);
        for (int i = 0; i < starts.size(); i++) s.saved.add(starts.getCompound(i));
        ListTag who = tag.getList("met", Tag.TAG_COMPOUND);
        for (int i = 0; i < who.size(); i++) if (who.getCompound(i).hasUUID("id")) s.met.add(who.getCompound(i).getUUID("id"));
        s.overworld = tag.getBoolean("overworld");
        return s;
    }
}
