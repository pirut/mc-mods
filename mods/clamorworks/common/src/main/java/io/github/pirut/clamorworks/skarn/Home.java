package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.world.Lands;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

/**
 * Where a level begins, and the lodes that lie there. The start is the place vanilla picks from the climate before it looks for a spawn
 * point: it depends on the seed alone, is there before the first chunk, and stays what it is when somebody moves the spawn. The real spawn
 * point is at most a few chunks from it. Safe on any thread: world generation asks from many.
 */
final class Home {
    private static final Map<ServerLevel, Home> ALL = Collections.synchronizedMap(new WeakHashMap<>());

    final BlockPos start;
    final long seed;
    private final HomeLodes.Land land;
    private List<HomeLodes.Spot> spots;
    /** The level, if its land is kept in cubes and made by something that doesn't know of our features: see {@link Sowing}. */
    @Nullable
    private final ServerLevel sown;

    /** That of a level; of one in which people began in several places, the first. */
    static Home of(ServerLevel level) {
        return sown(level) ? Sowing.of(level).first(level) : ALL.computeIfAbsent(source(level) == null ? level : source(level), Home::new);
    }

    /** The one nearest to a place. Most levels have only one. */
    static Home of(ServerLevel level, int x, int z) {
        return sown(level) ? Sowing.of(level).nearest(level, x, z) : of(level);
    }

    /** The first of them. Any thread. */
    static BlockPos start(ServerLevel level) {
        return sown(level) ? Sowing.start(level) : of(level).start;
    }

    static BlockPos start(ServerLevel level, BlockPos near) {
        return of(level, near.getX(), near.getZ()).start;
    }

    /**
     * Axis Mundi puts a world together out of the game's own three, which stay hidden. The open land in it is the Overworld's, block for block, with
     * all that our features have put there, and so are its start and its nests.
     */
    @Nullable
    private static ServerLevel source(ServerLevel level) {
        return level.dimension().location().equals(AXIS) && Lands.cubic(level) ? level.getServer().overworld() : null;
    }

    /** Whether a level's land is made without asking mods, and has to be {@linkplain Sowing sown}. */
    static boolean sown(ServerLevel level) {
        return Lands.cubic(level) && source(level) == null;
    }

    private static final ResourceLocation AXIS = ResourceLocation.fromNamespaceAndPath("axismundi", "world");

    /** The level whose generator made the nether land of this one, with all that our features have put there; null if it has none, or none of ours. */
    @Nullable
    static ServerLevel nether(ServerLevel level) {
        if (level.dimension() == Level.NETHER) return Lands.cubic(level) || level.getChunkSource().getGenerator() instanceof FlatLevelSource ? null : level;
        return Lands.stacked(level) && source(level) != null ? level.getServer().getLevel(Level.NETHER) : null;
    }

