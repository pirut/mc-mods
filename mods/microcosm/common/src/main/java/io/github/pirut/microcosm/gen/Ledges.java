package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import javax.annotation.Nullable;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The small ground on blocks that are not whole cubes. A slab, stairs, a carpet, a chest, a bed or a closed trapdoor
 * has flat tops of its own, lower than a whole block's or in steps: each of them is ground to someone small, as the top
 * of a whole block is. That ground stands on the shape's own tops, made of what the block is made of, so that
 * stairs are two terraces with a drop between them and a slab is a plateau half as high as the blocks beside it.
 *
 * <p>Thin things (a fence, a wall, a pane, a door, a chain) are no ground: they stand in open air as the giant posts
 * they are, and the ground of the block under them runs on round their feet. See {@link #ledge}.
 *
 * <p>Plain arithmetic on a {@link Cell}'s boxes, the same on a server and on a player's game. Any thread.
 */
public final class Ledges {
    private Ledges() {}

    /** A box holds ground on its top only if it is at least this many small blocks wide both ways: a quarter of a block. */
    static final int WIDE = 32;
    /** A block is ground of its own if this share of it, seen from above, is wide tops: of 256 samples. */
    private static final int MOST_OF = 256 * 2 / 5;
    private static final int SCALE = MicroSpace.SCALE;

    /**
     * Whether boxes are a block with tops to stand on (a slab, stairs, a chest), not a thin thing in open air (a fence
     * post, a pane): two fifths of it or more, seen from above, are wide tops.
     */
    public static boolean ledge(int[] boxes) {
        return covered(boxes, false) >= MOST_OF;
    }

    /**
     * Whether boxes cover the floor of their block: what stands on the block underneath, so that block has no open top
     * under them. A slab on the upper half of its block, or a trapdoor shut at the top, leaves the floor open.
     */
    public static boolean floors(int[] boxes) {
        return covered(boxes, true) >= MOST_OF;
    }

    /** How many of 256 places, spread evenly over a block seen from above, lie on a wide box (only one that stands on the floor, if asked). */
    private static int covered(int[] boxes, boolean onFloor) {
        int count = 0;
        for (int z = 4; z < SCALE; z += 8) for (int x = 4; x < SCALE; x += 8) {
            for (int i = 0; i < boxes.length; i += 6) {
                if (!wide(boxes, i) || onFloor && boxes[i + 1] > 0) continue;
                if (x >= boxes[i] && x < boxes[i + 3] && z >= boxes[i + 2] && z < boxes[i + 5]) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static boolean wide(int[] boxes, int i) {
        return boxes[i + 3] - boxes[i] >= WIDE && boxes[i + 5] - boxes[i + 2] >= WIDE && boxes[i + 4] > boxes[i + 1];
    }

    /**
     * The height of the top that ground stands on in one column of a shaped block, 1 to 128 small blocks over the
     * block's floor: the highest wide top there. 0 where the column has none.
     */
    public static int top(Cell cell, int lx, int lz) {
        int[] boxes = cell.boxes();
        int top = 0;
        for (int i = 0; i < boxes.length; i += 6) {
            if (boxes[i + 4] <= top || !wide(boxes, i)) continue;
            if (lx >= boxes[i] && lx < boxes[i + 3] && lz >= boxes[i + 2] && lz < boxes[i + 5]) top = boxes[i + 4];
        }
        return top;
    }

    /** Whether a shaped block's ground stands up out of its own block space into the one above. */
    public static boolean reachesOver(Cell cell) {
        return cell.kind() == Kind.SHAPED && cell.shapeTop() + Profile.DEEPEST > SCALE;
    }

    /**
     * The small block of a shaped block's own ground at a place, or null where it has none there. The ground stands on
     * each wide top as high as the ground of a plain whole block stands on its top, so a slab beside planks is the same
     * land half a block lower.
     *
     * @param cell   the shaped block
     * @param x      micro X of the place
     * @param z      micro Z of the place
     * @param height small blocks over the floor of the shaped block's space: 128 and more are in the space above it
     */
    public static @Nullable BlockState at(MicroTerrain terrain, Cell cell, int x, int z, int height) {
        if (cell.kind() != Kind.SHAPED) return null;
        int top = top(cell, MicroSpace.local(x), MicroSpace.local(z));
        if (top == 0 || height < top) return null;
        return height < top + Profile.DEEPEST - terrain.plainSunk(x, z) ? cell.bulk() : null;
    }
}
