package io.github.pirut.chunks3.gen;

import com.mojang.datafixers.util.Pair;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Two generators in one world: {@code zone} makes everything at block X {@link #zoneMinX} and beyond, {@code main}
 * the rest. Every question about a place goes to the generator that makes that place; questions about the world as a
 * whole (its id, sea level, arrival point, structures' view) go to {@code main}. For a world with a far-off band of
 * its own terrain, such as a scaled copy of the main world (see {@link io.github.pirut.chunks3.Cubic#worldTypeZone}).
 *
 * <p>The boundary must fall on a multiple of 4,096 blocks, so no far column of any level straddles it.
 */
public final class ZonedGenerator implements CubeGenerator {
    /** The boundary's grid: the width of the coarsest far column. */
    public static final int GRID = 16 << io.github.pirut.chunks3.far.Far.MAX_LEVEL;

    private final CubeGenerator main, zone;
    private final int zoneMinX;

    public ZonedGenerator(CubeGenerator main, CubeGenerator zone, int zoneMinX) {
        if (Math.floorMod(zoneMinX, GRID) != 0) throw new IllegalArgumentException("A zone must start on a multiple of " + GRID + " blocks, not " + zoneMinX);
        this.main = main;
        this.zone = zone;
        this.zoneMinX = zoneMinX;
    }

    public CubeGenerator main() { return main; }
    public CubeGenerator zone() { return zone; }
    public int zoneMinX() { return zoneMinX; }

    /** Whether block X lies in the zone. */
    public boolean inZone(int x) { return x >= zoneMinX; }

    private CubeGenerator atBlock(int x) { return x >= zoneMinX ? zone : main; }
    private CubeGenerator atCube(int cubeX) { return atBlock(cubeX << 4); }
    private CubeGenerator atFar(int level, int columnX) { return (long) columnX << (level + 4) >= zoneMinX ? zone : main; }

    @Override public CompoundTag savedBlockStates(CompoundTag blocks) { return zone.savedBlockStates(main.savedBlockStates(blocks)); }
    @Override public String id() { return main.id(); }
    @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return atCube(cubeX).generate(cubeX, cubeY, cubeZ); }
    @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ, List<CompoundTag> blockEntities, List<CompoundTag> entities) {
        return atCube(cubeX).generate(cubeX, cubeY, cubeZ, blockEntities, entities);
    }
    @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ, List<CompoundTag> blockEntities, List<CompoundTag> entities, CubeExtras extras) {
        return atCube(cubeX).generate(cubeX, cubeY, cubeZ, blockEntities, entities, extras);
    }
    @Override public boolean handlesInitialPopulation() { return main.handlesInitialPopulation(); }
    @Override public void serverStopping() {
        try { main.serverStopping(); } finally { zone.serverStopping(); }
    }
    @Override public @Nullable BlockPos locate(Predicate<Structure> structure, int x, int z, int radius) { return atBlock(x).locate(structure, x, z, radius); }
    @Override public List<StructureStart> structureStarts(int chunkX, int chunkZ) { return atCube(chunkX).structureStarts(chunkX, chunkZ); }
    @Override public List<StructureStart> structureStarts(int chunkX, int chunkZ, Predicate<Structure> wanted) { return atCube(chunkX).structureStarts(chunkX, chunkZ, wanted); }
    @Override public List<StructureStart> structureStarts(int chunkX, int chunkZ, Predicate<Structure> wanted, boolean probe) {
        return atCube(chunkX).structureStarts(chunkX, chunkZ, wanted, probe);
    }
    @Override public @Nullable StructureStart structureStart(Structure structure, int chunkX, int chunkZ) { return atCube(chunkX).structureStart(structure, chunkX, chunkZ); }
    @Override public @Nullable StructureStart structureStart(Structure structure, int chunkX, int chunkZ, boolean probe) {
        return atCube(chunkX).structureStart(structure, chunkX, chunkZ, probe);
    }
    @Override public boolean structuresReady(int chunkX, int chunkZ) { return atCube(chunkX).structuresReady(chunkX, chunkZ); }
    @Override public @Nullable StructureStart placedStructure(Structure structure, int chunkX, int chunkZ) { return atCube(chunkX).placedStructure(structure, chunkX, chunkZ); }
    @Override public @Nullable ChunkGenerator structureView() { return main.structureView(); }
    @Override public @Nullable Pair<BlockPos, Holder<Biome>> findBiome(Predicate<Holder<Biome>> biomes, BlockPos from, int radius, int step) {
        return atBlock(from.getX()).findBiome(biomes, from, radius, step);
    }
    @Override public String structuresAt(int x, int y, int z) { return atBlock(x).structuresAt(x, y, z); }
    @Override public @Nullable Holder<Biome> biome(int x, int y, int z) { return atBlock(x).biome(x, y, z); }
    @Override public void attach(ServerLevel level) { main.attach(level); zone.attach(level); }
    @Override public void detach() {
        try { main.detach(); } finally { zone.detach(); }
    }
    @Override public void loaded(int cubeX, int cubeY, int cubeZ) { atCube(cubeX).loaded(cubeX, cubeY, cubeZ); }
    @Override public int revision(int cubeX, int cubeY, int cubeZ) { return atCube(cubeX).revision(cubeX, cubeY, cubeZ); }
    @Override public int surfaceY(int x, int z) { return atBlock(x).surfaceY(x, z); }
    @Override public int surfaceYIfKnown(int x, int z) { return atBlock(x).surfaceYIfKnown(x, z); }
    @Override public int lowestGround(int cubeX, int cubeZ) { return atCube(cubeX).lowestGround(cubeX, cubeZ); }
    @Override public int lowestSurface(int cubeX, int cubeZ) { return atCube(cubeX).lowestSurface(cubeX, cubeZ); }
    @Override public int highestSurface(int cubeX, int cubeZ) { return atCube(cubeX).highestSurface(cubeX, cubeZ); }
    @Override public int waterY(int x, int z) { return atBlock(x).waterY(x, z); }
    @Override public int skyTopY(int x, int z) { return atBlock(x).skyTopY(x, z); }
    @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) { atFar(level, columnX).farColumn(level, columnX, columnZ, out); }
    @Override public boolean farBlocks() { return main.farBlocks() && zone.farBlocks(); }
    @Override public boolean zoomSnapshotsOffThread() { return main.zoomSnapshotsOffThread() && zone.zoomSnapshotsOffThread(); }
    @Override public void farColumnCompact(int level, int columnX, int columnZ, FarColumn out) { atFar(level, columnX).farColumnCompact(level, columnX, columnZ, out); }
    @Override public String farFingerprint() { return main.farFingerprint() + "|zone " + zoneMinX + " " + zone.id() + " " + zone.farFingerprint(); }
    @Override public int seaLevel() { return main.seaLevel(); }
    @Override public boolean barren(int x, int z, int y) { return atBlock(x).barren(x, z, y); }
    @Override public int[] arrival() { return main.arrival(); }
    @Override public String place(int x, int z) { return atBlock(x).place(x, z); }
    @Override public String describe(BlockPos feet) { return atBlock(feet.getX()).describe(feet); }
    @Override public boolean missingData(Throwable failure) { return main.missingData(failure) || zone.missingData(failure); }
    @Override public double latitude(double x, double z) { return atBlock((int) Math.floor(x)).latitude(x, z); }
    @Override public double longitude(double x, double z) { return atBlock((int) Math.floor(x)).longitude(x, z); }
    @Override public @Nullable io.github.pirut.chunks3.compat.WeatherProfile.Climate climate(double x, double y, double z) { return atBlock((int) Math.floor(x)).climate(x, y, z); }
    @Override public double airTemperature(int x, int y, int z) { return atBlock(x).airTemperature(x, y, z); }
    @Override public int highestGenerated() { return Math.max(main.highestGenerated(), zone.highestGenerated()); }
    @Override public double mercatorMetresPerBlock() { return main.mercatorMetresPerBlock(); }
    @Override public String credits() { return main.credits(); }
    /** The main generator's answer: in the zone, a level the zone makes no stand-ins for gets its real column at once. */
    @Override public boolean farPreviews(int level) { return main.farPreviews(level); }
    @Override public void farPreview(int level, int columnX, int columnZ, FarColumn out) {
        CubeGenerator at = atFar(level, columnX);
        if (at.farPreviews(level)) at.farPreview(level, columnX, columnZ, out);
        else at.farColumn(level, columnX, columnZ, out);
    }
    @Override public void preparePreview(int x, int z) { atBlock(x).preparePreview(x, z); }
    @Override public void preparePreview(int x, int z, int finest) { atBlock(x).preparePreview(x, z, finest); }
    @Override public void prepare(int x, int z) { atBlock(x).prepare(x, z); }
    @Override public void prepareNear(int x, int z) { atBlock(x).prepareNear(x, z); }
    @Override public void prepareFar(int x, int z) { atBlock(x).prepareFar(x, z); }
    @Override public void prepareAround(PlayerMotion motion) { atBlock((int) Math.floor(motion.x())).prepareAround(motion); }
    @Override public int prepareAroundTicks() { return Math.max(1, Math.min(main.prepareAroundTicks(), zone.prepareAroundTicks())); }
}
