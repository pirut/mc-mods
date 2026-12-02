package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import io.github.pirut.bloodfeud.game.camp.FamilyPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Border markers (TERRITORY.md, T3): a post on each border chunk of each pack's ground, the family's pillar block, a
 * fence and a standing banner in the pack's colour, at a natural spot near the chunk's outer edge. They go up and come
 * down a few at a time, only on loaded ground (players load the ground round them, so markers are up before anyone
 * can see that far). Every marker is recorded (and saved), so only the blocks a marker put down are ever taken away:
 * when its chunk changes hands, stops being a border, or its pack is gone.
 */
final class Markers {
    /** Markers put up or taken down a tick, all packs together. */
    static final int OPS_PER_TICK = 3;
    /** How far round a spot nothing but natural ground may be (so a marker never goes up by a player's build). */
    static final int CLEAR = 2;

    /** A marker: whose, where (the pillar's position), and what it is made of (to know its blocks again). */
    record Marker(UUID pack, long pos, Family family, int color) {
    }

    /** For the test bridge: markers put up and taken down, and the slowest single step (time and what it was). */
    long up, down, slowest;
    String slowestWhat = "-";

    private final Live live;
    private int cursor;
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();

    Markers(Live live) {
        this.live = live;
    }

    // ---------------------------------------------------------------- each tick

    void tick(MinecraftServer server, long gt) {
        if (gt % 10 != 4) return;
        Feud f = live.feud();
        Map<String, Map<Long, Marker>> placed = live.data().markers;
        Map<String, Map<Long, Pack>> want = wanted(f);
        int ops = OPS_PER_TICK;
        // take down what no longer belongs
        for (Map.Entry<String, Map<Long, Marker>> d : placed.entrySet()) {
            ServerLevel level = live.level(d.getKey());
            if (level == null) continue;
            Map<Long, Pack> w = want.getOrDefault(d.getKey(), Map.of());
            for (Iterator<Map.Entry<Long, Marker>> it = d.getValue().entrySet().iterator(); it.hasNext() && ops > 0; ) {
                Map.Entry<Long, Marker> e = it.next();
                Pack holder = w.get(e.getKey());
                if (holder != null && holder.id.equals(e.getValue().pack())) continue;
                BlockPos pos = BlockPos.of(e.getValue().pos());
                if (chunk(level, pos.getX(), pos.getZ()) == null) continue; // later, when its ground is loaded
                long t0 = System.nanoTime();
                takeDown(level, e.getValue());
                long took = System.nanoTime() - t0;
                if (took > slowest) {
                    slowest = took;
                    slowestWhat = "down@" + pos.toShortString();
                }
                it.remove();
                ops--;
                down++;
                live.changed();
            }
        }
        if (ops <= 0) return;
        // put up what is missing, taking the wanted chunks in turn
        List<Object[]> missing = new ArrayList<>();
        for (Map.Entry<String, Map<Long, Pack>> d : want.entrySet()) {
            Map<Long, Marker> have = placed.getOrDefault(d.getKey(), Map.of());
            for (Map.Entry<Long, Pack> e : d.getValue().entrySet()) {
                if (!have.containsKey(e.getKey())) missing.add(new Object[]{d.getKey(), e.getKey(), e.getValue()});
            }
        }
        if (missing.isEmpty()) return;
        for (int tried = 0; tried < Math.min(missing.size(), 24) && ops > 0; tried++) {
            Object[] m = missing.get(Math.floorMod(cursor++, missing.size()));
            String dim = (String) m[0];
            long cell = (Long) m[1];
            Pack p = (Pack) m[2];
            ServerLevel level = live.level(dim);
            if (level == null || level.getChunkSource().getChunkNow(Territory.cx(cell), Territory.cz(cell)) == null) continue;
            long t0 = System.nanoTime(), c0 = CPU.getCurrentThreadCpuTime();
            BlockPos spot = spot(level, cell, outward(p, cell));
            long took = System.nanoTime() - t0;
            if (took > slowest) {
                slowest = took;
                slowestWhat = "spot@" + Territory.cx(cell) + "," + Territory.cz(cell) + (spot == null ? ":none" : "")
                        + ":cpuMs=" + (CPU.getCurrentThreadCpuTime() - c0) / 1_000_000;
            }
            if (spot == null) continue;
            Marker mk = new Marker(p.id, spot.asLong(), p.family, p.color);
            long t1 = System.nanoTime();
            putUp(level, mk, outward(p, cell));
            took = System.nanoTime() - t1;
            if (took > slowest) {
                slowest = took;
                slowestWhat = "up@" + spot.toShortString();
            }
            placed.computeIfAbsent(dim, k -> new HashMap<>()).put(cell, mk);
            ops--;
            up++;
            live.changed();
        }
    }

