package io.github.pirut.chunks3.zoom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.net.CubePayloads;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ZoomLocalPipe}: FIFO plan/tile ordering, dimension isolation, and lifecycle teardown. */
class ZoomLocalPipeTest {
    @Test void deliversPlanAheadOfTilesInFifoOrderAndIsolatesDimensions() {
        Object overworldToken = ZoomLocalPipe.attach(Level.OVERWORLD);
        Object netherToken = ZoomLocalPipe.attach(Level.NETHER);
        try {
            CubePayloads.ZoomPlan plan = new CubePayloads.ZoomPlan(
                    1, 1, true, 100.0, 64.0, 200.0, 48, new long[] {CubeKey.column(6, 12)});
            ZoomTileData data = new ZoomTileData(6, 12, 4, 5, ZoomTileData.Status.READY, null, null, null, 1L, 0);

            assertTrue(ZoomLocalPipe.sendPlan(Level.OVERWORLD, plan));
            assertTrue(ZoomLocalPipe.sendTile(Level.OVERWORLD, 6, 12, 3L, CubePayloads.ZoomTile.STATUS_READY, data));
            assertTrue(ZoomLocalPipe.hasEvents(Level.OVERWORLD));
            assertEquals(2, ZoomLocalPipe.pendingCount(Level.OVERWORLD));
            assertFalse(ZoomLocalPipe.hasEvents(Level.NETHER), "other dimension stays isolated");

            ZoomLocalPipe.Event first = ZoomLocalPipe.poll(Level.OVERWORLD);
            ZoomLocalPipe.LocalPlan gotPlan = assertInstanceOf(ZoomLocalPipe.LocalPlan.class, first);
            assertSame(plan, gotPlan.plan());

            ZoomLocalPipe.Event second = ZoomLocalPipe.poll(Level.OVERWORLD);
            ZoomLocalPipe.LocalTile gotTile = assertInstanceOf(ZoomLocalPipe.LocalTile.class, second);
            assertEquals(6, gotTile.cx());
            assertEquals(12, gotTile.cz());
            assertEquals(3L, gotTile.revision());
            assertEquals(CubePayloads.ZoomTile.STATUS_READY, gotTile.status());
            assertSame(data, gotTile.data());

            assertNull(ZoomLocalPipe.poll(Level.OVERWORLD));
            assertEquals(0, ZoomLocalPipe.pendingCount(Level.OVERWORLD));
        } finally {
            ZoomLocalPipe.detach(Level.OVERWORLD, overworldToken);
            ZoomLocalPipe.detach(Level.NETHER, netherToken);
        }
    }

    @Test void detachAndClearDropQueuedEventsAndStaleTokenDoesNotRemoveNewChannel() {
        Object oldToken = ZoomLocalPipe.attach(Level.OVERWORLD);
        Object newToken = ZoomLocalPipe.attach(Level.OVERWORLD);
        try {
            CubePayloads.ZoomPlan plan = CubePayloads.ZoomPlan.empty(2, 1);
            assertTrue(ZoomLocalPipe.sendPlan(Level.OVERWORLD, plan));
            // Detaching the superseded token must NOT tear down the newer channel!
            ZoomLocalPipe.detach(Level.OVERWORLD, oldToken);
            assertEquals(1, ZoomLocalPipe.pendingCount(Level.OVERWORLD));

            ZoomLocalPipe.clear(Level.OVERWORLD);
            assertEquals(0, ZoomLocalPipe.pendingCount(Level.OVERWORLD));
            assertFalse(ZoomLocalPipe.hasEvents(Level.OVERWORLD));
        } finally {
            ZoomLocalPipe.detach(Level.OVERWORLD, newToken);
        }
        assertFalse(ZoomLocalPipe.sendPlan(Level.OVERWORLD, CubePayloads.ZoomPlan.empty(3, 1)),
                "detached dimension rejects sends cleanly");
    }
}
