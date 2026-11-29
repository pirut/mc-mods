package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.MeshData;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for ocean-perimeter vertical water curtains: when a level-0 far column borders a missing same-level
 * neighbour (such as a zoom patch's covered level-1 core), water carries on across the edge instead of emitting a
 * vertical curtain descending into the ocean, while real open-air neighbours still emit side faces.
 */
class FarWaterEdgeTest {
    private static Map<TagKey<Fluid>, List<Holder<Fluid>>> previousFluidTags;

    @BeforeAll static void bindFluidTags() {
        SurfacePacketFixtures.biomes();
        var registry = BuiltInRegistries.FLUID;
        previousFluidTags = registry.getTags().collect(Collectors.toMap(p -> p.getFirst(), p -> p.getSecond().stream().toList()));
        var tags = new HashMap<>(previousFluidTags);
        tags.put(FluidTags.WATER, List.of(registry.wrapAsHolder(Fluids.WATER), registry.wrapAsHolder(Fluids.FLOWING_WATER)));
        registry.bindTags(tags);
    }

    @AfterAll static void restoreFluidTags() {
        BuiltInRegistries.FLUID.bindTags(previousFluidTags);
    }

    private static LevelChunkSection oceanSection() {
        LevelChunkSection section = new LevelChunkSection(SurfacePacketFixtures.biomes());
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 4; y++) section.setBlockState(x, y, z, stone, false);
            for (int y = 4; y < 15; y++) section.setBlockState(x, y, z, water, false);
        }
        section.recalcBlockCounts();
        return section;
    }

    private static LevelChunkSection airSection() {
        LevelChunkSection section = new LevelChunkSection(SurfacePacketFixtures.biomes());
        section.recalcBlockCounts();
        return section;
    }

    @SuppressWarnings("unchecked")
    private static FarFaces faces(LevelChunkSection... sections) throws Exception {
        FarFaces result = new FarFaces();
        var field = FarFaces.class.getDeclaredField("faces");
        field.setAccessible(true);
        Map<BlockState, FarFaces.Face[]> cached = (Map<BlockState, FarFaces.Face[]>) field.get(result);
        for (LevelChunkSection section : sections) {
            if (section == null) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.getBlockState(x, y, z);
                cached.computeIfAbsent(state, s -> {
                    FarFaces.Face[] six = new FarFaces.Face[6];
                    Arrays.fill(six, new FarFaces.Face(0, 0, 1, 1, 0xFF3366CC | (Block.getId(s) & 0xFF), -1));
                    return six;
                });
            }
        }
        return result;
    }

    private static FarMesher.Job oceanJob(LevelChunkSection ocean, FarMesher.Side[] sides, FarFaces faces) {
        LevelChunkSection[] sections = {ocean};
        char[] drops = new char[256];
        return new FarMesher.Job(1, 1, 0, 0, 0, 0, 3, sections, drops, sides, sides, new LongOpenHashSet(),
                true, new FarLooks(), faces, null,
                new float[] {0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f}, new float[] {1f, 1f, 1f, 1f, 1f, 1f});
    }

    /** Counts quads whose four vertices span different Y coordinates (vertical faces) vs horizontal surface quads. */
    private static int[] quadCounts(FarMesher.Part part) {
        if (part == null) return new int[] {0, 0};
        MeshData mesh = part.mesh();
        int stride = mesh.drawState().format().getVertexSize();
        int quads = mesh.drawState().vertexCount() / 4;
        ByteBuffer vb = mesh.vertexBuffer();
        int base = vb.position();
        int horizontal = 0, vertical = 0;
        for (int q = 0; q < quads; q++) {
            float y0 = vb.getFloat(base + (q * 4) * stride + 4);
            boolean flat = true;
            for (int v = 1; v < 4; v++) {
                float y = vb.getFloat(base + (q * 4 + v) * stride + 4);
                if (Math.abs(y - y0) > 1e-4f) { flat = false; break; }
            }
            if (flat) horizontal++; else vertical++;
        }
        return new int[] {horizontal, vertical};
    }

    @Test void missingSameLevelSideEmitsNoVerticalWaterCurtain() throws Exception {
        LevelChunkSection ocean = oceanSection();
        FarFaces faces = faces(ocean);
        char[] drops = new char[256];
        FarMesher.Side waterSide = new FarMesher.Side(new LevelChunkSection[] {ocean}, 3, drops);
        // East side missing (null), as on a level-0 column bordering a zoom patch's covered level-1 core.
        FarMesher.Side[] sides = {waterSide, waterSide, waterSide, null};
        FarMesher.Built built = FarMesher.build(oceanJob(ocean, sides, faces));
        try {
            assertNotNull(built.water(), "ocean surface still renders");
            int[] counts = quadCounts(built.water());
            assertTrue(counts[0] > 0, "horizontal ocean surface quads present");
            assertEquals(0, counts[1], "no vertical water curtain descending along missing same-level side");
            for (int wall = 0; wall < 4; wall++) {
                assertNull(built.waterWalls()[wall], "no waterWall on flat ocean with missing side " + wall);
            }
        } finally {
            built.free();
        }

        // Also check null sides array and empty Side(null, ..., null).
        FarMesher.Built allNull = FarMesher.build(oceanJob(ocean, null, faces));
        try {
            assertEquals(0, quadCounts(allNull.water())[1], "no vertical water curtains when sides array is null");
        } finally {
            allNull.free();
        }

    }

    @Test void realAirNeighborStillEmitsVerticalWaterSideFace() throws Exception {
        LevelChunkSection ocean = oceanSection();
        LevelChunkSection air = airSection();
        FarFaces faces = faces(ocean, air);
        char[] drops = new char[256];
        FarMesher.Side waterSide = new FarMesher.Side(new LevelChunkSection[] {ocean}, 3, drops);
        FarMesher.Side airSide = new FarMesher.Side(new LevelChunkSection[] {air}, 3, drops);
        FarMesher.Side[] sides = {waterSide, waterSide, waterSide, airSide};
        FarMesher.Built built = FarMesher.build(oceanJob(ocean, sides, faces));
        try {
            int[] counts = quadCounts(built.water());
            assertTrue(counts[0] > 0, "horizontal ocean surface quads present");
            assertTrue(counts[1] > 0, "loaded air neighbour still gets vertical water side faces");
        } finally {
            built.free();
        }
    }

    @Test void sameLevelWaterNeighborEmitsNoVerticalWaterFace() throws Exception {
        LevelChunkSection ocean = oceanSection();
        FarFaces faces = faces(ocean);
        char[] drops = new char[256];
        FarMesher.Side waterSide = new FarMesher.Side(new LevelChunkSection[] {ocean}, 3, drops);
        FarMesher.Side[] sides = {waterSide, waterSide, waterSide, waterSide};
        FarMesher.Built built = FarMesher.build(oceanJob(ocean, sides, faces));
        try {
            int[] counts = quadCounts(built.water());
            assertTrue(counts[0] > 0);
            assertEquals(0, counts[1], "adjacent same-level ocean emits no vertical water faces");
            for (int wall = 0; wall < 4; wall++) assertNull(built.waterWalls()[wall]);
        } finally {
            built.free();
        }
    }
}