    /** Each pack's border chunks: held chunks with a side on ground that isn't the pack's. */
    static Map<String, Map<Long, Pack>> wanted(Feud f) {
        Map<String, Map<Long, Pack>> out = new HashMap<>();
        if (!f.territorial()) return out;
        for (Pack p : f.packs.values()) {
            if (p.cells.size() < 2) continue; // a home alone isn't ground worth marking
            Map<Long, Pack> m = out.computeIfAbsent(p.dimension, k -> new HashMap<>());
            for (long k : p.cells) if (outward(p, k) != null) m.put(k, p);
        }
        return out;
    }

    /** The side of a held chunk that faces ground the pack doesn't hold, or null for an inner chunk. */
    static Direction outward(Pack p, long cell) {
        int x = Territory.cx(cell), z = Territory.cz(cell);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!p.cells.contains(Territory.key(x + d.getStepX(), z + d.getStepZ()))) return d;
        }
        return null;
    }

    // ---------------------------------------------------------------- where, and the blocks

    /**
     * A natural spot in a chunk, near the middle of its outer side: firm natural ground with room for three blocks above,
     * and nothing but natural ground round it. Tries a few spots along the side; null if none will do.
     */
    static BlockPos spot(ServerLevel level, long cell, Direction out) {
        if (out == null) return null;
        int x0 = Territory.cx(cell) * 16, z0 = Territory.cz(cell) * 16;
        // the middle of the outer side, two blocks in, then along the side and further in
        for (int inward : new int[]{2, 4, 6}) {
            for (int shift : new int[]{0, 3, -3, 6, -5}) {
                int x = x0 + 8 + out.getStepX() * (6 - inward) + (out.getAxis() == Direction.Axis.Z ? shift : 0);
                int z = z0 + 8 + out.getStepZ() * (6 - inward) + (out.getAxis() == Direction.Axis.X ? shift : 0);
                BlockPos at = check(level, x, z);
                if (at != null) return at;
            }
        }
        return null;
    }

    /**
     * A loaded chunk, or null. Read straight from it: going through the level can make the server thread wait for (and
     * run) other chunk work queued up, which once held a tick for seconds while hundreds of chunks loaded (D-45).
     */
    private static net.minecraft.world.level.chunk.LevelChunk chunk(ServerLevel level, int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    private static BlockPos check(ServerLevel level, int x, int z) {
        net.minecraft.world.level.chunk.LevelChunk here = chunk(level, x, z);
        if (here == null) return null;
        int y = here.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        BlockPos ground = new BlockPos(x, y - 1, z);
        BlockState below = here.getBlockState(ground);
        if (!firm(below) || !below.isFaceSturdy(here, ground, Direction.UP)) return null;
        for (int dy = 0; dy < 3; dy++) {
            BlockState s = here.getBlockState(new BlockPos(x, y + dy, z));
            if (!s.isAir() && !s.canBeReplaced()) return null;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -CLEAR; dx <= CLEAR; dx++) {
            for (int dz = -CLEAR; dz <= CLEAR; dz++) {
                net.minecraft.world.level.chunk.LevelChunk c = chunk(level, x + dx, z + dz);
                if (c == null) return null;
                for (int dy = -1; dy <= 3; dy++) {
                    at.set(x + dx, y + dy, z + dz);
                    if (c.getBlockEntity(at) != null || !natural(c.getBlockState(at))) return null;
                }
            }
        }
        return new BlockPos(x, y, z);
    }

    /** Ground a marker can stand on: earth, sand, stone, snow and the like, as the world made it. */
    static boolean firm(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER)
                || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CLAY)
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.MUD)
                || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(BlockTags.NYLIUM) || s.is(Blocks.SOUL_SOIL)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.MOSS_BLOCK);
    }

    /** What the world puts down by itself (so a marker is never put up by anything a player built). */
    static boolean natural(BlockState s) {
        return s.isAir() || firm(s) || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.FLOWERS)
                || s.is(BlockTags.REPLACEABLE) || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE) || s.is(BlockTags.SAPLINGS)
                || s.is(BlockTags.COAL_ORES) || s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES)
                || s.is(Blocks.WATER) || s.is(Blocks.LAVA) || s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE)
                || s.is(Blocks.BAMBOO) || s.is(Blocks.VINE) || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.POINTED_DRIPSTONE)
                || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM) || s.is(Blocks.SWEET_BERRY_BUSH)
                || s.is(Blocks.LILY_PAD) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.BASALT)
                || s.is(Blocks.BLACKSTONE) || s.is(Blocks.GLOWSTONE) || s.is(BlockTags.WART_BLOCKS)
                || s.is(Blocks.CRIMSON_ROOTS) || s.is(Blocks.WARPED_ROOTS) || s.is(Blocks.NETHER_SPROUTS);
    }

    /** The marker's three blocks, from the ground up. */
    static BlockState[] blocks(Family family, int color, Direction out) {
        FamilyPalette pal = FamilyPalette.of(family);
        int rotation = out == null ? 0 : switch (out) {
            case SOUTH -> 0;
            case WEST -> 4;
            case NORTH -> 8;
            default -> 12;
        };
        return new BlockState[]{pal.pillar.defaultBlockState(), pal.fence.defaultBlockState(),
                BannerBlock.byColor(DyeColor.byId(Math.floorMod(color, 16))).defaultBlockState().setValue(BannerBlock.ROTATION, rotation)};
    }

    static void putUp(ServerLevel level, Marker m, Direction out) {
        BlockState[] b = blocks(m.family(), m.color(), out);
        BlockPos base = BlockPos.of(m.pos());
        for (int i = 0; i < b.length; i++) level.setBlock(base.above(i), b[i], Block.UPDATE_ALL);
    }

    /** Takes a marker's blocks away, those still as it put them (a block a player changed is theirs now). */
    static void takeDown(ServerLevel level, Marker m) {
        BlockState[] b = blocks(m.family(), m.color(), null);
        BlockPos base = BlockPos.of(m.pos());
        for (int i = b.length - 1; i >= 0; i--) {
            BlockPos at = base.above(i);
            if (level.getBlockState(at).is(b[i].getBlock())) level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    int count() {
        int n = 0;
        for (Map<Long, Marker> m : live.data().markers.values()) n += m.size();
        return n;
    }

    // ---------------------------------------------------------------- saving

    static ListTag save(Map<String, Map<Long, Marker>> placed) {
        ListTag out = new ListTag();
        for (Map.Entry<String, Map<Long, Marker>> d : placed.entrySet()) {
            for (Map.Entry<Long, Marker> e : d.getValue().entrySet()) {
                CompoundTag t = new CompoundTag();
                t.putString("dim", d.getKey());
                t.putLong("cell", e.getKey());
                t.putLong("pos", e.getValue().pos());
                t.putUUID("pack", e.getValue().pack());
                t.putString("family", e.getValue().family().key());
                t.putInt("color", e.getValue().color());
                out.add(t);
            }
        }
        return out;
    }

    static void load(ListTag list, Map<String, Map<Long, Marker>> placed) {
        placed.clear();
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            Family family = Family.byKey(t.getString("family"));
            if (family == null || !t.hasUUID("pack")) continue;
            placed.computeIfAbsent(t.getString("dim"), k -> new HashMap<>())
                    .put(t.getLong("cell"), new Marker(t.getUUID("pack"), t.getLong("pos"), family, t.getInt("color")));
        }
    }
}
