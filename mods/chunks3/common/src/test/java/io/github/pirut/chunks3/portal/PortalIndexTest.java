package io.github.pirut.chunks3.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.minecraft.BlockUtil;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The public portal lookup: links by full frame anchor, saved, and aligned exits that keep an entity's X and Z. */
class PortalIndexTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Two frames stacked at the same X and Z, in the Overworld and the Nether below it, and one elsewhere. */
    private static final BlockPos OVERWORLD = new BlockPos(120, 70, -40), NETHER = new BlockPos(120, -330, -40), FAR = new BlockPos(900, 70, 900);

    @Test void linksAreReciprocalByFullAnchor() {
        PortalIndex index = new PortalIndex();
        index.link(OVERWORLD, NETHER);
        assertEquals(NETHER, index.linked(OVERWORLD));
        assertEquals(OVERWORLD, index.linked(NETHER));
        assertNull(index.linked(new BlockPos(120, 71, -40)), "a frame one block up is another frame");
        // Relinking one end drops its old pair both ways.
        index.link(OVERWORLD, FAR);
        assertEquals(FAR, index.linked(OVERWORLD));
        assertEquals(OVERWORLD, index.linked(FAR));
        assertNull(index.linked(NETHER));
        index.unlink(FAR);
        assertNull(index.linked(OVERWORLD));
        assertThrows(IllegalArgumentException.class, () -> index.link(FAR, FAR));
    }

    @Test void savedWithTheirPortals() {
        PortalIndex index = new PortalIndex();
        index.add(OVERWORLD);
        index.add(OVERWORLD.above());
        index.add(NETHER);
        index.link(OVERWORLD, NETHER);
        CompoundTag tag = index.save(new CompoundTag(), null);
        PortalIndex loaded = PortalIndex.load(tag, null);
        assertEquals(index.portals(), loaded.portals());
        assertEquals(index.links(), loaded.links());
        assertEquals(NETHER, loaded.linked(OVERWORLD));
        // An Earth Platform save from before links existed still reads.
        CompoundTag old = new CompoundTag();
        old.putIntArray("portals", new int[]{1, 2, 3});
        assertEquals(1, PortalIndex.load(old, null).portals().size());
    }

    @Test void nearestIsByColumnThenLowest() {
        PortalIndex index = new PortalIndex();
        index.add(OVERWORLD);
        index.add(NETHER);
        index.add(FAR);
        assertEquals(NETHER, index.nearest(new BlockPos(121, 64, -40), 128), "same column: the lower first");
        assertEquals(FAR, index.nearest(new BlockPos(880, 0, 880), 128));
        assertNull(index.nearest(new BlockPos(5000, 0, 0), 128));
    }

    @Test void alignedExitsKeepXAndZ() {
        EntityDimensions player = EntityDimensions.scalable(0.6F, 1.8F);
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
            for (int width : new int[]{2, 3, 7}) {
                BlockUtil.FoundRectangle from = new BlockUtil.FoundRectangle(OVERWORLD, width, 3);
                BlockUtil.FoundRectangle to = CubicPortals.aligned(from, NETHER.getY());
                assertEquals(new BlockPos(OVERWORLD.getX(), NETHER.getY(), OVERWORLD.getZ()), CubicPortals.anchor(to));
                for (double along = 0.3; along <= width - 0.3; along += 0.35) for (double across = 0.05; across < 1; across += 0.3) {
                    double x = OVERWORLD.getX() + (axis == Direction.Axis.X ? along : across), z = OVERWORLD.getZ() + (axis == Direction.Axis.X ? across : along);
                    Vec3 exit = CubicPortals.exitPoint(from, to, axis, new Vec3(x, OVERWORLD.getY() + 0.5, z), player);
                    String where = axis + " width " + width + " at " + x + ", " + z;
                    // Entity sizes are floats: equal to within their precision.
                    assertEquals(x, exit.x, 1e-6, where);
                    assertEquals(z, exit.z, 1e-6, where);
                    assertEquals(NETHER.getY() + 0.5, exit.y, 1e-6, where);
                }
            }
        }
    }
}
