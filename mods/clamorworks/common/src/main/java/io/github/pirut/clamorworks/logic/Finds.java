package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

/** Where the ground holds something: lodes and oil, as far as the Works Map knows the land. For the tuning fork and {@code /clamorworks lodes}. */
public final class Finds {
    /** What can be found, by the last part of the lodes' ids; "seep" is oil. In the order of the map's tiles. */
    public static final List<String> KINDS = List.copyOf(WorksMap.ORES);
    /** Map regions looked through to each side: 512 to 1024 blocks. */
    private static final int REGIONS = 1;

    /** @param seen false: nobody has been there, but it is known to lie there */
    public record Find(BlockPos at, boolean seen) {}

    /**
     * The nearest of each of {@link #KINDS}, null for those not known. The place is one of its blocks if that land is loaded, else the middle of
     * its chunk. The lodes near the start of the world are known from the beginning.
     */
    public static Find[] nearest(ServerLevel level, BlockPos from) {
        Find[] out = new Find[KINDS.size()];
        double[] best = new double[out.length];
        Arrays.fill(best, Double.MAX_VALUE);
        int rx = from.getX() >> 9, rz = from.getZ() >> 9, land = Lands.at(level, from);
        for (int x = rx - REGIONS; x <= rx + REGIONS; x++) {
            for (int z = rz - REGIONS; z <= rz + REGIONS; z++) {
                MapRegion region = MapRegion.find(level, land, x, z);
                if (region == null) continue;
                for (int i = 0; i < region.tiles.length; i++) {
                    MapRegion.Tile t = region.tiles[i];
                    if (t == null || t.ore <= 0 || t.ore > out.length) continue;
                    BlockPos at = new BlockPos((x << 9) + (i & 31) * 16 + 8, from.getY(), (z << 9) + (i >> 5) * 16 + 8);
                    double d = flat(at, from);
                    if (d >= best[t.ore - 1]) continue;
                    best[t.ore - 1] = d;
                    out[t.ore - 1] = new Find(at, true);
                }
            }
        }
        for (int i = 0; i < out.length; i++) {
            Find f = out[i] == null ? null : exact(level, out[i], i, from);
            if (f != null) out[i] = f;
        }
        if (land != Lands.OPEN) return out;
        SkarnWorld.forEachHomeLode(level, from, (block, at) -> {
            int i = kind(block);
            // What was seen is a place in a chunk, and may well be the same one
            if (i < 0 || out[i] != null && Math.sqrt(best[i]) <= Math.sqrt(flat(at, from)) + 24) return;
            MapRegion region = MapRegion.find(level, at.getX() >> 9, at.getZ() >> 9);
            MapRegion.Tile t = region == null ? null : region.tiles[(at.getZ() >> 4 & 31) * MapRegion.SIZE + (at.getX() >> 4 & 31)];
            // Dug out by now, or land from before there was such a thing
            if (t != null && t.ore == 0) return;
            Find f = exact(level, new Find(at, false), i, from);
            if (f != null) out[i] = f;
        });
        return out;
    }

    /** The nearest block of it in and around the chunk. Null if all of that is loaded and there is none. */
    @Nullable
    private static Find exact(ServerLevel level, Find f, int kind, BlockPos from) {
        BlockPos best = null;
        boolean whole = true;
        for (int cx = (f.at.getX() >> 4) - 1; cx <= (f.at.getX() >> 4) + 1; cx++) {
            for (int cz = (f.at.getZ() >> 4) - 1; cz <= (f.at.getZ() >> 4) + 1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null || Lands.cubic(level) && !level.isLoaded(new BlockPos(cx * 16 + 8, surface(level, cx * 16 + 8, cz * 16 + 8, from), cz * 16 + 8))) {
                    whole = false;
                    continue;
                }
                if (!Lands.cubic(level) && level.dimensionType().hasCeiling()) {
                    // In caves it may lie on any floor
                    LevelChunkSection[] parts = chunk.getSections();
                    for (int p = 0; p < parts.length; p++) {
                        if (parts[p].hasOnlyAir() || !parts[p].maybeHas(s -> kind(s) == kind)) continue;
                        for (int i = 0; i < 4096; i++) {
                            if (kind(parts[p].getBlockState(i & 15, i >> 8, i >> 4 & 15)) != kind) continue;
                            BlockPos at = new BlockPos(cx * 16 + (i & 15), (chunk.getMinSection() + p) * 16 + (i >> 8), cz * 16 + (i >> 4 & 15));
                            if (best == null || at.distSqr(from) < best.distSqr(from)) best = at;
                        }
                    }
                    continue;
                }
                for (int i = 0; i < 256; i++) {
                    int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4);
                    BlockPos at = new BlockPos(x, Lands.cubic(level) ? surface(level, x, z, from) : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, i & 15, i >> 4), z);
                    BlockState s = Lands.cubic(level) ? Chunks.state(level, at) : chunk.getBlockState(at);
                    if (s != null && kind(s) == kind && (best == null || flat(at, from) < flat(best, from))) best = at;
                }
            }
        }
        return best != null ? new Find(best, true) : whole ? null : f;
    }

    private static int surface(ServerLevel level, int x, int z, BlockPos from) {
        return Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, from.getY()) - 1;
    }

    /** The place of what a block is in {@link #KINDS}, or -1. */
    static int kind(BlockState state) {
        return kind(state.getBlock());
    }

    private static int kind(Block block) {
        if (block instanceof SeepBlock) return KINDS.indexOf("seep");
        if (!(block instanceof LodeBlock)) return -1;
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return KINDS.indexOf(id.startsWith("lode_") ? id.substring(5) : id);
    }

    private static double flat(BlockPos a, BlockPos b) {
        double x = a.getX() - b.getX(), z = a.getZ() - b.getZ();
        return x * x + z * z;
    }

    /** A name for people. */
    public static Component name(int kind) {
        return switch (KINDS.get(kind)) {
            case "iron" -> Txt.of("map.iron", "Iron lode");
            case "copper" -> Txt.of("map.copper", "Copper lode");
            case "coal" -> Txt.of("map.coal", "Coal lode");
            case "stone" -> Txt.of("map.stone", "Stone lode");
            case "ember" -> Txt.of("map.ember", "Ember lode");
            case "quartz" -> Txt.of("map.quartz", "Quartz lode");
            case "glow" -> Txt.of("map.glow", "Glowstone lode");
            case "ancient" -> Txt.of("map.ancient", "Ancient lode");
            default -> Txt.of("map.seep", "Oil seep");
        };
    }

    private Finds() {}
}
