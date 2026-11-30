package io.github.pirut.axismundi.dragon;

import io.github.pirut.axismundi.AxisBands;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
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
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTickAccess;

/**
 * Lightweight End-local {@link WorldGenLevel} adapter ({@code minY = 0, height = 256}) wrapping
 * {@code axismundi:world} so vanilla {@link net.minecraft.world.level.levelgen.feature.SpikeFeature}
 * executes verbatim in End-local coordinates while writing blocks and spawning crystals into the
 * End band ({@code Y = 640..895}, S12).
 *
 * <p>Never writes blocks outside End-local {@code [0, 255]} (world {@code [640, 895]}), guaranteeing
 * pillar rebuilds can never place obsidian or clear blocks below Y 640.
 */
public final class EndLocalLevelAccessor implements WorldGenLevel {
    private static final int LOCAL_MIN_Y = 0;
    private static final int LOCAL_HEIGHT = 256;
    private static final int LOCAL_SEA_LEVEL = 0;
    private static final int QUART_OFFSET = AxisBands.END_OFFSET >> 2;

    private final ServerLevel delegate;

    public EndLocalLevelAccessor(ServerLevel delegate) {
        this.delegate = delegate;
    }

    private static BlockPos toWorld(BlockPos localPos) {
        return localPos.above(AxisBands.END_OFFSET);
    }

    private static boolean inLocalBand(int localY) {
        return localY >= LOCAL_MIN_Y && localY < LOCAL_MIN_Y + LOCAL_HEIGHT;
    }

    @Override
    public int getMinBuildHeight() {
        return LOCAL_MIN_Y;
    }

    @Override
    public int getHeight() {
        return LOCAL_HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return LOCAL_SEA_LEVEL;
    }

    @Override
    public ServerLevel getLevel() {
        return delegate;
    }

    @Override
    public long getSeed() {
        return delegate.getSeed();
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return delegate.getBlockState(toWorld(pos));
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return delegate.getFluidState(toWorld(pos));
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return delegate.getBlockEntity(toWorld(pos));
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
        if (!inLocalBand(pos.getY())) {
            return false;
        }
        return delegate.setBlock(toWorld(pos), state, flags, recursionLeft);
    }

    @Override
    public boolean removeBlock(BlockPos pos, boolean isMoving) {
        if (!inLocalBand(pos.getY())) {
            return false;
        }
        return delegate.removeBlock(toWorld(pos), isMoving);
    }

    @Override
    public boolean destroyBlock(BlockPos pos, boolean dropBlock, @Nullable Entity entity, int recursionLeft) {
        if (!inLocalBand(pos.getY())) {
            return false;
        }
        return delegate.destroyBlock(toWorld(pos), dropBlock, entity, recursionLeft);
    }

    @Override
    public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
        return predicate.test(getBlockState(pos));
    }

    @Override
    public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
        return predicate.test(getFluidState(pos));
    }

    /**
     * Spawns {@code entity} shifted into the End band ({@code +640}).
     *
     * <p>For {@link EndCrystal}, spawns a fresh shifted instance without mutating the caller's local
     * crystal position, because {@code SpikeFeature.placeSpike} immediately reads
     * {@code endcrystal.blockPosition()} to place bedrock and fire through this End-local accessor;
     * mutating the local crystal in place would double-shift those blocks by {@code +1280}.
     */
    @Override
    public boolean addFreshEntity(Entity entity) {
        if (entity instanceof EndCrystal localCrystal) {
            EndCrystal shifted = EntityType.END_CRYSTAL.create(delegate);
            if (shifted == null) {
                return false;
            }
            shifted.setBeamTarget(localCrystal.getBeamTarget());
            shifted.setInvulnerable(localCrystal.isInvulnerable());
            shifted.setShowBottom(localCrystal.showsBottom());
            shifted.moveTo(
                    localCrystal.getX(),
                    localCrystal.getY() + AxisBands.END_OFFSET,
                    localCrystal.getZ(),
                    localCrystal.getYRot(),
                    localCrystal.getXRot());
            return delegate.addFreshEntity(shifted);
        }
        entity.setPos(entity.getX(), entity.getY() + AxisBands.END_OFFSET, entity.getZ());
        return delegate.addFreshEntity(entity);
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        return AxisDragon.endHeight(delegate, type, x, z) - AxisBands.END_OFFSET;
    }

    @Override
    public List<Entity> getEntities(@Nullable Entity except, AABB box, @Nullable Predicate<? super Entity> predicate) {
        return delegate.getEntities(except, box.move(0.0, AxisBands.END_OFFSET, 0.0), predicate);
    }

    @Override
    public <T extends Entity> List<T> getEntities(
            EntityTypeTest<Entity, T> test, AABB box, Predicate<? super T> predicate) {
        return delegate.getEntities(test, box.move(0.0, AxisBands.END_OFFSET, 0.0), predicate);
    }

    @Override
    public List<? extends Player> players() {
        return delegate.players();
    }

    @Nullable
    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean required) {
        return delegate.getChunk(x, z, status, required);
    }

    @Override
    public boolean hasChunk(int x, int z) {
        return delegate.hasChunk(x, z);
    }

    @Override
    public int getSkyDarken() {
        return delegate.getSkyDarken();
    }

    @Override
    public BiomeManager getBiomeManager() {
        return delegate.getBiomeManager();
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int qx, int qy, int qz) {
        return delegate.getUncachedNoiseBiome(qx, qy + QUART_OFFSET, qz);
    }

    @Override
    public boolean isClientSide() {
        return false;
    }

    @Override
    public DimensionType dimensionType() {
        return delegate.dimensionType();
    }

    @Override
    public RegistryAccess registryAccess() {
        return delegate.registryAccess();
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return delegate.enabledFeatures();
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return delegate.getShade(direction, shade);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return delegate.getLightEngine();
    }

    @Override
    public WorldBorder getWorldBorder() {
        return delegate.getWorldBorder();
    }

    @Override
    public long nextSubTickCount() {
        return delegate.nextSubTickCount();
    }

    @Override
    public LevelTickAccess<Block> getBlockTicks() {
        return delegate.getBlockTicks();
    }

    @Override
    public LevelTickAccess<Fluid> getFluidTicks() {
        return delegate.getFluidTicks();
    }

    @Override
    public LevelData getLevelData() {
        return delegate.getLevelData();
    }

    @Override
    public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) {
        return delegate.getCurrentDifficultyAt(toWorld(pos));
    }

    @Nullable
    @Override
    public MinecraftServer getServer() {
        return delegate.getServer();
    }

    @Override
    public ChunkSource getChunkSource() {
        return delegate.getChunkSource();
    }

    @Override
    public RandomSource getRandom() {
        return delegate.getRandom();
    }

    @Override
    public void playSound(
            @Nullable Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {
        delegate.playSound(player, toWorld(pos), sound, source, volume, pitch);
    }

    @Override
    public void addParticle(
            ParticleOptions particleData, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed) {
        delegate.addParticle(particleData, x, y + AxisBands.END_OFFSET, z, xSpeed, ySpeed, zSpeed);
    }

    @Override
    public void levelEvent(@Nullable Player player, int type, BlockPos pos, int data) {
        delegate.levelEvent(player, type, toWorld(pos), data);
    }

    @Override
    public void gameEvent(Holder<GameEvent> gameEvent, Vec3 pos, GameEvent.Context context) {
        delegate.gameEvent(gameEvent, pos.add(0.0, AxisBands.END_OFFSET, 0.0), context);
    }
}
