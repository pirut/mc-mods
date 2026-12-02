package io.github.pirut.axismundi.gen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.BlackholeTickAccess;
import net.minecraft.world.ticks.LevelTickAccess;

/**
 * Read-only 3x3 {@code ProtoChunk}-backed {@link ServerLevelAccessor} used to execute vanilla's
 * Overworld initial animal pass ({@code NaturalSpawner.spawnMobsForChunkGeneration}) at snapshot
 * time without mutating any source {@code ProtoChunk} or promoting any chunk to {@code FULL} (N4).
 *
 * <p>Reproduces both vanilla RNG paths verbatim:
 * <ol>
 *   <li>The {@code WorldgenRandom} seeded via {@code setDecorationSeed(seed, minX, minZ)} in
 *       {@code NoiseBasedChunkGenerator.spawnOriginalMobs} (passed to {@code NaturalSpawner}).</li>
 *   <li>{@link #getRandom()}, seeded via {@code randomState().getOrCreateRandomFactory("worldgen_region_random").at(centerPos)}
 *       matching {@code WorldGenRegion.<init>} (used by {@code SpawnPlacements.checkSpawnRules} and {@code Mob.finalizeSpawn}).</li>
 * </ol>
 */
final class SnapshotAnimalRegion implements ServerLevelAccessor {
    private static final ResourceLocation WORLDGEN_REGION_RANDOM =
            ResourceLocation.withDefaultNamespace("worldgen_region_random");

    private final ServerLevel sourceLevel;
    /** Row-major 3x3 array indexed by {@code (dz + 1) * 3 + (dx + 1)} around {@link #centerPos}. */
    private final ChunkAccess[] grid;
    private final ChunkPos centerPos;
    private final RandomSource random;
    private final BiomeManager biomeManager;
    private final List<CompoundTag> captured = new ArrayList<>();

    SnapshotAnimalRegion(ServerLevel sourceLevel, ChunkAccess[] grid3x3, ChunkPos centerPos) {
        this.sourceLevel = sourceLevel;
        this.grid = grid3x3;
        this.centerPos = centerPos;
        this.random = sourceLevel.getChunkSource().randomState()
                .getOrCreateRandomFactory(WORLDGEN_REGION_RANDOM)
                .at(centerPos.getWorldPosition());
        this.biomeManager = new BiomeManager(this, BiomeManager.obfuscateSeed(sourceLevel.getSeed()));
    }

    List<CompoundTag> capturedEntities() {
        return captured;
    }

    @Nullable
    private ChunkAccess localChunk(int cx, int cz) {
        int dx = cx - centerPos.x;
        int dz = cz - centerPos.z;
        if (dx < -1 || dx > 1 || dz < -1 || dz > 1) return null;
        return grid[(dz + 1) * 3 + (dx + 1)];
    }

    @Override
    public ServerLevel getLevel() {
        return sourceLevel;
    }

    @Override
    public long nextSubTickCount() {
        return 0L;
    }

    @Override
    public LevelTickAccess<Block> getBlockTicks() {
        return BlackholeTickAccess.emptyLevelList();
    }

    @Override
    public LevelTickAccess<Fluid> getFluidTicks() {
        return BlackholeTickAccess.emptyLevelList();
    }

    @Override
    public LevelData getLevelData() {
        return sourceLevel.getLevelData();
    }

    @Override
    public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) {
        return new DifficultyInstance(sourceLevel.getDifficulty(), sourceLevel.getDayTime(), 0L, sourceLevel.getMoonBrightness());
    }

    @Nullable
    @Override
    public MinecraftServer getServer() {
        return sourceLevel.getServer();
    }

    @Override
    public ChunkSource getChunkSource() {
        return sourceLevel.getChunkSource();
    }

    @Override
    public RandomSource getRandom() {
        return random;
    }

    @Override
    public void playSound(@Nullable Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {}

    @Override
    public void addParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {}

    @Override
    public void levelEvent(@Nullable Player player, int type, BlockPos pos, int data) {}

    @Override
    public void gameEvent(Holder<GameEvent> gameEvent, Vec3 pos, GameEvent.Context context) {}

    @Override
    public RegistryAccess registryAccess() {
        return sourceLevel.registryAccess();
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return sourceLevel.enabledFeatures();
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return 1.0F;
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return sourceLevel.getLightEngine();
    }

    @Override
    public WorldBorder getWorldBorder() {
        return sourceLevel.getWorldBorder();
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        ChunkAccess chunk = localChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk != null ? chunk.getBlockEntity(pos) : null;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        ChunkAccess chunk = localChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk != null ? chunk.getBlockState(pos) : Blocks.AIR.defaultBlockState();
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        ChunkAccess chunk = localChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk != null ? chunk.getFluidState(pos) : Fluids.EMPTY.defaultFluidState();
    }

    @Override
    public List<Entity> getEntities(@Nullable Entity entity, AABB area, Predicate<? super Entity> predicate) {
        return Collections.emptyList();
    }

    @Override
    public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> typeTest, AABB area, Predicate<? super T> predicate) {
        return Collections.emptyList();
    }

    @Override
    public List<? extends Player> players() {
        return Collections.emptyList();
    }

    @Nullable
    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean nonnull) {
        ChunkAccess chunk = localChunk(x, z);
        if (chunk == null && nonnull) {
            throw new IllegalStateException("SnapshotAnimalRegion out of 3x3 bounds: (" + x + "," + z + ") center=" + centerPos);
        }
        return chunk;
    }

    @Override
    public boolean hasChunk(int chunkX, int chunkZ) {
        return localChunk(chunkX, chunkZ) != null;
    }

    @Override
    public int getHeight(Heightmap.Types heightmapType, int x, int z) {
        ChunkAccess chunk = localChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        if (chunk == null) return getMinBuildHeight();
        return chunk.getHeight(heightmapType, x & 15, z & 15) + 1;
    }

    @Override
    public int getSkyDarken() {
        return 0;
    }

    @Override
    public BiomeManager getBiomeManager() {
        return biomeManager;
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
        return sourceLevel.getUncachedNoiseBiome(x, y, z);
    }

    @Override
    public boolean isClientSide() {
        return false;
    }

    @Deprecated
    @Override
    public int getSeaLevel() {
        return sourceLevel.getSeaLevel();
    }

    @Override
    public DimensionType dimensionType() {
        return sourceLevel.dimensionType();
    }

    @Override
    public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
        return predicate.test(getBlockState(pos));
    }

    @Override
    public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
        return predicate.test(getFluidState(pos));
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
        return false; // Read-only: never mutate source ProtoChunk
    }

    @Override
    public boolean removeBlock(BlockPos pos, boolean isMoving) {
        return false;
    }

    @Override
    public boolean destroyBlock(BlockPos pos, boolean dropBlock, @Nullable Entity entity, int recursionLeft) {
        return false;
    }

    @Override
    public boolean addFreshEntity(Entity entity) {
        // Match ProtoChunk.addEntity(Entity): serialize root entities (which recursively include passengers).
        if (!entity.isPassenger()) {
            CompoundTag tag = new CompoundTag();
            if (entity.save(tag)) {
                captured.add(tag);
            }
        }
        return true;
    }
}
