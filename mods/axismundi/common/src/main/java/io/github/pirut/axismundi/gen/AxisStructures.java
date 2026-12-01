package io.github.pirut.axismundi.gen;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

/**
 * Structure queries, {@code /locate structure}, and {@code /locate biome} for Axis Mundi (S7, design §1.5).
 *
 * <ul>
 *   <li>{@link #structureStarts(int, int)} returns all valid, post-{@code FEATURES} placed
 *       {@link StructureStart}s whose bounding boxes reach chunk {@code (chunkX, chunkZ)} across
 *       Nether, Overworld, and End, deserialized from {@link SourceColumnSnapshot#structureStartTags()}
 *       (captured on each source level's {@code worldgenMailbox}) as detached, Y-shifted copies so
 *       placement-time piece Y moves (such as swamp huts snapping to terrain height) are preserved
 *       without ever promoting source chunks to {@code FULL} or sharing live mutable state.</li>
 *   <li>{@link #structureStart(Structure, int, int)} returns the placed, detached, Y-shifted start
 *       originating in {@code (chunkX, chunkZ)}.</li>
 *   <li>{@link #locate(Predicate, int, int, int)} delegates to the owning hidden source level(s) and shifts
 *       the returned Y by {@link AxisBands.Band#offsetY()}.</li>
 *   <li>{@link #findBiome(Predicate, BlockPos, int, int)} delegates to the backing source levels' noise
 *       biome samplers and shifts the returned Y by {@link AxisBands.Band#offsetY()}.</li>
 * </ul>
 */
public final class AxisStructures {
    private static final AxisBands.Band[] SOURCE_BANDS = {
            AxisBands.Band.OVERWORLD,
            AxisBands.Band.NETHER,
            AxisBands.Band.END
    };

    /** Vanilla structure reference reach radius in chunks (ChunkGenerator.createReferences uses 8). */
    private static final int REFERENCE_REACH = 8;
    private static final int MOVED_START_CACHE_CAPACITY = 4096;
    private static final int PREFILTER_CACHE_CAPACITY = 4096;
    private static final int COLUMN_CACHE_CAPACITY = 2048;

    private record OriginStructureKey(AxisBands.Band band, Structure structure, long originChunkLong) {}
    private record OriginSetKey(AxisBands.Band band, StructureSet set, long originChunkLong) {}
    private record PrefilterHit(Structure structure, BoundingBox xzBox) {}
    private record StructureOwner(AxisBands.Band band, Holder<StructureSet> setHolder) {}

    private final MinecraftServer server;
    private final SourceLayerExtractor extractor;

