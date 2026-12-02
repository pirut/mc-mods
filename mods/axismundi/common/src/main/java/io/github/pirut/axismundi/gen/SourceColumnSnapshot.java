package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;

/**
 * Immutable, completely detached snapshot of one vanilla source chunk taken on the source level's
 * main thread once all nine chunks in its 3x3 neighborhood have completed {@code FEATURES} (N1/N4/S7).
 *
 * <p>Holds zero live references to the source {@code ProtoChunk}, its sections, its mutable NBT tags,
 * or its mutable {@code StructureStart} pieces.
 */
public final class SourceColumnSnapshot {
    public static final short[] EMPTY_SHORTS = new short[0];

    private final AxisBands.Band band;
    private final int chunkX;
    private final int chunkZ;
    /** Minimum native section Y stored in {@link #sections} (e.g., 0 for Nether/End, -4 for Overworld). */
    private final int minNativeSectionY;
    private final SectionCopy[] sections;
    private final List<CompoundTag> blockEntities;
    private final List<CompoundTag> entities;
    private final List<SavedTick<Block>> blockTicks;
    private final List<SavedTick<Fluid>> fluidTicks;
    private final short[][] postProcessing;
    /** Detached serialized NBT of every valid StructureStart originating in this chunk (S7 snapshot half). */
    private final Map<Structure, CompoundTag> structureStartTags;
    /** Detached structure reference chunk coordinates reaching this column. */
    private final Map<Structure, long[]> structureReferences;
    @Nullable private final int[] oceanFloorY;
    @Nullable private final int[] worldSurfaceY;

    public record SectionCopy(
            PalettedContainer<BlockState> states,
            PalettedContainer<Holder<Biome>> biomes) {
        /** Creates a fresh mutable {@link LevelChunkSection} copy for a target cube with its own resize handlers. */
        public LevelChunkSection copyToSection() {
            return new LevelChunkSection(deepCopyFresh(states, 16), deepCopyFresh(biomes, 4));
        }

        /**
         * Copies a {@link PalettedContainer} into a fresh instance that owns its palette resize handler.
         * In Minecraft 1.21.1, {@code PalettedContainer.copy()} keeps the source's {@code PaletteResize}
         * handler (a {@code SingleValuePalette} even returns itself), so writing a new block into a copied
         * uniform cube resizes the source snapshot instead and crashes in {@code ZeroBitStorage.getAndSet}
         * ("The value 1 is not in the specified inclusive range of 0 to 0").
         */
        static <T> PalettedContainer<T> deepCopyFresh(PalettedContainer<T> src, int side) {
            PalettedContainer<T> dst = src.recreate();
            T initial = dst.get(0, 0, 0);
            T first = src.get(0, 0, 0);
            if (Objects.equals(first, initial) && !src.maybeHas(v -> !Objects.equals(v, first))) {
                return dst;
            }
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    for (int x = 0; x < side; x++) {
                        T val = src.get(x, y, z);
                        if (!Objects.equals(val, initial)) {
                            dst.getAndSetUnchecked(x, y, z, val);
                        }
                    }
                }
            }
            return dst;
        }
    }

    public SourceColumnSnapshot(
            AxisBands.Band band,
            int chunkX,
            int chunkZ,
            int minNativeSectionY,
            SectionCopy[] sections,
            List<CompoundTag> blockEntities,
            List<CompoundTag> entities,
            List<SavedTick<Block>> blockTicks,
            List<SavedTick<Fluid>> fluidTicks,
            short[][] postProcessing,
            Map<Structure, CompoundTag> structureStartTags,
            Map<Structure, long[]> structureReferences,
            @Nullable int[] oceanFloorY,
            @Nullable int[] worldSurfaceY) {
        this.band = band;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.minNativeSectionY = minNativeSectionY;
        this.sections = sections;
        this.blockEntities = Collections.unmodifiableList(blockEntities);
        this.entities = Collections.unmodifiableList(entities);
        this.blockTicks = Collections.unmodifiableList(blockTicks);
        this.fluidTicks = Collections.unmodifiableList(fluidTicks);
        this.postProcessing = postProcessing;
        this.structureStartTags = Collections.unmodifiableMap(structureStartTags);
        this.structureReferences = Collections.unmodifiableMap(structureReferences);
        this.oceanFloorY = oceanFloorY;
        this.worldSurfaceY = worldSurfaceY;
    }

    public AxisBands.Band band() { return band; }
    public int chunkX() { return chunkX; }
    public int chunkZ() { return chunkZ; }
    public int minNativeSectionY() { return minNativeSectionY; }
    public int sectionCount() { return sections.length; }

    @Nullable
    public SectionCopy sectionForNativeY(int nativeSectionY) {
        int idx = nativeSectionY - minNativeSectionY;
        if (idx < 0 || idx >= sections.length) return null;
        return sections[idx];
    }

    public short[] postProcessingForNativeY(int nativeSectionY) {
        int idx = nativeSectionY - minNativeSectionY;
        if (idx < 0 || idx >= postProcessing.length) return EMPTY_SHORTS;
        return postProcessing[idx];
    }

    public List<CompoundTag> blockEntities() { return blockEntities; }
    public List<CompoundTag> entities() { return entities; }
    public List<SavedTick<Block>> blockTicks() { return blockTicks; }
    public List<SavedTick<Fluid>> fluidTicks() { return fluidTicks; }
    public Map<Structure, CompoundTag> structureStartTags() { return structureStartTags; }
    public Map<Structure, long[]> structureReferences() { return structureReferences; }

    public boolean hasHeightmaps() { return oceanFloorY != null && worldSurfaceY != null; }
    public int oceanFloorY(int localX, int localZ) { return oceanFloorY[((localZ & 15) << 4) | (localX & 15)]; }
    public int worldSurfaceY(int localX, int localZ) { return worldSurfaceY[((localZ & 15) << 4) | (localX & 15)]; }
}
