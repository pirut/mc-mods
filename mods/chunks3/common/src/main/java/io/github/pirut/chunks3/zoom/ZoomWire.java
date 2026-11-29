package io.github.pirut.chunks3.zoom;

import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.net.CubePayloads;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/**
 * Worker-safe wire encoding and decoding for zoom patch tiles. Served and lateral halo sections
 * serialize only block states and biomes (never block-entity NBT); outside-served-range halo sections
 * ({@code maxY + 1} and {@code minY - 1}) serialize via {@link ZoomReducedHalo} as opacity and block
 * light only — never real block ids.
 */
public final class ZoomWire {
    private static final byte[] EMPTY = new byte[0];
    /** Uniform opaque (15), zero-emission (0) reduced halo section: solid ground below {@code minY}. */
    private static final byte[] UNIFORM_OPAQUE = new byte[] {ZoomReducedHalo.pack(15, 0)};

    private ZoomWire() {}

    /** Encodes a worker-produced {@link ZoomTileData} into a wire {@link CubePayloads.ZoomTile}. */
    public static CubePayloads.ZoomTile encode(ZoomTileData data, long revision) {
        if (data.status() != ZoomTileData.Status.READY || data.states() == null || data.biomes() == null || data.tops() == null) {
            byte status = switch (data.status()) {
                case TALL -> CubePayloads.ZoomTile.STATUS_TALL;
                default -> CubePayloads.ZoomTile.STATUS_FAILED;
            };
            return CubePayloads.ZoomTile.statusOnly(data.cx(), data.cz(), data.minY(), data.maxY(), revision, status);
        }
        int count = data.height() * 9;
        List<byte[]> sections = new ArrayList<>(count);
        PalettedContainer<BlockState>[] states = data.states();
        PalettedContainerRO<Holder<Biome>>[] biomes = data.biomes();
        for (int i = 0; i < count; i++) {
            if (states[i] == null || biomes[i] == null) {
                sections.add(EMPTY);
            } else {
                LevelChunkSection section = new LevelChunkSection(states[i], biomes[i]);
                section.recalcBlockCounts();
                sections.add(CubeCodec.sectionBytes(section));
            }
        }
        List<byte[]> topHalo = new ArrayList<>(9);
        PalettedContainer<BlockState>[] topsSrc = data.topHalo();
        for (int c = 0; c < 9; c++) {
            topHalo.add(topsSrc == null || c >= topsSrc.length || topsSrc[c] == null ? EMPTY : ZoomReducedHalo.encode(topsSrc[c]));
        }
        List<byte[]> bottomHalo = new ArrayList<>(9);
        PalettedContainer<BlockState>[] bottomSrc = data.bottomHalo();
        for (int c = 0; c < 9; c++) {
            if (bottomSrc == null || c >= bottomSrc.length) bottomHalo.add(UNIFORM_OPAQUE);
            else if (bottomSrc[c] == null) bottomHalo.add(EMPTY);
            else bottomHalo.add(ZoomReducedHalo.encode(bottomSrc[c]));
        }
        int[][] tops = new int[9][];
        for (int c = 0; c < 9; c++) tops[c] = data.tops()[c].clone();
        return new CubePayloads.ZoomTile(data.cx(), data.cz(), data.minY(), data.maxY(), revision,
                CubePayloads.ZoomTile.STATUS_READY, sections, topHalo, bottomHalo, tops, data.hidden());
    }

    /** Decodes a wire {@link CubePayloads.ZoomTile} back into a {@link ZoomTileData} on a client worker thread. */
    @SuppressWarnings("unchecked")
    public static ZoomTileData decode(CubePayloads.ZoomTile payload, Registry<Biome> biomes) {
        long start = System.nanoTime();
        if (payload.status() != CubePayloads.ZoomTile.STATUS_READY) {
            ZoomTileData.Status status = payload.status() == CubePayloads.ZoomTile.STATUS_TALL
                    ? ZoomTileData.Status.TALL : ZoomTileData.Status.FAILED;
            return ZoomTileData.empty(payload.cx(), payload.cz(), payload.minY(), payload.maxY(), status, System.nanoTime() - start);
        }
        int height = payload.maxY() - payload.minY() + 1;
        int count = height * 9;
        PalettedContainer<BlockState>[] states = new PalettedContainer[count];
        PalettedContainerRO<Holder<Biome>>[] biomeOut = new PalettedContainerRO[count];
        List<byte[]> encoded = payload.sections();
        for (int i = 0; i < count && i < encoded.size(); i++) {
            byte[] raw = encoded.get(i);
            if (raw == null || raw.length == 0) continue;
            LevelChunkSection section = CubeCodec.readSection(raw, biomes);
            states[i] = section.getStates();
            biomeOut[i] = section.getBiomes();
        }
        PalettedContainer<BlockState>[] topHalo = null;
        if (!payload.topHalo().isEmpty()) {
            topHalo = new PalettedContainer[9];
            for (int c = 0; c < 9 && c < payload.topHalo().size(); c++) {
                topHalo[c] = ZoomReducedHalo.toSection(payload.topHalo().get(c));
            }
        }
        PalettedContainer<BlockState>[] bottomHalo = null;
        if (!payload.bottomHalo().isEmpty()) {
            bottomHalo = new PalettedContainer[9];
            for (int c = 0; c < 9 && c < payload.bottomHalo().size(); c++) {
                bottomHalo[c] = ZoomReducedHalo.toSection(payload.bottomHalo().get(c));
            }
        }
        int[][] tops = new int[9][];
        for (int c = 0; c < 9; c++) tops[c] = payload.tops()[c].clone();
        return new ZoomTileData(payload.cx(), payload.cz(), payload.minY(), payload.maxY(),
                ZoomTileData.Status.READY, states, biomeOut, tops, System.nanoTime() - start,
                payload.hidden(), topHalo, bottomHalo);
    }
}
