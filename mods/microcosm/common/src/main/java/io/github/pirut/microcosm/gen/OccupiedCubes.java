package io.github.pirut.microcosm.gen;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.microcosm.MicroSpace;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.stream.Stream;
import net.minecraft.world.phys.AABB;

/** Server thread. Leave the player's footing and room to move intact until the last occupant moves clear. */
final class OccupiedCubes {
    private final LongSet occupied = new LongOpenHashSet();
    /** Real cube key to normal block position. No terrain or player references survive the tick. */
    private final Long2LongOpenHashMap deferred = new Long2LongOpenHashMap();

    boolean waiting() { return !deferred.isEmpty(); }

    void update(Stream<AABB> players, LongSet stale) {
        occupied.clear();
        players.forEach(this::protect);
        var entries = deferred.long2LongEntrySet().fastIterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (occupied.contains(entry.getLongKey())) continue;
            // Use the ordinary queue again, so a later change, a new chest or an unload wins.
            stale.add(entry.getLongValue());
            entries.remove();
        }
    }

    private void protect(AABB body) {
        if (!MicroSpace.inZone((body.minX + body.maxX) / 2, (body.minZ + body.maxZ) / 2)) return;
        // Two blocks to step or stand up, three below to keep the ground through a jump. In the hidden
        // zone a player has ordinary dimensions. This covers at most eight 16³ cubes for a vanilla player.
        int x0 = cube(body.minX - 2), x1 = cube(body.maxX + 2);
        int y0 = cube(body.minY - 3), y1 = cube(body.maxY + 2);
        int z0 = cube(body.minZ - 2), z1 = cube(body.maxZ + 2);
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            occupied.add(CubeKey.pack(x, y, z));
        }
    }

    private static int cube(double block) { return (int) Math.floor(block) >> 4; }

    /** Compact the scratch array and retain a private copy of exactly the keys offered to Chunks3. */
    long[] available(long region, long[] loaded, int count) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            long key = loaded[i];
            if (occupied.contains(key)) deferred.put(key, region);
            else loaded[n++] = key;
        }
        return Arrays.copyOf(loaded, n);
    }

    boolean intersects(long[] submitted) {
        if (!occupied.isEmpty()) for (long key : submitted) if (occupied.contains(key)) return true;
        return false;
    }
}
