package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import io.github.pirut.chunks3.zoom.ZoomTiles;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Unit tests for ZoomPatch: real byte counting, close/upload cleanup, gate enforcement, bounds, translucent order and defensive flag parsing. */
class ZoomPatchTest {

    /** Tracks close() calls on a ByteBufferBuilder without leaking native memory. */
    private static final class TrackedMemory extends ByteBufferBuilder {
        int closes;
        TrackedMemory() { super(4096); }
        @Override public void close() {
            closes++;
            super.close();
        }
    }

    private static CubeMesher.Layer sampleLayer(int index, boolean sorted) {
        TrackedMemory memory = new TrackedMemory();
        BufferBuilder builder = new BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        builder.addVertex(0, 0, 0).setColor(255, 255, 255, 255).setUv(0, 0).setLight(0).setNormal(0, 1, 0);
        builder.addVertex(1, 0, 0).setColor(255, 255, 255, 255).setUv(1, 0).setLight(0).setNormal(0, 1, 0);
        builder.addVertex(1, 0, 1).setColor(255, 255, 255, 255).setUv(1, 1).setLight(0).setNormal(0, 1, 0);
        builder.addVertex(0, 0, 1).setColor(255, 255, 255, 255).setUv(0, 1).setLight(0).setNormal(0, 1, 0);
        MeshData mesh = builder.buildOrThrow();
        if (sorted) mesh.sortQuads(memory, VertexSorting.DISTANCE_TO_ORIGIN);
        return new CubeMesher.Layer(index, mesh, memory);
    }

    private static int closes(CubeMesher.Layer layer) { return ((TrackedMemory) layer.memory()).closes; }

    @Test void meshBytesCountsBothVertexAndIndexBuffers() {
        CubeMesher.Layer opaque = sampleLayer(0, false);
        CubeMesher.Layer translucent = sampleLayer(3, true);
        int expectedVertex = opaque.mesh().vertexBuffer().remaining() + translucent.mesh().vertexBuffer().remaining();
        int expectedIndex = translucent.mesh().indexBuffer().remaining();
        assertTrue(expectedVertex > 0);
        assertTrue(expectedIndex > 0, "sorted translucent layer carries an index buffer");
        CubeMesher.Built built = new CubeMesher.Built(0L, 0, List.of(opaque, translucent), new byte[0], 0L);
        try {
            assertEquals((long) expectedVertex + expectedIndex, ZoomPatch.meshBytes(built));
        } finally {
            built.free();
        }
    }

    @Test void publishAfterCloseFreesBuiltImmediately() {
        ZoomPatch patch = new ZoomPatch(null, new ZoomMemory(16 << 20));
        patch.close();
        CubeMesher.Layer layer = sampleLayer(0, false);
        CubeMesher.Built built = new CubeMesher.Built(0L, 0, List.of(layer), new byte[0], 0L);
        assertFalse(patch.publish(new ZoomPatch.Meshed(CubeKey.column(0, 0), 1L, 4, built, false)));
        assertEquals(0, patch.queuedMeshes());
        assertEquals(1, closes(layer), "late Built freed immediately after close");
    }

    @Test void staleRevisionIsFreedBeforeUploadWithoutTouchingGl() {
        ZoomPatch patch = new ZoomPatch(null, new ZoomMemory(16 << 20));
        CubeMesher.Layer layer = sampleLayer(0, false);
        CubeMesher.Built built = new CubeMesher.Built(0L, 0, List.of(layer), new byte[0], 0L);
        assertTrue(patch.publish(new ZoomPatch.Meshed(CubeKey.column(5, 5), 99L, 4, built, false)));
        // Revision 99 does not stand in the store -> upload() drops and frees it without allocating CubeBuffers.
        patch.upload();
        assertEquals(0, patch.queuedMeshes());
        assertEquals(1, closes(layer), "stale Built freed before GPU upload");
        patch.close();
    }

    @Test void uploadFailureFreesEarlierBuffersAndRemainingLayerMemory() {
        CubeMesher.Layer l0 = sampleLayer(0, false);
        CubeMesher.Layer l1 = sampleLayer(1, false);
        CubeMesher.Layer l2 = sampleLayer(2, false);
        List<String> closedBuffers = new ArrayList<>();
        String[] out = new String[5];
        assertThrows(IllegalStateException.class, () -> ZoomPatch.uploadLayers(List.of(l0, l1, l2), out, layer -> {
            if (layer.index() == 1) {
                layer.mesh().close();
                throw new IllegalStateException("gl error");
            }
            layer.mesh().close();
            return "buf-" + layer.index();
        }, closedBuffers::add));
        assertEquals(List.of("buf-0"), closedBuffers, "earlier buffer closed");
        assertEquals(1, closes(l0), "layer 0 memory closed once");
        assertEquals(1, closes(l1), "failing layer 1 memory closed once");
        assertEquals(1, closes(l2), "remaining layer 2 memory closed once");
    }

