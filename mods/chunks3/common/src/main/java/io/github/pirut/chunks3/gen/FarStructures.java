package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarOverlay;
import io.github.pirut.chunks3.mixin.ServerStorageAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * Buildings for far terrain worked out from the seed, without generating chunks, for a generator backed by a vanilla
 * {@link ChunkGenerator} (a hidden source level, as Axis Mundi runs). Vanilla's own structure placement says where each
 * structure set starts, vanilla's own {@link Structure#generate} picks the structure and lays out its pieces (a
 * village's jigsaw), and the pieces are placed into a detached {@link StructureLevel} standing on the far ground. Each
 * block column's top is kept, and a far column lays those tops over its ground through a {@link FarOverlay}, so a
 * village shows as houses with their own roofs.
 *
 * <p>Only {@link #ALLOWED} structures are laid out: villages and pillager outposts, whose pieces are jigsaw pieces
 * placing templates, audited to keep no static or shared mutable state. Every other structure is left out: temples
 * ({@code JungleTemplePiece} keeps a static block selector), monuments, ocean ruins, mansions, shipwrecks and the rest.
 * Templates come from a template manager of the far terrain's own, made again on {@code /reload}, so its caches are
 * never shared with world generation. Any failure while placing discards the whole start.
 *
 * <p>Layouts are made on one low-priority daemon per world through {@link FarLayouts}, on demand only: see there for
 * the queue's bounds, cancellation and invalidation.
 */
public final class FarStructures implements AutoCloseable {
    /** The levels buildings show at: up to 16-block voxels; wider ones would only show a village as a smudge. */
    public static final int MOST_LEVEL = 4;
    /** How far a structure's blocks reach from its start chunk's corner, in blocks: a village's spread. */
    private static final int REACH = 128;
    /** A waiting layout no far column has asked for in this long is dropped. */
    static final long STALE_NANOS = 20_000_000_000L;

    /**
     * The structures laid out for far terrain: the five villages and the pillager outpost. To add one, audit every
     * piece class it places for static or shared mutable state first.
     */
    static final Set<ResourceLocation> ALLOWED = Set.of(
            ResourceLocation.withDefaultNamespace("village_plains"), ResourceLocation.withDefaultNamespace("village_desert"),
            ResourceLocation.withDefaultNamespace("village_savanna"), ResourceLocation.withDefaultNamespace("village_snowy"),
            ResourceLocation.withDefaultNamespace("village_taiga"), ResourceLocation.withDefaultNamespace("pillager_outpost"));

    /** Whether a structure, by its registry name, is laid out for far terrain. */
    static boolean allowed(@Nullable ResourceLocation id) { return id != null && ALLOWED.contains(id); }

    /** Whether a set's entry is an allowed structure, by its holder's registry name. */
    static boolean allowed(StructureSet.StructureSelectionEntry entry) {
        return allowed(entry.structure().unwrapKey().map(net.minecraft.resources.ResourceKey::location).orElse(null));
    }

    /** Whether a structure set is laid out at all: a random-spread set with an allowed structure among its entries. */
    static boolean laidOut(StructureSet set) {
        if (!(set.placement() instanceof RandomSpreadStructurePlacement)) return false;
        for (StructureSet.StructureSelectionEntry entry : set.structures()) if (allowed(entry)) return true;
        return false;
    }

    /** A layout key: the set's index and the candidate chunk, exactly (chunks within 2^28 of the origin). */
    static long key(int index, int chunkX, int chunkZ) {
        return (long) index << 58 | (chunkX & 0x1FFFFFFFL) << 29 | (chunkZ & 0x1FFFFFFFL);
    }
    static int index(long key) { return (int) (key >>> 58); }
    static int chunkX(long key) { return (int) (key << 6 >> 35); }
    static int chunkZ(long key) { return (int) (key << 35 >> 35); }

    private final MinecraftServer server;
    private final ChunkGenerator generator;
    private final RandomState randomState;
    private final ChunkGeneratorStructureState state;
    private final long seed;
    private final FarFeatures.Ground ground;
    private final int seaLevel, minY, height;
    private final RegistryAccess registries;
    private final Registry<Structure> structureRegistry;
    private final FeatureFlagSet flags;
    private final Registry<Biome> biomeRegistry;
    @Nullable private final WorldOptions worldOptions;
    /** Each surface structure's index among the surface structures, as vanilla seeds its decoration with it. */
    private final Map<Structure, Integer> decorationIndex = new IdentityHashMap<>();
    private final List<StructureSet> sets = new ArrayList<>();
    private final FarLayouts<Tops> layouts;
    /** The resources the template manager was made from, and it: both replaced on {@code /reload}. Guarded by this. */
    private ResourceManager resources;
    private StructureTemplateManager templates;

    /** A start's blocks as block columns: x, z, lowest and highest block of each, and the top's block and the column's. */
    record Tops(int[] x, int[] z, int[] bottom, int[] top, BlockState[] topState, BlockState[] body, BoundingBox box) {}

    /**
     * Structures of {@code level}'s generator, standing on {@code ground}: the far ground's top at a block column.
     * Only values are taken from the level; nothing laid out reads or writes it. {@code changed} hears where each
     * structure laid out stands, so far columns there can be made again with it.
     */
    public FarStructures(ServerLevel level, FarFeatures.Ground ground, Consumer<BoundingBox> changed) {
        this.server = level.getServer();
        this.generator = level.getChunkSource().getGenerator();
        this.randomState = level.getChunkSource().randomState();
        this.state = level.getChunkSource().getGeneratorState();
        this.seed = state.getLevelSeed();
        this.ground = ground;
        this.seaLevel = generator.getSeaLevel();
        this.minY = level.getMinBuildHeight();
        this.height = level.getHeight();
        this.registries = level.registryAccess();
        this.structureRegistry = registries.registryOrThrow(Registries.STRUCTURE);
        this.flags = level.enabledFeatures();
        this.biomeRegistry = registries.registryOrThrow(Registries.BIOME);
        this.worldOptions = server.getWorldData() == null ? null : server.getWorldData().worldGenOptions();
        this.resources = server.getResourceManager();
        this.templates = templates(resources);
        int surface = 0;
        for (Structure structure : structureRegistry) {
            if (structure.step() == GenerationStep.Decoration.SURFACE_STRUCTURES) decorationIndex.put(structure, surface++);
        }
        for (Holder<StructureSet> set : state.possibleStructureSets()) if (laidOut(set.value())) sets.add(set.value());
        Cubic.LOGGER.info("Far terrain: {} structure sets laid out from the seed (villages and pillager outposts)", sets.size());
        layouts = new FarLayouts<>("Far structures", this::layOut, tops -> changed.accept(tops.box), STALE_NANOS);
    }

    private StructureTemplateManager templates(ResourceManager resources) {
        return new StructureTemplateManager(resources, ((ServerStorageAccess) (Object) server).chunks3$storageSource(),
                server.getFixerUpper(), registries.lookupOrThrow(Registries.BLOCK));
    }

    /**
     * On {@code /reload} the server's resources are new: the far template manager is made again from them, and every
     * layout and failure kept is forgotten (a layout being made is thrown away).
     */
    private synchronized StructureTemplateManager currentTemplates() {
        ResourceManager now = server.getResourceManager();
        if (now != resources) {
            resources = now;
            templates = templates(now);
            layouts.invalidate();
        }
        return templates;
    }

    /**
     * Lays the allowed structures over and around a column into {@code overlay}, block column by block column, leaving
     * out block columns players have edited. Returns how many block columns it laid.
     */
    public int stamp(FarColumn column, FarOverlay overlay) {
        if (overlay.level() > MOST_LEVEL || layouts.closed()) return 0;
        currentTemplates();
        int width = Far.width(overlay.level()), laid = 0;
        int minX = overlay.baseX() - REACH, maxX = overlay.baseX() + width + REACH;
        int minZ = overlay.baseZ() - REACH, maxZ = overlay.baseZ() + width + REACH;
        for (int index = 0; index < sets.size(); index++) {
            RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) sets.get(index).placement();
            int spacing = placement.spacing();
            for (int rz = Math.floorDiv(minZ >> 4, spacing); rz <= Math.floorDiv(maxZ >> 4, spacing); rz++) {
                for (int rx = Math.floorDiv(minX >> 4, spacing); rx <= Math.floorDiv(maxX >> 4, spacing); rx++) {
                    // Vanilla takes any chunk of the region (it divides by the spacing itself): the region's first.
                    ChunkPos chunk = placement.getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
                    int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ();
                    if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                    Tops tops = layouts.get(key(index, chunk.x, chunk.z));
                    if (tops == null) continue;
                    BoundingBox box = tops.box;
                    if (box.maxX() < overlay.baseX() || box.minX() >= overlay.baseX() + width || box.maxZ() < overlay.baseZ() || box.minZ() >= overlay.baseZ() + width) continue;
                    for (int i = 0; i < tops.x.length; i++) {
                        if (column.editedAt(tops.x[i], tops.z[i])) continue;
                        overlay.column(tops.x[i], tops.z[i], tops.bottom[i], tops.top[i], tops.body[i], tops.topState[i]);
                        laid++;
                    }
                }
            }
        }
        return laid;
    }

    /** Stops laying structures out for this world, for good. */
    @Override public void close() { layouts.close(); }

    /** What far structures have done so far, for diagnostics and the play-test. */
    public String stats() {
        return sets.size() + " structure sets, " + layouts.made.get() + " laid out, " + layouts.dropped.get() + " dropped unasked, "
                + layouts.failed.get() + " failed and left out, " + layouts.discarded.get() + " cancelled or invalidated";
    }

    /** Lays out the start at a layout key; null where none starts, the one that starts is not allowed, or nothing shows. */
    @Nullable private Tops layOut(long key, BooleanSupplier cancelled) {
        StructureSet set = sets.get(index(key));
        ChunkPos chunk = new ChunkPos(chunkX(key), chunkZ(key));
        if (!set.placement().isStructureChunk(state, chunk.x, chunk.z)) return null;
        StructureStart start = start(set, chunk, currentTemplates());
        return start == null ? null : place(start, chunk, cancelled);
    }

    /**
     * The structure that starts in a chunk, picked as {@code ChunkGenerator.createStructures} picks it; null when it
     * is not one {@link #ALLOWED}.
     */
    @Nullable private StructureStart start(StructureSet set, ChunkPos chunk, StructureTemplateManager templates) {
        List<StructureSet.StructureSelectionEntry> entries = new ArrayList<>(set.structures());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(seed, chunk.x, chunk.z);
        int total = 0;
        for (StructureSet.StructureSelectionEntry entry : entries) total += entry.weight();
        while (!entries.isEmpty()) {
            int pick = entries.size() == 1 ? 0 : -1;
            if (pick < 0) {
                int roll = random.nextInt(total);
                pick = 0;
                for (StructureSet.StructureSelectionEntry entry : entries) { roll -= entry.weight(); if (roll < 0) break; pick++; }
            }
            StructureSet.StructureSelectionEntry entry = entries.get(pick);
            Structure structure = entry.structure().value();
            // Vanilla would try this one here: if it is not allowed, nothing is shown rather than another in its place.
            if (!allowed(entry)) return null;
            StructureStart start = structure.generate(registries, generator, generator.getBiomeSource(), randomState, templates, seed, chunk, 0,
                    LevelHeightAccessor.create(minY, height), structure.biomes()::contains);
            if (start.isValid()) return start;
            entries.remove(pick);
            total -= entry.weight();
        }
        return null;
    }

    /**
     * Places a start's pieces on the far ground, chunk by chunk as worldgen does (each chunk's decoration seed with the
     * structure's registered index), and keeps each block column's top. Any piece failing discards the whole start
     * (the exception goes up to {@link FarLayouts}); cancellation is checked between chunks.
     */
    @Nullable private Tops place(StructureStart start, ChunkPos chunk, BooleanSupplier cancelled) {
        BoundingBox box = start.getBoundingBox();
        List<StructurePiece> pieces = start.getPieces();
        if (pieces.isEmpty()) return null;
        StructureLevel world = StructureLevel.detached(registries, flags, biomeRegistry, new Flat(), minY, height, seaLevel,
                new BlockPos(chunk.getMinBlockX(), (box.minY() + box.maxY()) >> 1, chunk.getMinBlockZ()), minY, seed, RandomSource.create(seed ^ chunk.toLong()));
        StructureManager structures = worldOptions == null ? null : new StructureManager(world, worldOptions, null);
        BoundingBox first = pieces.get(0).getBoundingBox();
        BlockPos middle = first.getCenter(), pivot = new BlockPos(middle.getX(), first.minY(), middle.getZ());
        int index = decorationIndex.getOrDefault(start.getStructure(), 0);
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            long decoration = random.setDecorationSeed(seed, cx << 4, cz << 4);
            random.setFeatureSeed(decoration, index, GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal());
            BoundingBox chunkBox = new BoundingBox(cx << 4, minY, cz << 4, (cx << 4) + 15, minY + height - 1, (cz << 4) + 15);
            ChunkPos at = new ChunkPos(cx, cz);
            for (StructurePiece piece : pieces) {
                if (piece.getBoundingBox().intersects(chunkBox)) piece.postProcess(world, structures, generator, random, chunkBox, at, pivot);
            }
        }
        // Block columns: highest and lowest block above its ground, the top block, and what most of the column is.
        Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
        Map<Long, BlockState> topStates = new LinkedHashMap<>();
        Map<Long, Map<BlockState, Integer>> made = new LinkedHashMap<>();
        for (var entry : world.blocks.long2ObjectEntrySet()) {
            BlockState blockState = entry.getValue();
            if (!shows(blockState)) continue;
            BlockPos pos = world.at(entry.getLongKey());
            if (pos.getY() <= ground.top(pos.getX(), pos.getZ())) continue;
            long column = ChunkPos.asLong(pos.getX(), pos.getZ());
            int[] span = columns.get(column);
            if (span == null) columns.put(column, span = new int[]{pos.getY(), pos.getY()});
            if (pos.getY() >= span[1]) { span[1] = pos.getY(); topStates.put(column, blockState); }
            span[0] = Math.min(span[0], pos.getY());
            made.computeIfAbsent(column, c -> new IdentityHashMap<>()).merge(blockState, 1, Integer::sum);
        }
        if (columns.isEmpty()) return null;
        int n = columns.size(), i = 0;
        int[] xs = new int[n], zs = new int[n], bottoms = new int[n], tops = new int[n];
        BlockState[] topState = new BlockState[n], body = new BlockState[n];
        for (var entry : columns.long2ObjectEntrySet()) {
            long column = entry.getLongKey();
            xs[i] = ChunkPos.getX(column);
            zs[i] = ChunkPos.getZ(column);
            bottoms[i] = entry.getValue()[0];
            tops[i] = entry.getValue()[1];
            topState[i] = topStates.get(column);
            BlockState best = topState[i];
            int most = 0;
            for (var weight : made.get(column).entrySet()) if (weight.getValue() > most) { most = weight.getValue(); best = weight.getKey(); }
            body[i] = best;
            i++;
        }
        return new Tops(xs, zs, bottoms, tops, topState, body, box);
    }

    /** Whether a placed block shows from afar: anything solid or leafy, not air, liquids, plants or torches. */
    static boolean shows(BlockState state) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return false;
        return state.blocksMotion() || state.is(net.minecraft.tags.BlockTags.LEAVES);
    }

    /** The world a structure is placed on: the far ground, stone under it, the sea over it up to sea level. */
    private final class Flat implements StructureLevel.Terrain {
        @Override public BlockState block(int x, int y, int z) {
            int top = ground.top(x, z);
            int g = top == Integer.MIN_VALUE ? seaLevel - 8 : top;
            if (y <= g) return Blocks.STONE.defaultBlockState();
            return y < seaLevel ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        @Override public int ground(int x, int z) { int top = ground.top(x, z); return top == Integer.MIN_VALUE ? seaLevel - 8 : top; }
        @Override public int water(int x, int z) { return ground.top(x, z) == Integer.MIN_VALUE ? seaLevel - 1 : Integer.MIN_VALUE; }
        @Override public Holder<Biome> biome(int x, int y, int z) {
            return generator.getBiomeSource().getNoiseBiome(x >> 2, y >> 2, z >> 2, randomState.sampler());
        }
    }
}
