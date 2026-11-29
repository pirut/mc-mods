package io.github.pirut.axismundi.dragon;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisReadiness;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;
import net.minecraft.world.level.block.state.pattern.BlockPattern;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.EndPodiumFeature;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shared Ender Dragon fight helpers for Axis Mundi's End layer (Y {@value AxisBands#END_MIN_Y}..{@value AxisBands#END_MAX_Y}).
 *
 * <p>Resolves ledger findings S11, N8, and S12:
 * <ul>
 *   <li>Real End arena cube pinning ({@code cx, cz ∈ [-7, 7], cy ∈ [40, 50]}) covering the main island,
 *       all 10 obsidian spikes, and all radius-96 End gateways.</li>
 *   <li>End-band bounded height queries via Chunks3 {@link CubeWorld#heightTop(Heightmap.Types, int, int, int, int)}.</li>
 *   <li>End cube scanning for active exit fountains and podium pattern discovery (never reading carrier chunk BEs).</li>
 *   <li>End-band bounded crystal scans for spikes.</li>
 * </ul>
 */
public final class AxisDragon {
    /** Real arena cube footprint: covers radius-96 gateways (±97 blocks -> cubes -7..6) and 1-cube margin. */
    public static final int ARENA_MIN_CX = -7;
    public static final int ARENA_MAX_CX = 7;
    public static final int ARENA_MIN_CZ = -7;
    public static final int ARENA_MAX_CZ = 7;
    public static final int ARENA_MIN_CY = AxisBands.END_MIN_CUBE_Y; // 40 (Y 640)
    public static final int ARENA_MAX_CY = 50;                        // 50 (Y 815)

    /** Chunk radius scanned for active End portal blocks in End cubes (matches vanilla EndDragonFight). */
    public static final int PORTAL_SCAN_CHUNK_RADIUS = 8;

    /** Vanilla gateway placement height (75) and shifted Axis Mundi End height (715). */
    public static final int VANILLA_GATEWAY_Y = 75;
    public static final int AXIS_GATEWAY_Y = VANILLA_GATEWAY_Y + AxisBands.END_OFFSET;

    /** Shifted dragon spawn / respawn beam anchor: (0, 768, 0). */
    public static final BlockPos DRAGON_BEAM_TARGET =
            new BlockPos(0, EndDragonFight.DRAGON_SPAWN_Y + AxisBands.END_OFFSET, 0);

    private AxisDragon() {}

    /**
     * End-local height query: returns {@code highestMatchingY + 1} within {@code [640, 895]}
     * (or {@code 640} when empty), matching vanilla End's {@code getHeight} shifted by {@code +640}.
     */
    public static int endHeight(Level level, Heightmap.Types type, int x, int z) {
        if (!AxisWorlds.isAxisWorld(level)) {
            return level.getHeight(type, x, z);
        }
        CubeWorld cubes = CubicLevel.of(level);
        if (cubes == null) {
            return level.getHeight(type, x, z);
        }
        return cubes.heightTop(type, x, z, AxisBands.END_MIN_Y, AxisBands.END_MAX_Y) + 1;
    }

    /** End-local replacement for {@link Level#getHeightmapPos(Heightmap.Types, BlockPos)}. */
    public static BlockPos endHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        if (!AxisWorlds.isAxisWorld(level)) {
            return level.getHeightmapPos(type, pos);
        }
        return new BlockPos(pos.getX(), endHeight(level, type, pos.getX(), pos.getZ()), pos.getZ());
    }

    /**
     * Bounds a spike's crystal scan AABB vertically to the End layer {@code [640, 896)} in Axis Mundi
     * so End Crystals placed in Overworld or Nether below a spike XZ are never counted or mutated.
     */
    public static AABB endSpikeCrystalBox(Level level, SpikeFeature.EndSpike spike) {
        AABB raw = spike.getTopBoundingBox();
        if (!AxisWorlds.isAxisWorld(level)) {
            return raw;
        }
        return new AABB(
                raw.minX,
                AxisBands.END_MIN_Y,
                raw.minZ,
                raw.maxX,
                AxisBands.END_MAX_Y + 1.0,
                raw.maxZ);
    }

    /** Returns true iff world Y lies strictly inside Axis Mundi's End band {@code [640.0, 896.0)}. */
    public static boolean isInEndBandY(double y) {
        return y >= AxisBands.END_MIN_Y && y < AxisBands.END_MAX_Y + 1.0;
    }

    /** Returns true iff {@code entity}'s own Y lies inside Axis Mundi's End band {@code [640.0, 896.0)} (S2/S3/S4/S5). */
    public static boolean isInEndBand(@Nullable Entity entity) {
        return entity != null && isInEndBandY(entity.getY());
    }

    /** Returns true iff block position {@code pos} lies inside Axis Mundi's End band {@code [640, 895]} (S3). */
    public static boolean isInEndBandPos(BlockPos pos) {
        return pos.getY() >= AxisBands.END_MIN_Y && pos.getY() <= AxisBands.END_MAX_Y;
    }

    /** Clamps a dragon flight target's Y coordinate inside Axis Mundi's End band {@code [640.0, 895.0]} (S2). */
    public static Vec3 clampToEndBand(Vec3 target) {
        double clampedY = Mth.clamp(target.y, AxisBands.END_MIN_Y, AxisBands.END_MAX_Y);
        return clampedY == target.y ? target : new Vec3(target.x, clampedY, target.z);
    }

    /** Shifts an End-local block position into Axis Mundi End-band world coordinates. */
    public static BlockPos shiftEndPos(BlockPos endLocalPos) {
        return endLocalPos.above(AxisBands.END_OFFSET);
    }

    /** Acquires the End arena cube lease pin if not already held for {@code token}. */
    public static void ensureArenaPinned(ServerLevel level, Object token) {
        if (!AxisReadiness.isPinned(level, token)) {
            AxisReadiness.pinBox(
                    level,
                    token,
                    ARENA_MIN_CX,
                    ARENA_MAX_CX,
                    ARENA_MIN_CY,
                    ARENA_MAX_CY,
                    ARENA_MIN_CZ,
                    ARENA_MAX_CZ);
        }
    }

    /** Releases the End arena cube lease pin for {@code token}, if held. */
    public static void unpinArena(ServerLevel level, Object token) {
        if (AxisReadiness.isPinned(level, token)) {
            AxisReadiness.unpin(level, token);
        }
    }

    /**
     * Returns true iff both the real End arena cube lease is ready and the underlying carrier chunks
     * in {@code [-7..7] x [-7..7]} around {@code origin} are at least {@link FullChunkStatus#ENTITY_TICKING}.
     */
    public static boolean isArenaReady(ServerLevel level, Object token, BlockPos origin) {
        if (!AxisReadiness.isPinReady(level, token)) {
            return false;
        }
        return areArenaCarrierChunksLoaded(level, origin);
    }

    /** Checks that carrier chunks covering the pinned arena box are loaded and ticking. */
    public static boolean areArenaCarrierChunksLoaded(ServerLevel level, BlockPos origin) {
        ChunkPos center = new ChunkPos(origin);
        for (int cx = center.x + ARENA_MIN_CX; cx <= center.x + ARENA_MAX_CX; cx++) {
            for (int cz = center.z + ARENA_MIN_CZ; cz <= center.z + ARENA_MAX_CZ; cz++) {
                ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    return false;
                }
                if (!levelChunk.getFullStatus().isOrAfter(FullChunkStatus.ENTITY_TICKING)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Scans loaded End-band cubes ({@code cy ∈ [40, 55]}) around {@code origin} for any active End portal
     * block or {@link TheEndPortalBlockEntity}. Never reads carrier {@link LevelChunk#getBlockEntities()},
     * and never matches Overworld Stronghold portals.
     */
    public static boolean hasActiveExitPortalInEndCubes(ServerLevel level, BlockPos origin) {
        CubeWorld cubes = CubicLevel.of(level);
        if (cubes == null) {
            return false;
        }
        ChunkPos center = new ChunkPos(origin);
        for (int cx = center.x - PORTAL_SCAN_CHUNK_RADIUS; cx <= center.x + PORTAL_SCAN_CHUNK_RADIUS; cx++) {
            for (int cz = center.z - PORTAL_SCAN_CHUNK_RADIUS; cz <= center.z + PORTAL_SCAN_CHUNK_RADIUS; cz++) {
                for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
                    Cube cube = cubes.cube(CubeKey.pack(cx, cy, cz));
                    if (cube == null) continue;
                    for (BlockEntity be : cube.blockEntities().values()) {
                        if (be instanceof TheEndPortalBlockEntity && !be.isRemoved()) {
                            BlockPos pos = be.getBlockPos();
                            if (pos.getY() >= AxisBands.END_MIN_Y
                                    && pos.getY() <= AxisBands.END_MAX_Y
                                    && cube.get(pos.getX(), pos.getY(), pos.getZ()).is(Blocks.END_PORTAL)) {
                                return true;
                            }
                        }
                    }
                    if (!cube.isEmpty() && cube.section.maybeHas(s -> s.is(Blocks.END_PORTAL))) {
                        for (int ly = 0; ly < 16; ly++) {
                            for (int lz = 0; lz < 16; lz++) {
                                for (int lx = 0; lx < 16; lx++) {
                                    if (cube.section.getBlockState(lx, ly, lz).is(Blocks.END_PORTAL)) {
                                        return true;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * Locates the End exit podium pattern by scanning End-band cubes first (block entities and
     * {@code Blocks.END_PORTAL} states), then falling back to an End-local vertical scan at the
     * podium XZ down to {@link AxisBands#END_MIN_Y}. Never reads carrier chunk block entities.
     */
    @Nullable
    public static BlockPattern.BlockPatternMatch findExitPortalInEndCubes(
            ServerLevel level, BlockPos origin, BlockPattern exitPortalPattern) {
        CubeWorld cubes = CubicLevel.of(level);
        if (cubes != null) {
            ChunkPos center = new ChunkPos(origin);
            for (int cx = center.x - PORTAL_SCAN_CHUNK_RADIUS; cx <= center.x + PORTAL_SCAN_CHUNK_RADIUS; cx++) {
                for (int cz = center.z - PORTAL_SCAN_CHUNK_RADIUS; cz <= center.z + PORTAL_SCAN_CHUNK_RADIUS; cz++) {
                    for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
                        Cube cube = cubes.cube(CubeKey.pack(cx, cy, cz));
                        if (cube == null) continue;
                        for (BlockEntity be : cube.blockEntities().values()) {
                            if (be instanceof TheEndPortalBlockEntity && !be.isRemoved()) {
                                BlockPos pos = be.getBlockPos();
                                if (pos.getY() >= AxisBands.END_MIN_Y && pos.getY() <= AxisBands.END_MAX_Y) {
                                    BlockPattern.BlockPatternMatch match = exitPortalPattern.find(level, pos);
                                    if (match != null) {
                                        return match;
                                    }
                                }
                            }
                        }
                        if (!cube.isEmpty() && cube.section.maybeHas(s -> s.is(Blocks.END_PORTAL))) {
                            int x0 = cx << 4;
                            int y0 = cy << 4;
                            int z0 = cz << 4;
                            for (int ly = 0; ly < 16; ly++) {
                                for (int lz = 0; lz < 16; lz++) {
                                    for (int lx = 0; lx < 16; lx++) {
                                        if (cube.section.getBlockState(lx, ly, lz).is(Blocks.END_PORTAL)) {
                                            BlockPattern.BlockPatternMatch match =
                                                    exitPortalPattern.find(level, new BlockPos(x0 + lx, y0 + ly, z0 + lz));
                                            if (match != null) {
                                                return match;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        BlockPos podiumAnchor = EndPodiumFeature.getLocation(origin);
        int topY = endHeight(level, Heightmap.Types.MOTION_BLOCKING, podiumAnchor.getX(), podiumAnchor.getZ());
        for (int y = topY; y >= AxisBands.END_MIN_Y; y--) {
            BlockPattern.BlockPatternMatch match =
                    exitPortalPattern.find(level, new BlockPos(podiumAnchor.getX(), y, podiumAnchor.getZ()));
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    /**
     * Ensures the bounded cube neighborhood around {@code center} is loaded before a synchronous
     * End feature write (e.g., radius-96 gateway placement or podium discovery on respawn).
     * When the arena lease is already ready, every cube is present and this is a fast O(radius³) check.
     */
    public static void ensureCubesLoadedAround(ServerLevel level, BlockPos center, int cubeRadius) {
        if (!(CubicLevel.of(level) instanceof ServerCubeWorld cubes)) {
            return;
        }
        int r = Math.max(0, Math.min(cubeRadius, 2));
        int cx = center.getX() >> 4;
        int cy = center.getY() >> 4;
        int cz = center.getZ() >> 4;
        for (int dy = -r; dy <= r; dy++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (cubes.cube(CubeKey.pack(cx + dx, cy + dy, cz + dz)) == null) {
                        AxisReadiness.ensureLoadedSync(level, center, r);
                        return;
                    }
                }
            }
        }
    }
}
