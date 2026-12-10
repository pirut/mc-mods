package io.github.pirut.microcosm.gen;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.microcosm.MicroSpace;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * The normal world as the micro-world is made from it: each block as the main generator makes it, with the
 * {@linkplain Edits changes} players made since laid over. Reads nothing from the live world, so workers can ask for
 * any block at any time. Any thread.
 */
public final class Source implements Cells.Normal {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** Generated cubes kept: about a player's surroundings several times over. */
    private static final int KEPT = 4096;

    private final CubeGenerator main;
    private final Edits edits;
    private final ConcurrentHashMap<Long, LevelChunkSection> cubes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Integer> tops = new ConcurrentHashMap<>();
    /** The cube each thread read last: a micro cube reads the same few normal cubes over and over. */
    private final ThreadLocal<Object[]> last = ThreadLocal.withInitial(() -> new Object[2]);

    public Source(CubeGenerator main, Edits edits) {
        this.main = main;
        this.edits = edits;
    }

    public Edits edits() { return edits; }
    public CubeGenerator main() { return main; }

    /** The block at a normal position; air outside the heights that have a micro-world. */
    @Override public BlockState block(int x, int y, int z) {
        if (y < MicroSpace.PLACE_MIN_Y || y > MicroSpace.PLACE_MAX_Y + 1) return AIR;
        BlockState edited = edits.get(x, y, z);
        if (edited != null) return edited;
        return cube(x >> 4, y >> 4, z >> 4).getBlockState(x & 15, y & 15, z & 15);
    }

    private LevelChunkSection cube(int cubeX, int cubeY, int cubeZ) {
        Long key = CubeKey.pack(cubeX, cubeY, cubeZ);
        Object[] memo = last.get();
        if (key.equals(memo[0])) return (LevelChunkSection) memo[1];
        LevelChunkSection cube = cubes.get(key);
        if (cube == null) {
            cube = main.generate(cubeX, cubeY, cubeZ);
            if (cubes.size() >= KEPT) cubes.clear();
            cubes.put(key, cube);
        }
        memo[0] = key;
        memo[1] = cube;
        return cube;
    }

    /** The generated ground of a normal column, or the bottom of what players dug under it. */
    public int ground(int x, int z) {
        return Math.min(main.surfaceY(x, z), edits.lowest(x, z) == Integer.MAX_VALUE ? Integer.MAX_VALUE : edits.lowest(x, z) - 1);
    }

    private static Long column(int x, int z) { return ((long) x << 32) | (z & 0xFFFFFFFFL); }

    /** A block of the normal world changed: forget what was worked out about its column. */
    @Override public void changed(int x, int z) { tops.remove(column(x, z)); }

    /** The highest block of a normal column that is not air: its ground or water, what grows on it, and what players built. */
    public int top(int x, int z) {
        Long column = column(x, z);
        Integer known = tops.get(column);
        if (known != null) return known;
        int top = scanTop(x, z);
        if (tops.size() >= 1 << 18) tops.clear();
        tops.put(column, top);
        return top;
    }

    private int scanTop(int x, int z) {
        int top = Math.max(Math.max(main.surfaceY(x, z), main.waterY(x, z)), edits.highestSolid(x, z));
        top = Math.min(top, MicroSpace.NORMAL_MAX_Y);
        // Trees and other things the generator stands on the ground.
        int reach = Math.min(top + 24, MicroSpace.NORMAL_MAX_Y);
        for (int y = reach; y > top; y--) if (!block(x, y, z).isAir()) return y;
        // Where players dug the ground away, the top is as far down as they dug: the sky reaches to there.
        int lowest = edits.lowest(x, z);
        if (lowest != Integer.MAX_VALUE) while (top > MicroSpace.NORMAL_MIN_Y && top >= lowest && block(x, top, z).isAir()) top--;
        return top;
    }
}
