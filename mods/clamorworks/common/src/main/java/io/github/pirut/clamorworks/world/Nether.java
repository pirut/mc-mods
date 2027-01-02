package io.github.pirut.clamorworks.world;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Whether a place follows the rules of the Nether: by its biome (tag {@code minecraft:is_nether}), never by the dimension's name or a height.
 * So it holds in the game's own Nether, and in worlds where the Nether lies under the Overworld in one and the same level.
 *
 * <p>Cheap: what was found is kept for each 16 x 16 x 16 piece of land. {@link #at} is for a level's own thread; world generation asks with
 * {@link #is} for the biome it has at hand.
 */
public final class Nether {
    /** Pieces kept for a level before it starts afresh: also how a biome that was changed by command is noticed in the end. */
    private static final int MOST = 40_000;
    private static final Map<Level, Long2BooleanOpenHashMap> KNOWN = Collections.synchronizedMap(new WeakHashMap<>());
    /** Places that only count as nether: the demo world's. */
    private static final Map<Level, List<BoundingBox>> PRETENDED = Collections.synchronizedMap(new WeakHashMap<>());

    public static boolean at(Level level, BlockPos pos) {
        List<BoundingBox> pretended = PRETENDED.get(level);
        if (pretended != null) for (BoundingBox b : pretended) if (b.isInside(pos)) return true;
        Long2BooleanOpenHashMap known = KNOWN.computeIfAbsent(level, l -> new Long2BooleanOpenHashMap());
        long key = SectionPos.asLong(pos);
        if (known.containsKey(key)) return known.get(key);
        // The middle of the piece, and only from land that is there or from the generator's own sums: never waits for a chunk
        int x = QuartPos.fromSection(SectionPos.x(key)) + 2, y = QuartPos.fromSection(SectionPos.y(key)) + 2, z = QuartPos.fromSection(SectionPos.z(key)) + 2;
        if (Lands.cubic(level)) {
            // There a chunk knows nothing of biomes, and a piece may be missing by itself: then its height has to do, until it comes
            if (!level.isLoaded(pos)) return Lands.at(level, pos) == Lands.BELOW;
            boolean nether = is(level.getNoiseBiome(x, y, z));
            if (known.size() >= MOST) known.clear();
            known.put(key, nether);
            return nether;
        }
        boolean there = Chunks.there(level, pos);
        // On the client, land that isn't there has no biome yet: don't keep what is only a guess
        if (!there && level.isClientSide) return false;
        // The level's own answer and not the chunk's: where land is kept in cubes, chunks are empty
        boolean nether = is(there ? level.getNoiseBiome(x, y, z) : level.getUncachedNoiseBiome(x, y, z));
        if (known.size() >= MOST) known.clear();
        known.put(key, nether);
        return nether;
    }

    /** For a biome at hand. Any thread. */
    public static boolean is(Holder<Biome> biome) {
        return biome.is(BiomeTags.IS_NETHER);
    }

    /** From now on, until the server stops, a part of a level counts as nether whatever its biome. For tests and the demo world, on the server only. */
    public static void pretend(ServerLevel level, BoundingBox where) {
        PRETENDED.computeIfAbsent(level, l -> new CopyOnWriteArrayList<>()).add(where);
    }

    /** The server stopped. */
    public static void clear() {
        PRETENDED.clear();
        KNOWN.clear();
    }

    private Nether() {}
}