    /** Bounded LRU cache of post-placement, detached, Y-shifted StructureStarts by (band, structure, originChunk). */
    private final Map<OriginStructureKey, Optional<StructureStart>> originStartCache = Collections.synchronizedMap(
            new LinkedHashMap<>(MOVED_START_CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<OriginStructureKey, Optional<StructureStart>> eldest) {
                    return size() > MOVED_START_CACHE_CAPACITY;
                }
            });

    /** Bounded LRU cache of pure-math XZ reachability pre-filter results for uncached columns. */
    private final Map<OriginSetKey, Optional<PrefilterHit>> prefilterCache = Collections.synchronizedMap(
            new LinkedHashMap<>(PREFILTER_CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<OriginSetKey, Optional<PrefilterHit>> eldest) {
                    return size() > PREFILTER_CACHE_CAPACITY;
                }
            });

    /** Bounded LRU cache of all moved StructureStarts reaching a column (cx, cz). */
    private final Map<Long, List<StructureStart>> columnStartsCache = Collections.synchronizedMap(
            new LinkedHashMap<>(COLUMN_CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, List<StructureStart>> eldest) {
                    return size() > COLUMN_CACHE_CAPACITY;
                }
            });

    /** Lazily indexed map from Structure -> source bands whose possibleStructureSets include it. */
    @Nullable private volatile Map<Structure, List<AxisBands.Band>> bandsByStructure;
    /** Lazily indexed map from Structure -> owning (band, StructureSet) pairs. */
    @Nullable private volatile Map<Structure, List<StructureOwner>> ownersByStructure;

    public AxisStructures(MinecraftServer server, SourceLayerExtractor extractor) {
        this.server = server;
        this.extractor = extractor;
    }

    public void clearCache() {
        originStartCache.clear();
        prefilterCache.clear();
        columnStartsCache.clear();
    }

    private Map<Structure, List<AxisBands.Band>> structureBandIndex() {
        Map<Structure, List<AxisBands.Band>> existing = bandsByStructure;
        if (existing != null) return existing;
        buildStructureIndexes();
        return bandsByStructure != null ? bandsByStructure : Map.of();
    }

    private Map<Structure, List<StructureOwner>> structureOwnerIndex() {
        Map<Structure, List<StructureOwner>> existing = ownersByStructure;
        if (existing != null) return existing;
        buildStructureIndexes();
        return ownersByStructure != null ? ownersByStructure : Map.of();
    }

    private void buildStructureIndexes() {
        Map<Structure, List<AxisBands.Band>> bands = new IdentityHashMap<>();
        Map<Structure, List<StructureOwner>> owners = new IdentityHashMap<>();
        for (AxisBands.Band band : SOURCE_BANDS) {
            ServerLevel src = AxisWorlds.sourceLevel(server, band);
            if (src == null) continue;
            for (Holder<StructureSet> setHolder : src.getChunkSource().getGeneratorState().possibleStructureSets()) {
                for (StructureSet.StructureSelectionEntry entry : setHolder.value().structures()) {
                    Structure structure = entry.structure().value();
                    List<AxisBands.Band> bandList = bands.computeIfAbsent(structure, k -> new ArrayList<>(1));
                    if (!bandList.contains(band)) {
                        bandList.add(band);
                    }
                    List<StructureOwner> ownerList = owners.computeIfAbsent(structure, k -> new ArrayList<>(1));
                    StructureOwner owner = new StructureOwner(band, setHolder);
                    if (!ownerList.contains(owner)) {
                        ownerList.add(owner);
                    }
                }
            }
        }
        if (!bands.isEmpty()) {
            bandsByStructure = bands;
            ownersByStructure = owners;
        }
    }

    /**
     * Returns all valid, post-placement, detached, Y-shifted {@link StructureStart}s whose bounding
     * boxes reach chunk {@code (chunkX, chunkZ)} across Nether, Overworld, and End (S2/S7).
     *
     * <p>When a column snapshot is already cached in {@link SourceLayerExtractor}, resolves its
     * captured {@link SourceColumnSnapshot#structureReferences()} and {@link SourceColumnSnapshot#structureStartTags()}
     * directly. Otherwise uses vanilla {@link StructurePlacement} + {@link Structure#generate} strictly
     * as an XZ reachability pre-filter and resolves any reaching origin chunk through
     * {@link SourceLayerExtractor#getSnapshot}, capturing post-{@code FEATURES} placed piece bounds
     * on the source executor without promoting source chunks to {@code FULL}.
     */
    public List<StructureStart> structureStarts(int chunkX, int chunkZ) {
        if (extractor.isClosed()) return List.of();
        long colKey = ChunkPos.asLong(chunkX, chunkZ);
        List<StructureStart> cached = columnStartsCache.get(colKey);
        if (cached != null) return cached;

        int minBlockX = chunkX << 4;
        int minBlockZ = chunkZ << 4;
        int maxBlockX = minBlockX + 15;
        int maxBlockZ = minBlockZ + 15;
        List<StructureStart> result = new ArrayList<>();

        for (AxisBands.Band band : SOURCE_BANDS) {
            if (extractor.isClosed()) return List.of();
            ServerLevel src = AxisWorlds.sourceLevel(server, band);
            if (src == null) continue;

            SourceColumnSnapshot colSnap = extractor.getCached(band, chunkX, chunkZ);
            if (colSnap != null) {
                collectReachingStartsFromSnapshot(
                        band, src, colSnap, chunkX, chunkZ, minBlockX, minBlockZ, maxBlockX, maxBlockZ, result);
                continue;
            }

            ChunkGenerator gen = src.getChunkSource().getGenerator();
            ChunkGeneratorStructureState state = src.getChunkSource().getGeneratorState();
            Set<OriginStructureKey> seen = new HashSet<>();
            for (Holder<StructureSet> setHolder : state.possibleStructureSets()) {
                collectReachingStartsForSet(
                        band, src, gen, state, setHolder,
                        chunkX, chunkZ, minBlockX, minBlockZ, maxBlockX, maxBlockZ, seen, result);
            }
        }

        List<StructureStart> frozen = result.isEmpty() ? List.of() : List.copyOf(result);
        if (!extractor.isClosed()) {
            columnStartsCache.put(colKey, frozen);
        }
        return frozen;
    }

    private void collectReachingStartsFromSnapshot(
            AxisBands.Band band,
            ServerLevel src,
            SourceColumnSnapshot colSnap,
            int chunkX,
            int chunkZ,
            int minBlockX,
            int minBlockZ,
            int maxBlockX,
            int maxBlockZ,
            List<StructureStart> out) {
        long selfLong = ChunkPos.asLong(chunkX, chunkZ);
        Set<OriginStructureKey> seen = new HashSet<>();

        for (Map.Entry<Structure, long[]> entry : colSnap.structureReferences().entrySet()) {
            Structure structure = entry.getKey();
            for (long originLong : entry.getValue()) {
                OriginStructureKey key = new OriginStructureKey(band, structure, originLong);
                if (!seen.add(key)) continue;
                int originCx = ChunkPos.getX(originLong);
                int originCz = ChunkPos.getZ(originLong);
                SourceColumnSnapshot preloaded = (originLong == selfLong) ? colSnap : null;
                StructureStart start = resolvePlacedOriginStart(band, src, structure, originCx, originCz, preloaded);
                if (start != null && start.isValid()
                        && start.getBoundingBox().intersects(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
                    out.add(start);
                }
            }
        }

        // Also include any start originating directly in colSnap in case self-reference wasn't present.
        for (Structure structure : colSnap.structureStartTags().keySet()) {
            OriginStructureKey key = new OriginStructureKey(band, structure, selfLong);
            if (!seen.add(key)) continue;
            StructureStart start = resolvePlacedOriginStart(band, src, structure, chunkX, chunkZ, colSnap);
            if (start != null && start.isValid()
                    && start.getBoundingBox().intersects(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
                out.add(start);
            }
        }
    }

    private void collectReachingStartsForSet(
            AxisBands.Band band,
            ServerLevel src,
            ChunkGenerator gen,
            ChunkGeneratorStructureState state,
            Holder<StructureSet> setHolder,
            int chunkX,
            int chunkZ,
            int minBlockX,
            int minBlockZ,
            int maxBlockX,
            int maxBlockZ,
            Set<OriginStructureKey> seen,
            List<StructureStart> out) {
        StructurePlacement placement = setHolder.value().placement();
        if (placement instanceof RandomSpreadStructurePlacement spread) {
            int sp = spread.spacing();
            int minRx = Math.floorDiv(chunkX - REFERENCE_REACH, sp);
            int maxRx = Math.floorDiv(chunkX + REFERENCE_REACH, sp);
            int minRz = Math.floorDiv(chunkZ - REFERENCE_REACH, sp);
            int maxRz = Math.floorDiv(chunkZ + REFERENCE_REACH, sp);
            long seed = state.getLevelSeed();
            for (int rx = minRx; rx <= maxRx; rx++) {
                for (int rz = minRz; rz <= maxRz; rz++) {
                    ChunkPos cand = sp == 1
                            ? new ChunkPos(rx, rz)
                            : spread.getPotentialStructureChunk(seed, rx * sp, rz * sp);
                    if (Math.abs(cand.x - chunkX) <= REFERENCE_REACH
                            && Math.abs(cand.z - chunkZ) <= REFERENCE_REACH
                            && placement.isStructureChunk(state, cand.x, cand.z)) {
                        maybeAddReachingStart(band, src, gen, state, setHolder, cand.x, cand.z,
                                minBlockX, minBlockZ, maxBlockX, maxBlockZ, seen, out);
                    }
                }
            }
        } else if (placement instanceof ConcentricRingsStructurePlacement rings) {
            List<ChunkPos> ringPositions = state.getRingPositionsFor(rings);
            if (ringPositions != null) {
                for (ChunkPos cand : ringPositions) {
                    if (Math.abs(cand.x - chunkX) <= REFERENCE_REACH
                            && Math.abs(cand.z - chunkZ) <= REFERENCE_REACH
                            && placement.isStructureChunk(state, cand.x, cand.z)) {
                        maybeAddReachingStart(band, src, gen, state, setHolder, cand.x, cand.z,
                                minBlockX, minBlockZ, maxBlockX, maxBlockZ, seen, out);
                    }
                }
            }
        } else {
            for (int ox = chunkX - REFERENCE_REACH; ox <= chunkX + REFERENCE_REACH; ox++) {
                for (int oz = chunkZ - REFERENCE_REACH; oz <= chunkZ + REFERENCE_REACH; oz++) {
                    if (placement.isStructureChunk(state, ox, oz)) {
                        maybeAddReachingStart(band, src, gen, state, setHolder, ox, oz,
                                minBlockX, minBlockZ, maxBlockX, maxBlockZ, seen, out);
                    }
                }
            }
        }
    }

    private void maybeAddReachingStart(
            AxisBands.Band band,
            ServerLevel src,
            ChunkGenerator gen,
            ChunkGeneratorStructureState state,
            Holder<StructureSet> setHolder,
            int originCx,
            int originCz,
            int minBlockX,
            int minBlockZ,
            int maxBlockX,
            int maxBlockZ,
            Set<OriginStructureKey> seen,
            List<StructureStart> out) {
        long originLong = ChunkPos.asLong(originCx, originCz);

        // Fast path: if the origin column snapshot is already cached, inspect its captured starts directly.
        SourceColumnSnapshot cachedOrigin = extractor.getCached(band, originCx, originCz);
        if (cachedOrigin != null) {
            for (StructureSet.StructureSelectionEntry entry : setHolder.value().structures()) {
                Structure structure = entry.structure().value();
                if (!cachedOrigin.structureStartTags().containsKey(structure)) continue;
                OriginStructureKey key = new OriginStructureKey(band, structure, originLong);
                if (!seen.add(key)) continue;
                StructureStart start = resolvePlacedOriginStart(band, src, structure, originCx, originCz, cachedOrigin);
                if (start != null && start.isValid()
                        && start.getBoundingBox().intersects(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
                    out.add(start);
                }
            }
            return;
        }

        // Pure-math XZ reachability pre-filter (placement-time Y moves never change XZ bounds).
        PrefilterHit hit = prefilterOriginSet(band, src, gen, state, setHolder.value(), originCx, originCz);
        if (hit == null || !hit.xzBox().intersects(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
            return;
        }

        OriginStructureKey key = new OriginStructureKey(band, hit.structure(), originLong);
        if (!seen.add(key)) return;

        StructureStart start = resolvePlacedOriginStart(band, src, hit.structure(), originCx, originCz, null);
        if (start != null && start.isValid()
                && start.getBoundingBox().intersects(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
            out.add(start);
        }
    }

    /**
     * Returns the post-placement, detached, Y-shifted {@link StructureStart} for {@code structure}
     * originating at {@code (chunkX, chunkZ)}, or {@code null} if none starts there.
     */
    @Nullable
    public StructureStart structureStart(Structure structure, int chunkX, int chunkZ) {
        if (extractor.isClosed() || structure == null) return null;
        List<StructureOwner> owners = structureOwnerIndex().get(structure);
        if (owners == null || owners.isEmpty()) return null;
        long originLong = ChunkPos.asLong(chunkX, chunkZ);

        for (StructureOwner owner : owners) {
            AxisBands.Band band = owner.band();
            OriginStructureKey key = new OriginStructureKey(band, structure, originLong);
            Optional<StructureStart> cached = originStartCache.get(key);
            if (cached != null) {
                if (cached.isPresent()) return cached.get();
                continue;
            }

            ServerLevel src = AxisWorlds.sourceLevel(server, band);
            if (src == null) continue;

            SourceColumnSnapshot cachedOrigin = extractor.getCached(band, chunkX, chunkZ);
            if (cachedOrigin != null) {
                StructureStart start = resolvePlacedOriginStart(band, src, structure, chunkX, chunkZ, cachedOrigin);
                if (start != null && start.isValid()) return start;
                continue;
            }

            ChunkGenerator gen = src.getChunkSource().getGenerator();
            ChunkGeneratorStructureState state = src.getChunkSource().getGeneratorState();
            if (!owner.setHolder().value().placement().isStructureChunk(state, chunkX, chunkZ)) {
                continue;
            }

            // Pre-filter before triggering a snapshot capture on empty placement cells (e.g. biome mismatch).
            PrefilterHit hit = prefilterOriginSet(band, src, gen, state, owner.setHolder().value(), chunkX, chunkZ);
            if (hit == null || hit.structure() != structure) {
                continue;
            }

            StructureStart start = resolvePlacedOriginStart(band, src, structure, chunkX, chunkZ, null);
            if (start != null && start.isValid()) {
                return start;
            }
        }
        return null;
    }

    /**
     * Resolves and caches the post-{@code FEATURES} placed {@link StructureStart} for
     * {@code (band, structure, originCx, originCz)} from {@link SourceColumnSnapshot#structureStartTags()}
     * (captured on the source level's {@code worldgenMailbox}), returning a detached, Y-shifted copy.
     */
    @Nullable
    private StructureStart resolvePlacedOriginStart(
            AxisBands.Band band,
            ServerLevel src,
            Structure structure,
            int originCx,
            int originCz,
            @Nullable SourceColumnSnapshot preloadedOrigin) {
        OriginStructureKey key = new OriginStructureKey(band, structure, ChunkPos.asLong(originCx, originCz));
        Optional<StructureStart> cached = originStartCache.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }

        SourceColumnSnapshot originSnap = preloadedOrigin != null
                ? preloadedOrigin
                : extractor.getSnapshot(band, originCx, originCz);
        if (originSnap == null) {
            return null;
        }

        CompoundTag tag = originSnap.structureStartTags().get(structure);
        if (tag == null) {
            if (!extractor.isClosed()) {
                originStartCache.put(key, Optional.empty());
            }
            return null;
        }

        StructurePieceSerializationContext pieceCtx = StructurePieceSerializationContext.fromLevel(src);
        StructureStart loaded = StructureStart.loadStaticStart(pieceCtx, tag.copy(), src.getSeed());
        if (loaded == null || !loaded.isValid()) {
            if (!extractor.isClosed()) {
                originStartCache.put(key, Optional.empty());
            }
            return null;
        }

        StructureStart shifted = shiftDetachedStart(loaded, band.offsetY());
        if (!extractor.isClosed()) {
            originStartCache.put(key, Optional.of(shifted));
        }
        return shifted;
    }

    @Nullable
    private PrefilterHit prefilterOriginSet(
            AxisBands.Band band,
            ServerLevel src,
            ChunkGenerator gen,
            ChunkGeneratorStructureState state,
            StructureSet set,
            int originCx,
            int originCz) {
        OriginSetKey key = new OriginSetKey(band, set, ChunkPos.asLong(originCx, originCz));
        Optional<PrefilterHit> cached = prefilterCache.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }

        StructureStart generated = generateVanillaStartForSet(src, gen, state, set, new ChunkPos(originCx, originCz));
        if (generated == null || !generated.isValid()) {
            prefilterCache.put(key, Optional.empty());
            return null;
        }

        PrefilterHit hit = new PrefilterHit(generated.getStructure(), generated.getBoundingBox());
        prefilterCache.put(key, Optional.of(hit));
        return hit;
    }

    @Nullable
    private static StructureStart generateVanillaStartForSet(
            ServerLevel src,
            ChunkGenerator gen,
            ChunkGeneratorStructureState state,
            StructureSet set,
            ChunkPos originPos) {
        List<StructureSet.StructureSelectionEntry> entries = set.structures();
        if (entries.isEmpty()) return null;

        if (entries.size() == 1) {
            return tryGenerateEntry(src, gen, state, entries.get(0), originPos);
        }

        ArrayList<StructureSet.StructureSelectionEntry> pool = new ArrayList<>(entries);
        WorldgenRandom rng = new WorldgenRandom(new LegacyRandomSource(0L));
        rng.setLargeFeatureSeed(state.getLevelSeed(), originPos.x, originPos.z);
        int totalWeight = 0;
        for (StructureSet.StructureSelectionEntry e : pool) {
            totalWeight += e.weight();
        }
        while (!pool.isEmpty() && totalWeight > 0) {
            int roll = rng.nextInt(totalWeight);
            int idx = 0;
            for (StructureSet.StructureSelectionEntry e : pool) {
                roll -= e.weight();
                if (roll < 0) break;
                idx++;
            }
            StructureSet.StructureSelectionEntry chosen = pool.get(idx);
            StructureStart start = tryGenerateEntry(src, gen, state, chosen, originPos);
            if (start != null && start.isValid()) {
                return start;
            }
            pool.remove(idx);
            totalWeight -= chosen.weight();
        }
        return null;
    }

    @Nullable
    private static StructureStart tryGenerateEntry(
            ServerLevel src,
            ChunkGenerator gen,
            ChunkGeneratorStructureState state,
            StructureSet.StructureSelectionEntry entry,
            ChunkPos originPos) {
        Structure structure = entry.structure().value();
        HolderSet<Biome> validBiomes = structure.biomes();
        StructureStart start = structure.generate(
                src.registryAccess(),
                gen,
                gen.getBiomeSource(),
                state.randomState(),
                src.getStructureManager(),
                state.getLevelSeed(),
                originPos,
                0,
                src,
                validBiomes::contains);
        return start.isValid() ? start : null;
    }

    private static StructureStart shiftDetachedStart(StructureStart fresh, int dy) {
        if (dy != 0) {
            for (StructurePiece piece : fresh.getPieces()) {
                piece.move(0, dy, 0);
            }
        }
        // Build a fresh StructureStart so cachedBoundingBox is computed strictly from shifted pieces (S7).
        StructureStart shifted = new StructureStart(
                fresh.getStructure(),
                fresh.getChunkPos(),
                fresh.getReferences(),
                new PiecesContainer(fresh.getPieces()));
        shifted.getBoundingBox();
        return shifted;
    }

    /**
     * Delegates {@code /locate structure}, Eyes of Ender, and explorer maps to the owning hidden
     * source level(s) and shifts the returned Y by the layer's offset (S7).
     */
    @Nullable
    public BlockPos locate(Predicate<Structure> wanted, int x, int z, int radius) {
        if (extractor.isClosed() || wanted == null) return null;
        if (server.isSameThread()) {
            return locateOnServerThread(wanted, x, z, radius);
        }
        try {
            return server.submit(() -> locateOnServerThread(wanted, x, z, radius)).join();
        } catch (CancellationException | CompletionException ex) {
            return null;
        }
    }

    @Nullable
    private BlockPos locateOnServerThread(Predicate<Structure> wanted, int x, int z, int radius) {
        if (extractor.isClosed()) return null;
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Map<Structure, List<AxisBands.Band>> index = structureBandIndex();

        Map<AxisBands.Band, List<Holder<Structure>>> byBand = new EnumMap<>(AxisBands.Band.class);
        for (Holder.Reference<Structure> holder : registry.holders().toList()) {
            if (!wanted.test(holder.value())) continue;
            List<AxisBands.Band> bands = index.get(holder.value());
            if (bands == null || bands.isEmpty()) continue;
            for (AxisBands.Band band : bands) {
                byBand.computeIfAbsent(band, b -> new ArrayList<>()).add(holder);
            }
        }
        if (byBand.isEmpty()) return null;

        BlockPos queryPos = new BlockPos(x, 0, z);
        BlockPos best = null;
        long bestHorizDistSq = Long.MAX_VALUE;

        for (AxisBands.Band band : SOURCE_BANDS) {
            List<Holder<Structure>> holders = byBand.get(band);
            if (holders == null || holders.isEmpty()) continue;
            ServerLevel src = AxisWorlds.sourceLevel(server, band);
            if (src == null) continue;

            Pair<BlockPos, Holder<Structure>> pair = src.getChunkSource().getGenerator()
                    .findNearestMapStructure(src, HolderSet.direct(holders), queryPos, radius, false);
            if (pair == null) continue;

            BlockPos vanilla = pair.getFirst();
            int dy = band.offsetY();
            int shiftedY = dy != 0
                    ? vanilla.getY() + dy
                    : Mth.clamp(vanilla.getY(), AxisBands.OVERWORLD_MIN_Y, AxisBands.OVERWORLD_MAX_Y);
            BlockPos shifted = new BlockPos(vanilla.getX(), shiftedY, vanilla.getZ());

            long dx = (long) shifted.getX() - x;
            long dz = (long) shifted.getZ() - z;
            long distSq = dx * dx + dz * dz;
            if (best == null || distSq < bestHorizDistSq) {
                best = shifted;
                bestHorizDistSq = distSq;
            }
        }
        return best;
    }

    /**
     * Delegates {@code /locate biome} to the backing source levels' noise biome samplers (starting
     * with the band containing {@code from.getY()}, then searching remaining source bands) and
     * shifts the returned Y by the layer's offset.
     */
    @Nullable
    public Pair<BlockPos, Holder<Biome>> findBiome(
            Predicate<Holder<Biome>> wanted, BlockPos from, int radius, int horizontalStep) {
        if (extractor.isClosed() || wanted == null) return null;
        AxisBands.Band startBand = AxisBands.ofY(from.getY());
        AxisBands.Band[] order = switch (startBand) {
            case NETHER, LOWER_TRANSITION, BELOW_WORLD -> new AxisBands.Band[]{
                    AxisBands.Band.NETHER, AxisBands.Band.OVERWORLD, AxisBands.Band.END};
            case END, UPPER_TRANSITION, ABOVE_WORLD -> new AxisBands.Band[]{
                    AxisBands.Band.END, AxisBands.Band.OVERWORLD, AxisBands.Band.NETHER};
            case OVERWORLD -> SOURCE_BANDS;
        };

        int step = Math.max(1, horizontalStep);
        for (AxisBands.Band band : order) {
            ServerLevel src = AxisWorlds.sourceLevel(server, band);
            if (src == null) continue;
            int nativeMin = band.toNativeY(band.minY());
            int nativeMax = band.toNativeY(band.maxY());
            int nativeY = (startBand == band)
                    ? Mth.clamp(band.toNativeY(from.getY()), nativeMin, nativeMax)
                    : 64;

            Pair<BlockPos, Holder<Biome>> found;
            if (band == AxisBands.Band.NETHER) {
                // Nether's DimensionType height is 256, but only 0..127 (logicalHeight) exists in Axis Mundi;
                // search strictly within 0..127 so located Nether biomes never land above the -273 roof seam.
                found = findBiomeInNetherSlice(src, wanted, from.getX(), nativeY, from.getZ(), radius, step);
            } else {
                found = src.findClosestBiome3d(
                        wanted, new BlockPos(from.getX(), nativeY, from.getZ()), radius, step, 64);
            }
            if (found != null) {
                BlockPos vanilla = found.getFirst();
                int shiftedY = Mth.clamp(vanilla.getY() + band.offsetY(), band.minY(), band.maxY());
                return Pair.of(new BlockPos(vanilla.getX(), shiftedY, vanilla.getZ()), found.getSecond());
            }
        }
        return null;
    }

    @Nullable
    private static Pair<BlockPos, Holder<Biome>> findBiomeInNetherSlice(
            ServerLevel nether,
            Predicate<Holder<Biome>> wanted,
            int x,
            int preferredNativeY,
            int z,
            int radius,
            int step) {
        BiomeSource biomeSource = nether.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = nether.getChunkSource().randomState().sampler();
        int[] probeYs = {Mth.clamp(preferredNativeY, 8, 120), 64, 32, 96};
        Pair<BlockPos, Holder<Biome>> best = null;
        long bestDistSq = Long.MAX_VALUE;
        for (int py : probeYs) {
            Pair<BlockPos, Holder<Biome>> candidate = biomeSource.findBiomeHorizontal(
                    x, py, z, radius, step, wanted, nether.getRandom(), true, sampler);
            if (candidate == null) continue;
            BlockPos pos = candidate.getFirst();
            long dx = (long) pos.getX() - x;
            long dz = (long) pos.getZ() - z;
            long distSq = dx * dx + dz * dz;
            if (best == null || distSq < bestDistSq) {
                best = candidate;
                bestDistSq = distSq;
            }
            if (distSq == 0L) break;
        }
        return best;
    }
}
