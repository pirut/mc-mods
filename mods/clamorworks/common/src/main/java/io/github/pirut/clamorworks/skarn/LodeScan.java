package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.world.Lands;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Whether the lodes near the start of a world are really there: goes to where each should lie, has the land made if it isn't yet, and counts
 * blocks. There are others like them all over, so finding some ore near the spawn proves nothing. For {@code /clamorworks lodes check}.
 */
public final class LodeScan {
    private static final int SEARCH = 32;
    /** How deep a sea is looked through in worlds that go down for ever. */
    private static final int DEEP = 400;

    /**
     * For each kind, by the id of its block, words without spaces: where its middle is, how far from the spawn, how many of its blocks are
     * there and how many there should be, and whether it is on dry land. "none" if there is no place for it.
     */
    public static Map<String, String> home(ServerLevel level) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int kind = 0; kind < HomeLodes.KINDS; kind++) out.put(id(Home.block(kind)), "none");
        Home home = Home.of(level);
        boolean cubic = Lands.cubic(level);
        if (!home.ready()) out.replaceAll((lode, none) -> "planning");
        BlockPos spawn = level.getSharedSpawnPos();
        for (HomeLodes.Spot s : home.spots()) {
            Block lode = Home.block(s.kind());
            int there = 0, planned = 0, y = Lands.bottom(level);
            boolean dry = true;
            for (int x = s.x() - s.radius(); x <= s.x() + s.radius(); x++) {
                for (int z = s.z() - s.radius(); z <= s.z() + s.radius(); z++) {
                    if (HomeLodes.rich(home.seed, s, x, z) < 0) continue;
                    planned++;
                    // Where land is kept in cubes only what is there is looked at
                    if (!cubic) level.getChunk(x >> 4, z >> 4);
                    BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, cubic ? Lands.surface(level, Heightmap.Types.WORLD_SURFACE, x, z, home.start.getY())
                            : level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
                    // Down through plants, trees and water
                    int lowest = s.dry() ? p.getY() - SEARCH : cubic ? p.getY() - DEEP : level.getMinBuildHeight();
                    while (p.getY() > lowest && !level.getBlockState(p).is(lode)) p.move(0, -1, 0);
                    if (!level.getBlockState(p).is(lode)) continue;
                    there++;
                    y = Math.max(y, p.getY());
                    if (!level.getFluidState(p.above()).isEmpty()) dry = false;
                }
            }
            long away = Math.round(Math.hypot(s.x() - spawn.getX(), s.z() - spawn.getZ()));
            out.put(id(lode), "at:" + s.x() + "," + y + "," + s.z() + ";away:" + away + ";blocks:" + there + "/" + planned + ";" + (dry ? "dry" : "wet"));
        }
        return out;
    }

    private static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).getPath();
    }

    private LodeScan() {}
}
