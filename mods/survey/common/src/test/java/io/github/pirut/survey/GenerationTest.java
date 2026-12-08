package io.github.pirut.survey;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class GenerationTest {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), STONE = Blocks.STONE.defaultBlockState();

    static Discrepancy site(String steps) {
        return Discrepancy.parse(JsonParser.parseString("""
                {"id": "G1", "lat": 21.124, "lon": -11.402, "kind": "site", "payload": {"steps": %s}}""".formatted(steps)));
    }

    /** A box of blocks: stone up to the ground, air above, until something is set. */
    static final class World {
        final int[] box;
        final BlockState[] blocks;
        final IntBinaryOperator ground;

        World(int[] box, IntBinaryOperator ground) {
            this.box = box;
            this.ground = ground;
            this.blocks = new BlockState[(box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)];
        }

        private int index(int x, int y, int z) {
            if (x < box[0] || x > box[3] || y < box[1] || y > box[4] || z < box[2] || z > box[5]) return -1;
            return ((x - box[0]) * (box[5] - box[2] + 1) + (z - box[2])) * (box[4] - box[1] + 1) + (y - box[1]);
        }

        BlockState get(int x, int y, int z) {
            int i = index(x, y, z);
            BlockState s = i < 0 ? null : blocks[i];
            return s != null ? s : y <= ground.applyAsInt(x, z) ? STONE : AIR;
        }

        void set(int x, int y, int z, BlockState s) {
            int i = index(x, y, z);
            if (i < 0) throw new IllegalStateException("set outside the test box: " + x + " " + y + " " + z);
            blocks[i] = s;
        }
    }

    /** How a site comes out when every step is laid whole, in order, over loaded ground. */
    static World built(Discrepancy d, BlockPos base, IntBinaryOperator ground, int[] box) {
        World w = new World(box, ground);
        for (Site.Step step : d.steps()) {
            if (!(step instanceof Site.Shape s)) continue;
            BlockPos lo = base.offset(s.min()), hi = base.offset(s.max());
            var blocks = s.blocks();
            for (int x = lo.getX(); x <= hi.getX(); x++)
                for (int z = lo.getZ(); z <= hi.getZ(); z++)
                    for (int y = lo.getY(); y <= hi.getY(); y++) {
                        if (!s.contains(x - base.getX(), y - base.getY(), z - base.getZ())) continue;
                        if (s.decay() > 0 && Site.noise(x, y, z, 1) < s.decay()) continue;
                        if (s.mode() == Site.Mode.REPLACE_SOLID && w.get(x, y, z).isAir()) continue;
                        BlockState b = blocks.size() == 1 ? blocks.get(0) : blocks.get((int) (Site.noise(x, y, z, 2) * blocks.size()));
                        w.set(x, y, z, b);
                    }
            if (!s.fillBelow() || s.mode() == Site.Mode.REPLACE_SOLID) continue;
            int y = lo.getY();
            for (int x = lo.getX(); x <= hi.getX(); x++)
                for (int z = lo.getZ(); z <= hi.getZ(); z++) {
                    if (!s.contains(x - base.getX(), y - base.getY(), z - base.getZ())) continue;
                    if (s.decay() > 0 && Site.noise(x, y, z, 1) < s.decay()) continue;
                    BlockState b = blocks.size() == 1 ? blocks.get(0) : blocks.get((int) (Site.noise(x, y, z, 2) * blocks.size()));
                    for (int fy = y - 1; fy > ground.applyAsInt(x, z) && y - fy <= Site.MAX_REACH; fy--) {
                        if (w.get(x, fy, z).blocksMotion()) break;
                        w.set(x, fy, z, b);
                    }
                }
        }
        return w;
    }

    /** The same site laid cube by cube as the ground generates, in a scrambled cube order. */
    static World generated(Discrepancy d, BlockPos base, IntBinaryOperator ground, int[] box) {
        World w = new World(box, ground);
        for (int cx = box[0] >> 4; cx <= box[3] >> 4; cx++)
            for (int cy = box[4] >> 4; cy >= box[1] >> 4; cy--)
                for (int cz = box[2] >> 4; cz <= box[5] >> 4; cz++) {
                    int x0 = cx << 4, y0 = cy << 4, z0 = cz << 4;
                    Generation.decorate(d, base, cx, cy, cz, new Generation.Cube() {
                        @Override
                        public BlockState get(int x, int y, int z) {
                            return w.get(x0 + x, y0 + y, z0 + z);
                        }

                        @Override
                        public void set(int x, int y, int z, BlockState s) {
                            w.set(x0 + x, y0 + y, z0 + z, s);
                        }
                    }, ground);
                }
        return w;
    }

    static void assertSame(Discrepancy d, BlockPos base, IntBinaryOperator ground, int[] box) {
        World a = built(d, base, ground, box), b = generated(d, base, ground, box);
        int diff = 0;
        String first = null;
        for (int x = box[0]; x <= box[3]; x++)
            for (int z = box[2]; z <= box[5]; z++)
                for (int y = box[1]; y <= box[4]; y++)
                    if (a.get(x, y, z) != b.get(x, y, z)) {
                        if (first == null) first = x + " " + y + " " + z + ": built " + a.get(x, y, z) + ", generated " + b.get(x, y, z);
                        diff++;
                    }
        if (diff > 0) fail(diff + " blocks differ, first at " + first);
    }

    @Test
    void generatedCubesMatchABuiltSite() {
        Discrepancy d = site("""
                [{"shape": "cylinder", "radius": 20, "height": 30, "offset": [0, -30, 0], "mode": "carve"},
                 {"shape": "ring", "radius": 24, "inner": 20, "height": 40, "offset": [0, -30, 0], "block": ["minecraft:sandstone", {"block": "minecraft:smooth_sandstone", "weight": 3}], "decay": 0.1},
                 {"shape": "box", "size": [9, 5, 9], "offset": [-4, -30, -4], "block": "minecraft:stone_bricks"},
                 {"shape": "box", "size": [5, 3, 5], "offset": [-2, -29, -2], "mode": "carve"},
                 {"shape": "ring", "radius": 40, "inner": 37, "height": 2, "offset": [0, 12, 0], "block": "minecraft:chiseled_sandstone", "fill_below": true},
                 {"shape": "dome", "radius": 18, "inner": 17, "offset": [0, 10, 0], "block": "minecraft:cut_sandstone"},
                 {"lectern": [0, -29, 0], "book": {"title": "T", "pages": ["p"]}}]""");
        BlockPos base = new BlockPos(1003, 64, -2011);
        IntBinaryOperator ground = (x, z) -> 63 + Math.floorMod(x * 7 + z * 3, 5) - 2; // uneven ground
        int[] box = {base.getX() - 45, base.getY() - 50, base.getZ() - 45, base.getX() + 45, base.getY() + 30, base.getZ() + 45};
        assertSame(d, base, ground, box);
    }

    @Test
    void waitingOrDatedSitesAreNotGenerated() {
        Discrepancy dated = Discrepancy.parse(JsonParser.parseString("""
                {"id": "G2", "lat": 0, "lon": 0, "kind": "site", "conditions": {"after": "2030-01-01T00:00:00Z"},
                 "payload": {"steps": [{"shape": "box", "size": [1, 1, 1], "block": "minecraft:stone"}]}}"""));
        Discrepancy waiting = Discrepancy.parse(JsonParser.parseString("""
                {"id": "G3", "lat": 0, "lon": 0, "kind": "site", "conditions": {"found": ["G1"]},
                 "payload": {"steps": [{"shape": "box", "size": [1, 1, 1], "block": "minecraft:stone"}]}}"""));
        assertFalse(Generation.generated(dated));
        assertFalse(Generation.generated(waiting));
    }
}
