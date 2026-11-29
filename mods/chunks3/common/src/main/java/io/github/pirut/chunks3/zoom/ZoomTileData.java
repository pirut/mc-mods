package io.github.pirut.chunks3.zoom;

import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/**
 * A zoom patch tile as its source gave it: the cubes of the tile's column and its eight neighbours (the lateral halo)
 * from cube Y {@code minY} to {@code maxY}, optional reduced outside-range halo sections at {@code maxY + 1}
 * ({@code topHalo}) and {@code minY - 1} ({@code bottomHalo}) carrying opacity and block light only (never real block
 * ids), the nine columns' sky tops, and how long it took.
 * Read-only copies: they were never in the world's cubes and are never saved. Only {@link Status#READY} carries blocks.
 */
public record ZoomTileData(int cx, int cz, int minY, int maxY, Status status,
                           @Nullable PalettedContainer<BlockState>[] states, @Nullable PalettedContainerRO<Holder<Biome>>[] biomes,
                           @Nullable int[][] tops, long sourceNanos, int hidden,
                           @Nullable PalettedContainer<BlockState>[] topHalo,
                           @Nullable PalettedContainer<BlockState>[] bottomHalo) {

    public ZoomTileData(int cx, int cz, int minY, int maxY, Status status,
                        @Nullable PalettedContainer<BlockState>[] states, @Nullable PalettedContainerRO<Holder<Biome>>[] biomes,
                        @Nullable int[][] tops, long sourceNanos, int hidden) {
        this(cx, cz, minY, maxY, status, states, biomes, tops, sourceNanos, hidden, null, null);
    }

    public ZoomTileData(int cx, int cz, int minY, int maxY, Status status,
                        @Nullable PalettedContainer<BlockState>[] states, @Nullable PalettedContainerRO<Holder<Biome>>[] biomes,
                        @Nullable int[][] tops, long sourceNanos, int hidden,
                        @Nullable PalettedContainer<BlockState>[] topHalo) {
        this(cx, cz, minY, maxY, status, states, biomes, tops, sourceNanos, hidden, topHalo, null);
    }

    /** What came of asking for a tile. */
    public enum Status {
        /** The blocks are here. */
        READY,
        /** Taller than the cap: the tile stays far terrain. */
        TALL,
        /** The generator's data is on its way: ask again later. */
        PENDING,
        /** It could not be had (the world closed, or the generator failed). */
        FAILED
    }

    /** Cubes tall. */
    public int height() { return maxY - minY + 1; }

    /** Where the cube {@code dx}, {@code dz} (each -1 to 1) from the tile's column and at cube Y {@code y} lies in {@link #states}. */
    public static int index(int minY, int y, int dx, int dz) { return ((y - minY) * 3 + (dz + 1)) * 3 + (dx + 1); }

    /** A tile with no blocks. */
    public static ZoomTileData empty(int cx, int cz, int minY, int maxY, Status status, long sourceNanos) {
        return new ZoomTileData(cx, cz, minY, maxY, status, null, null, null, sourceNanos, 0, null, null);
    }
}
