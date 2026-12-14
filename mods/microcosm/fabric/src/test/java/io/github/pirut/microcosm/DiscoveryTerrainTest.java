package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.pirut.microcosm.gen.Cells;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** These tests use Minecraft's block registry, available on the Fabric test classpath. */
class DiscoveryTerrainTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void findTheSourceBelowAirAndPlantsEvenWhereSmallCoordinatesWrap() {
        Slots.Slot slot = new Slots(null).give(-24_000_011, -259, 120);
        assertNotNull(slot);
        int x = (int) slot.toRealX(-24_000_011), y = (int) slot.toRealY(-259), z = (int) slot.toRealZ(120);
        AtomicInteger reads = new AtomicInteger();
        Cells cells = new Cells((nx, ny, nz) -> {
            assertEquals(-24_000_011, nx);
            assertEquals(120, nz);
            reads.incrementAndGet();
            return switch (ny) {
                case -260 -> Blocks.DANDELION.defaultBlockState();
                case -261 -> Blocks.GRASS_BLOCK.defaultBlockState();
                default -> Blocks.AIR.defaultBlockState();
            };
        });
        Cells.Cell cell = Discovery.ground(cells, slot, x, y, z);
        assertNotNull(cell);
        assertEquals("meadow", Discovery.landscape(cell));
        assertSame(Blocks.GRASS_BLOCK, cell.original());
        assertEquals(6, reads.get()); // Three cells and their tops. No extra read for the name.
        assertNull(Discovery.ground(cells, slot, x, y + MicroSpace.SCALE, z));
    }

    @Test void substitutedMaterialsNeverReplaceTheOriginalBlockName() {
        Cells.Cell ore = check(Blocks.DIAMOND_ORE, "plain");
        assertFalse(ore.bulk().is(Blocks.DIAMOND_ORE));
        check(Blocks.SAND, "desert");
        check(Blocks.OAK_SLAB, "terraces");
        check(Blocks.WATER, "water");
        check(Blocks.LAVA, "lava");
        check(Blocks.OAK_LEAVES, "canopy");
    }

    private static Cells.Cell check(Block original, String landscape) {
        Cells cells = new Cells((x, y, z) -> (y == 0 ? original : Blocks.AIR).defaultBlockState());
        Cells.Cell cell = cells.at(0, 0, 0);
        assertSame(original, cell.original());
        assertEquals(landscape, Discovery.landscape(cell));
        return cell;
    }
}
