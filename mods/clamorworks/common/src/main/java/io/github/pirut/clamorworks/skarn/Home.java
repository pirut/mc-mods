package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.HomeLodes;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Where a level begins, and the lodes that lie there. The start is the place vanilla picks from the climate before it looks for a spawn
 * point: it depends on the seed alone, is there before the first chunk, and stays what it is when somebody moves the spawn. The real spawn
 * point is at most a few chunks from it. Safe on any thread: world generation asks from many.
 */
final class Home {
    private static final Map<ServerLevel, Home> ALL = Collections.synchronizedMap(new WeakHashMap<>());

    final BlockPos start;
    final long seed;
    private final HomeLodes.Land land;
    private List<HomeLodes.Spot> spots;

    static Home of(ServerLevel level) {
        return ALL.computeIfAbsent(level, Home::new);
    }

    static BlockPos start(ServerLevel level) {
        return of(level).start;
    }

    private Home(ServerLevel level) {
        RandomState random = level.getChunkSource().randomState();
        ChunkPos chunk = new ChunkPos(random.sampler().findSpawnPosition());
        start = new BlockPos(chunk.getMinBlockX() + 8, 64, chunk.getMinBlockZ() + 8);
        seed = level.getSeed();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        int bottom = level.getMinBuildHeight(), height = level.getHeight(), sea = generator.getSeaLevel();
        // Not the level itself: this is kept as long as the level is
        LevelHeightAccessor bounds = LevelHeightAccessor.create(bottom, height);
        // A flat world has no lodes, and no others
        boolean here = level.dimension() == Level.OVERWORLD && !(generator instanceof FlatLevelSource);
        land = !here ? null : new HomeLodes.Land() {
            @Override
            public int height(int x, int z) {
                return generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, bounds, random);
            }

            @Override
            public int sea() {
                return sea;
            }
        };
    }

    /** The lodes near the start, by kind; none outside the Overworld. Worked out when the first chunk near the start is made. */
    synchronized List<HomeLodes.Spot> spots() {
        if (spots == null) spots = land == null ? List.of() : HomeLodes.plan(seed, start.getX(), start.getZ(), land);
        return spots;
    }

    /** Whether something this wide, laid at a place, would come near one of them. */
    boolean near(int x, int z, int radius) {
        if (Math.hypot(x - start.getX(), z - start.getZ()) > HomeLodes.FAR + HomeLodes.WIDE + radius + 4) return false;
        for (HomeLodes.Spot s : spots()) if (Math.hypot(x - s.x(), z - s.z()) < s.radius() + radius + 4) return true;
        return false;
    }

    static LodeBlock block(int kind) {
        return switch (kind) {
            case HomeLodes.IRON -> SkarnContent.LODE_IRON.get();
            case HomeLodes.COPPER -> SkarnContent.LODE_COPPER.get();
            case HomeLodes.COAL -> SkarnContent.LODE_COAL.get();
            default -> SkarnContent.LODE_STONE.get();
        };
    }
}
