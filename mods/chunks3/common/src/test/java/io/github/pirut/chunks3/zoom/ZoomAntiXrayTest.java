package io.github.pirut.chunks3.zoom;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ZoomAntiXrayTest {
    /** A box of block names; "air", "slab" and "water" don't occlude. */
    private static final class Grid implements ZoomAntiXray.Box<String> {
        final String[] blocks;
        final int w, h, d;

        Grid(int w, int h, int d, String fill) {
            this.w = w; this.h = h; this.d = d;
            blocks = new String[w * h * d];
            java.util.Arrays.fill(blocks, fill);
        }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public int depth() { return d; }
        @Override public String get(int x, int y, int z) { return blocks[(y * d + z) * w + x]; }
        @Override public void set(int x, int y, int z, String value) { blocks[(y * d + z) * w + x] = value; }
    }

    private static final Set<String> SEE_THROUGH = Set.of("air", "slab", "water", "glass");

    private static int filter(Grid grid) {
        return ZoomAntiXray.filter(grid, state -> !SEE_THROUGH.contains(state), state -> !state.equals("air"), y -> "stone");
    }

    @Test void anOreSealedInRockTakesTheRocksId() {
        Grid grid = new Grid(3, 3, 3, "stone");
        grid.set(1, 1, 1, "diamond_ore");
        assertEquals(1, filter(grid));
        assertEquals("stone", grid.get(1, 1, 1));
    }

    @Test void anOreBesideAirSlabOrWaterKeepsItsId() {
        for (String open : new String[] {"air", "slab", "water"}) {
            Grid grid = new Grid(3, 3, 3, "stone");
            grid.set(1, 1, 1, "diamond_ore");
            grid.set(1, 2, 1, open);
            filter(grid);
            assertEquals("diamond_ore", grid.get(1, 1, 1), "beside " + open);
        }
    }

    @Test void bottomAndLateralEdgesOccludeWhileTopEdgeIsExposed() {
        // 1x2x1 column: y=0 has bottom and all four lateral edges outside (occluding) and stone at y=1 -> hidden.
        // y=1 has open sky above (ny >= height) -> exposed, even with lateral edges outside and stone below.
        Grid bottom = new Grid(1, 2, 1, "stone");
        bottom.set(0, 0, 0, "diamond_ore");
        assertEquals(1, filter(bottom));
        assertEquals("stone", bottom.get(0, 0, 0), "bottom and lateral edges occlude");

        Grid roof = new Grid(1, 2, 1, "stone");
        roof.set(0, 1, 0, "diamond_ore");
        assertEquals(0, filter(roof));
        assertEquals("diamond_ore", roof.get(0, 1, 0), "top edge opens to the sky");
    }

    @Test void choicesAreMadeFromTheBlocksAsTheyWere() {
        // Glass sealed in rock is replaced; the ore beside it still sees the glass as it was, and keeps its id.
        Grid grid = new Grid(4, 3, 3, "stone");
        grid.set(1, 1, 1, "glass");
        grid.set(2, 1, 1, "diamond_ore");
        filter(grid);
        assertEquals("stone", grid.get(1, 1, 1));
        assertEquals("diamond_ore", grid.get(2, 1, 1));
    }

    @Test void noUnexposedOreIdIsLeft() {
        Grid grid = new Grid(16, 16, 16, "stone");
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < 400; i++) grid.set(random.nextInt(16), random.nextInt(16), random.nextInt(16), random.nextBoolean() ? "diamond_ore" : "air");
        String[] before = grid.blocks.clone();
        filter(grid);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (!grid.get(x, y, z).equals("diamond_ore")) continue;
            boolean exposed = false;
            int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int[] s : sides) {
                int nx = x + s[0], ny = y + s[1], nz = z + s[2];
                if (ny >= 16) { exposed = true; break; }
                if (nx < 0 || ny < 0 || nz < 0 || nx >= 16 || nz >= 16) continue;
                if (SEE_THROUGH.contains(before[(ny * 16 + nz) * 16 + nx])) exposed = true;
            }
            assertEquals(true, exposed, "an ore left at " + x + "," + y + "," + z + " must be exposed");
        }
    }
}
