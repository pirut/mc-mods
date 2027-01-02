package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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

    /** How many fields of the Nether are looked at, and how far off; each means making some forty chunks. */
    private static final int FIELDS = 2, AROUND = 600;

    /**
     * The same for the Nether: goes to the nearest nests that the world should have there and counts their geodes and the lode in the middle, and finds a
     * cave floor near the place to start from ("camp"). Takes some seconds, as all of that land has to be made.
     */
    public static Map<String, String> below(ServerLevel level, BlockPos at) {
        Map<String, String> out = new LinkedHashMap<>();
        List<NestFields.Plan> plans = new ArrayList<>(Under.around(level, at.getX(), at.getZ(), AROUND, true));
        plans.sort(Comparator.comparingDouble(p -> Math.hypot(p.x() - at.getX(), p.z() - at.getZ())));
        out.put("cinder_nests", String.valueOf(plans.size()));
        for (int i = 0; i < Math.min(FIELDS, plans.size()); i++) {
            NestFields.Plan p = plans.get(i);
            for (int cx = p.x() - NestFields.WIDE - 8 >> 4; cx <= p.x() + NestFields.WIDE + 8 >> 4; cx++) {
                for (int cz = p.z() - NestFields.WIDE - 8 >> 4; cz <= p.z() + NestFields.WIDE + 8 >> 4; cz++) if (!Lands.cubic(level)) level.getChunk(cx, cz);
            }
            int geodes = 0, lode = 0, planned = 0, r = p.lodeRadius();
            String what = "none";
            List<Under.Den> dens = Under.dens(level, p);
            for (Under.Den d : dens) if (find(level, d.x(), d.y(), d.z(), 6, SkarnContent.GEODE.get()) != null) geodes++;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + z * z > r * r * 0.64) continue;
                    planned++;
                    Block b = find(level, p.x() + x, p.y(), p.z() + z, 5, null);
                    if (b == null) continue;
                    lode++;
                    what = id(b);
                }
            }
            out.put("nest_" + i, "at:" + p.x() + "," + p.y() + "," + p.z() + ";geodes:" + geodes + "/" + dens.size() + ";" + what + ":" + lode + "/" + planned);
        }
        level.getChunk(at);
        for (int i = 0; i < 400; i++) {
            double a = i * 2.4, d = Math.sqrt(i) * 2;
            int x = at.getX() + (int) (Math.cos(a) * d), z = at.getZ() + (int) (Math.sin(a) * d);
            level.getChunk(x >> 4, z >> 4);
            int y = Ground.cave(level, x, z, at.getY(), 50, 6);
            if (y == Ground.NONE) continue;
            out.put("camp", x + "," + (y + 1) + "," + z);
            break;
        }
        return out;
    }

    /** For tests: a works that takes a while to eat, belts on a floor of their own, so that an attack isn't over before the last of it is there. */
    public static void yard(ServerLevel level, BlockPos at) {
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                for (int y = 4; y >= 0; y--) level.setBlockAndUpdate(at.offset(x, y, z), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at.offset(x, -1, z), Blocks.BLACKSTONE.defaultBlockState());
                if (Math.abs(x) < 6 && Math.abs(z) < 6) level.setBlockAndUpdate(at.offset(x, 0, z), BuiltInRegistries.BLOCK.get(Clamorworks.id("stone_belt")).defaultBlockState());
            }
        }
    }

    /** {@code what}, or any lode if that is null, in a column near a height; else null. */
    @Nullable
    private static Block find(ServerLevel level, int x, int y, int z, int reach, @Nullable Block what) {
        for (int dy = -reach; dy <= reach; dy++) {
            Block b = level.getBlockState(new BlockPos(x, y + dy, z)).getBlock();
            if (what == null ? b instanceof LodeBlock : b == what) return b;
        }
        return null;
    }

    private static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).getPath();
    }

    private LodeScan() {}
}