    /** How many blocks of the Overworld one in the Nether stands for: none but itself where the one lies right under the other. */
    static double scale(ServerLevel nether) {
        ServerLevel axis = nether.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, AXIS));
        return axis != null && Lands.cubic(axis) ? 1 : nether.dimensionType().coordinateScale();
    }

    /** Whether there are nests in the open land of a level: those {@link NestFields} plans. */
    static boolean nests(ServerLevel level) {
        if (Lands.cubic(level)) return source(level) != null || Sowing.of(level).sows(level);
        return level.dimension() == Level.OVERWORLD && !(level.getChunkSource().getGenerator() instanceof FlatLevelSource);
    }

    /** For land that is {@linkplain Sowing sown}. {@code known}: what was planned here before, or null. */
    Home(ServerLevel level, BlockPos start, @Nullable List<HomeLodes.Spot> known) {
        this.start = start.immutable();
        seed = level.getSeed();
        sown = level;
        spots = known;
        land = HomeLodes.tall((x, z) -> Lands.ground(level, x, z, true), (x, z) -> Lands.water(level, x, z));
    }

    private Home(ServerLevel level) {
        sown = null;
        RandomState random = level.getChunkSource().randomState();
        ChunkPos chunk = new ChunkPos(random.sampler().findSpawnPosition());
        start = new BlockPos(chunk.getMinBlockX() + 8, 64, chunk.getMinBlockZ() + 8);
        seed = level.getSeed();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        int bottom = level.getMinBuildHeight(), height = level.getHeight(), sea = generator.getSeaLevel();
        // Not the level itself: this is kept as long as the level is
        LevelHeightAccessor bounds = LevelHeightAccessor.create(bottom, height);
        ChunkGeneratorStructureState structures = level.getChunkSource().getGeneratorState();
        // A flat world has no lodes, and no others
        boolean here = level.dimension() == Level.OVERWORLD && !(generator instanceof FlatLevelSource);
        land = !here ? null : new HomeLodes.Land() {
            @Override
            public int height(int x, int z) {
                return generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, bounds, random);
            }

            @Override
            public int sea() {
                return sea;
            }

            @Override
            public boolean built(int x, int z) {
                return Home.built(structures, generator.getBiomeSource(), random, x, z);
            }
        };
    }

    /**
     * Whether a village, a temple or the like starts so near that it may reach a place. Every chunk in which the world may start one is known from
     * its seed; whether one does is up to the biome there.
     */
    private static boolean built(ChunkGeneratorStructureState state, BiomeSource biomes, RandomState random, int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            if (!(set.value().placement() instanceof RandomSpreadStructurePlacement spread)) continue;
            for (StructureSet.StructureSelectionEntry e : set.value().structures()) {
                Structure s = e.structure().value();
                if (s.step() != GenerationStep.Decoration.SURFACE_STRUCTURES) continue;
                int reach = s instanceof JigsawStructure ? VILLAGE : TEMPLE;
                for (int i = 0; i < 9; i++) {
                    ChunkPos at = spread.getPotentialStructureChunk(state.getLevelSeed(), cx + (i % 3 - 1) * reach, cz + (i / 3 - 1) * reach);
                    if (Math.abs(at.x - cx) > reach || Math.abs(at.z - cz) > reach || !spread.isStructureChunk(state, at.x, at.z)) continue;
                    if (s.biomes().contains(biomes.getNoiseBiome(QuartPos.fromBlock(at.getMiddleBlockX()), QuartPos.fromBlock(64), QuartPos.fromBlock(at.getMiddleBlockZ()), random.sampler()))) return true;
                }
            }
        }
        return false;
    }

    /** How far they reach from the chunk they start in, in chunks. */
    private static final int VILLAGE = 6, TEMPLE = 3;

    /** The height of a lode's block in one column, {@code found} being the topmost ground block there now or {@link HomeLodes#NONE}. */
    int lay(HomeLodes.Spot s, int x, int z, int found) {
        if (sown != null) {
            int planned = Lands.ground(sown, x, z, false);
            return HomeLodes.layTall(s, planned, planned == Lands.NONE ? HomeLodes.NONE : Lands.water(sown, x, z), found);
        }
        return HomeLodes.lay(s, land.height(x, z) - 1, found, land.sea());
    }

    /** Where the plan is worked out, if that may take long; and after a failure, from when on it is tried again. */
    @Nullable
    private CompletableFuture<List<HomeLodes.Spot>> planning;
    private long again = System.nanoTime();

    /** Whether {@link #spots} knows. Always, but where the land's heights have to be fetched first. */
    synchronized boolean ready() {
        if (sown == null || spots != null) return true;
        if (planning == null) {
            if (System.nanoTime() - again < 0) return false;
            planning = CompletableFuture.supplyAsync(() -> HomeLodes.plan(seed, start.getX(), start.getZ(), land), Util.ioPool());
        }
        if (!planning.isDone()) return false;
        try {
            spots = planning.join();
        } catch (CompletionException | CancellationException e) {
            // The map data isn't there yet, or can't be had at the moment
            Clamorworks.LOG.debug("The ore near {} can't be planned yet", start, e);
            again = System.nanoTime() + TRY_AGAIN;
        }
        planning = null;
        return spots != null;
    }

    /** The same if they have been worked out, without starting on that; else null. */
    @Nullable
    synchronized List<HomeLodes.Spot> known() {
        return spots;
    }

    private static final long TRY_AGAIN = 10_000_000_000L;

    /** The lodes near the start, by kind; none outside the Overworld. Worked out when the first chunk near the start is made; none until {@link #ready}. */
    synchronized List<HomeLodes.Spot> spots() {
        if (sown != null) return ready() ? spots : List.of();
        if (spots == null) spots = land == null ? List.of() : HomeLodes.plan(seed, start.getX(), start.getZ(), land);
        return spots;
    }

    /** Whether something this wide, laid at a place, would come near one of them. */
    boolean near(int x, int z, int radius) {
        if (Math.hypot(x - start.getX(), z - start.getZ()) > HomeLodes.FAR + HomeLodes.WIDE + radius + 4) return false;
        for (HomeLodes.Spot s : spots()) if (Math.hypot(x - s.x(), z - s.z()) < s.radius() + radius + 4) return true;
        return false;
    }

    static LodeBlock block(int kind) {
        return switch (kind) {
            case HomeLodes.IRON -> SkarnContent.LODE_IRON.get();
            case HomeLodes.COPPER -> SkarnContent.LODE_COPPER.get();
            case HomeLodes.COAL -> SkarnContent.LODE_COAL.get();
            default -> SkarnContent.LODE_STONE.get();
        };
    }
}