    @Test void gatingOffFreesTilesAndQueuedMeshesAndDisablesRing() {
        ZoomPatch patch = new ZoomPatch(null, new ZoomMemory(16 << 20));
        long col = CubeKey.column(10, 10);
        LongArrayList want = new LongArrayList(new long[] {col});
        ZoomTileStore.Ask ask = patch.store().want(want, 0).get(0);
        assertTrue(patch.store().sourced(col, ask.revision(), ZoomTileData.Status.READY, 4, 4, false, 0));
        assertTrue(patch.store().meshed(col, ask.revision(), 4, new ZoomPatch.CubeMeshes(4, new CubeBuffer[0]), 128, 0));
        // Before drawsThisFrame(null), ring() is null; after drawsThisFrame(null) with active tile, drawing is enabled.
        assertNull(patch.ring(), "no ring before drawing");
        patch.drawsThisFrame(null);
        assertFalse(patch.isGated());
        assertNotNull(patch.ring(), "ring active once patch drew");

        // Enqueue a meshed result, then gate off for a shader pack.
        CubeMesher.Layer layer = sampleLayer(0, false);
        CubeMesher.Built built = new CubeMesher.Built(0L, 0, List.of(layer), new byte[0], 0L);
        assertTrue(patch.publish(new ZoomPatch.Meshed(col, 999L, 4, built, false)));

        patch.drawsThisFrame("shader pack");
        assertTrue(patch.isGated());
        assertNull(patch.ring(), "gated off -> FarZoom sees null ring");
        assertEquals(0, patch.store().size());
        assertEquals(0, patch.memory().used());
        assertEquals(0, patch.memory().reserved());
        assertEquals(0, patch.queuedMeshes());
        assertEquals(1, closes(layer), "queued Built freed on gate off");
        assertEquals("Zoom patch: off (shader pack)", patch.info());

        // A mesher finishing while gated off has its Built freed immediately.
        CubeMesher.Layer late = sampleLayer(0, false);
        CubeMesher.Built lateBuilt = new CubeMesher.Built(0L, 0, List.of(late), new byte[0], 0L);
        assertFalse(patch.publish(new ZoomPatch.Meshed(col, 1000L, 4, lateBuilt, false)));
        assertEquals(1, closes(late), "late Built freed while gated off");

        // Underwater gate status.
        patch.drawsThisFrame("camera in a fluid");
        assertEquals("Zoom patch: off (camera in a fluid)", patch.info());
        assertNull(patch.ring());
        patch.close();
    }

    @Test void radiusClampingAndWantedCapKeepTileSetWithinMaskMax() {
        for (double[] offset : new double[][] {{0, 0}, {8, 8}, {8, 0}, {0.5, 15.5}}) {
            assertTrue(ZoomTiles.spiral(offset[0], offset[1], 64).size() <= ZoomMask.MAX,
                    "radius 64 fits within ZoomMask.MAX at " + offset[0] + "," + offset[1]);
        }
        LongArrayList bounded = ZoomPatch.wantedFor(new Vec3(1000, 70, 1000), new Vec3(0, 70, 0), 0, 128, ZoomMask.MAX);
        assertEquals(ZoomMask.MAX, bounded.size());
    }

    @Test void translucentOrderSortsByCameraDistanceFarthestFirst() {
        // Camera at (0, 80, 0). Aim at (1000, 64, 0), tiles at cx=62 (x~1000, aim), cx=65 (x~1048, farther), cx=59 (x~952, nearer).
        // Input in aim-spiral order: aim (62), then nearer (59), then farther (65).
        ZoomTileStore.Tile<String> aim = tileAt(62, 0, 4, 5);
        ZoomTileStore.Tile<String> nearer = tileAt(59, 0, 4, 5);
        ZoomTileStore.Tile<String> farther = tileAt(65, 0, 4, 5);
        List<ZoomTileStore.Tile<String>> ordered = ZoomPatch.farthestFirst(List.of(aim, nearer, farther), new Vec3(0, 80, 0), 0);
        assertEquals(List.of(farther, aim, nearer), ordered, "farthest from camera first, not reverse aim spiral");
    }

    private static ZoomTileStore.Tile<String> tileAt(int cx, int cz, int minY, int maxY) {
        ZoomTileStore.Tile<String> tile = new ZoomTileStore.Tile<>(CubeKey.column(cx, cz));
        ZoomTileStore.Build<String> build = new ZoomTileStore.Build<>(1L, 0L);
        build.minY = minY;
        build.maxY = maxY;
        tile.live = build;
        return tile;
    }

    @Test void defensiveNumberParsingHandlesMalformedAndNonFiniteValues() {
        assertEquals(48, ZoomPatch.parseInt(null, 48, 16, 64));
        assertEquals(48, ZoomPatch.parseInt("abc", 48, 16, 64));
        assertEquals(48, ZoomPatch.parseInt("", 48, 16, 64));
        assertEquals(64, ZoomPatch.parseInt("128", 48, 16, 64));
        assertEquals(16, ZoomPatch.parseInt(" 4 ", 48, 16, 64));

        assertEquals(64L, ZoomPatch.parseLong("not-a-long", 64L, 8L, 2048L));
        assertEquals(2048L, ZoomPatch.parseLong("99999", 64L, 8L, 2048L));

        assertEquals(2.0, ZoomPatch.parseDouble(null, 2.0, 0.1, 50.0));
        assertEquals(2.0, ZoomPatch.parseDouble("not-a-number", 2.0, 0.1, 50.0));
        assertEquals(2.0, ZoomPatch.parseDouble("NaN", 2.0, 0.1, 50.0));
        assertEquals(2.0, ZoomPatch.parseDouble("Infinity", 2.0, 0.1, 50.0));
        assertEquals(2.0, ZoomPatch.parseDouble("-Infinity", 2.0, 0.1, 50.0));
        assertEquals(0.1, ZoomPatch.parseDouble("0.01", 2.0, 0.1, 50.0));
        assertEquals(50.0, ZoomPatch.parseDouble("200", 2.0, 0.1, 50.0));
        assertEquals(3.5, ZoomPatch.parseDouble(" 3.5 ", 2.0, 0.1, 50.0));
        assertFalse(ZoomCubes.ENABLED, "flag off by default");
    }
}
