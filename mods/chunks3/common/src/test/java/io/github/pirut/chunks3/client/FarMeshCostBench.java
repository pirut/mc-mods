package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.gen.*;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.ByteBuffer;
import java.util.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/** Times the far mesher per column on the Cubic generator's own columns. {@code CHUNKS3_MESH_BENCH=1}. */
class FarMeshCostBench {
    private static java.util.Map<net.minecraft.tags.TagKey<net.minecraft.world.level.material.Fluid>, java.util.List<net.minecraft.core.Holder<net.minecraft.world.level.material.Fluid>>> previousFluidTags;
    private static java.util.Map<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>, java.util.List<net.minecraft.core.Holder<net.minecraft.world.level.block.Block>>> previousBlockTags;
    @org.junit.jupiter.api.BeforeAll static void fluidTags() {
        SurfacePacketFixtures.biomes();
        var registry = net.minecraft.core.registries.BuiltInRegistries.FLUID;
        previousFluidTags = registry.getTags().collect(java.util.stream.Collectors.toMap(p -> p.getFirst(), p -> p.getSecond().stream().toList()));
        var tags = new java.util.HashMap<>(previousFluidTags);
        tags.put(net.minecraft.tags.FluidTags.WATER, java.util.List.of(registry.wrapAsHolder(net.minecraft.world.level.material.Fluids.WATER), registry.wrapAsHolder(net.minecraft.world.level.material.Fluids.FLOWING_WATER)));
        registry.bindTags(tags);
        var blocks=net.minecraft.core.registries.BuiltInRegistries.BLOCK;
        previousBlockTags=blocks.getTags().collect(java.util.stream.Collectors.toMap(p -> p.getFirst(), p -> p.getSecond().stream().toList()));
        var blockTags=new java.util.HashMap<>(previousBlockTags);
        blockTags.put(net.minecraft.tags.BlockTags.LEAVES,blocks.stream().filter(b -> b instanceof net.minecraft.world.level.block.LeavesBlock).map(blocks::wrapAsHolder).toList());
        blockTags.put(net.minecraft.tags.BlockTags.LOGS,java.util.List.of(blocks.wrapAsHolder(net.minecraft.world.level.block.Blocks.OAK_LOG)));
        blocks.bindTags(blockTags);
    }
    @org.junit.jupiter.api.AfterAll static void restoreTags() {
        net.minecraft.core.registries.BuiltInRegistries.FLUID.bindTags(previousFluidTags);
        net.minecraft.core.registries.BuiltInRegistries.BLOCK.bindTags(previousBlockTags);
    }
    @SuppressWarnings("unchecked") private static FarFaces faces(LevelChunkSection[] sections) throws Exception {
        FarFaces result = new FarFaces();
        var field = FarFaces.class.getDeclaredField("faces"); field.setAccessible(true);
        Map<BlockState, FarFaces.Face[]> cached = (Map<BlockState, FarFaces.Face[]>) field.get(result);
        for (LevelChunkSection section : sections) if (section != null)
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.getBlockState(x, y, z);
                cached.computeIfAbsent(state, s -> {
                    FarFaces.Face[] six = new FarFaces.Face[6];
                    Arrays.fill(six, new FarFaces.Face(0, 0, 1, 1, 0xff000000 | Block.getId(s) * 7411 & 0xffffff, -1));
                    return six;
                });
            }
        return result;
    }
    private static FarMesher.Job job(FarColumn column, int level, boolean masked, FarFaces faces) {
        var sections = column.sections.toArray(LevelChunkSection[]::new);
        char[] drops = new char[256]; for (int i = 0; i < 256; i++) drops[i] = (char) (column.drops[i] & 65535);
        FarMesher.Side[] sides = new FarMesher.Side[4];
        for (int i = 0; i < 4; i++) sides[i] = new FarMesher.Side(sections, column.bottom, drops);
        LongOpenHashSet drawn = new LongOpenHashSet();
        if (masked) {
            int cubes = Math.max(1, (1 << level) / 16), base = column.bottom * (1 << level);
            for (int y = base - 1; y <= base + 4 * cubes; y++) for (int z = 0; z < cubes; z++) for (int x = 0; x < cubes; x++)
                drawn.add(CubeKey.pack(x, y, z));
        }
        return new FarMesher.Job(1, 1, level, 0, 0, 0, column.bottom, sections, drops, sides, sides,
                drawn, false, new FarLooks(), faces, null, new float[] {0.5f, 1, 0.8f, 0.8f, 0.6f, 0.6f}, new float[] {1, 1, 1, 1, 1, 1});
    }
    private static FarMesher.Job direct(FarColumn column, int level, boolean masked, FarFaces faces) {
        var old=job(column,level,masked,faces);
        FarMesher.Side[] sides=new FarMesher.Side[4];
        for(int i=0;i<4;i++)sides[i]=new FarMesher.Side(null,column.bottom,old.drops(),column.packet);
        return new FarMesher.Job(old.key(),old.version(),old.level(),old.slot(),old.x0(),old.z0(),old.bottom(),new LevelChunkSection[0],old.drops(),
                sides,sides,old.drawn(),old.textured(),old.looks(),old.faces(),old.shaderIds(),old.shade(),old.white(),column.packet);
    }
    private static void equal(FarMesher.Built a,FarMesher.Built b) {
        assertArrayEquals(a.quads(),b.quads());assertArrayEquals(a.counts(),b.counts());assertArrayEquals(a.grid(),b.grid());
        part(a.water(),b.water());for(int wall=0;wall<4;wall++)part(a.waterWalls()[wall],b.waterWalls()[wall]);
    }
    private static void part(FarMesher.Part a, FarMesher.Part b) {
        assertEquals(a == null, b == null); if (a == null) return;
        var da = a.mesh().drawState(); var db = b.mesh().drawState();
        assertEquals(da, db);
        ByteBuffer av = a.mesh().vertexBuffer(), bv = b.mesh().vertexBuffer();
        assertEquals(av.remaining(), bv.remaining());
        int stride = da.format().getVertexSize();
        // Declared BLOCK attributes occupy bytes 0..30; byte 31 is uninitialized alignment padding.
        assertEquals(32, stride);
        for (int i = 0; i < av.remaining(); i++) if (i % stride != 31) assertEquals(av.get(av.position() + i), bv.get(bv.position() + i));
        assertEquals(a.mesh().indexBuffer(), b.mesh().indexBuffer());
    }
    @Test void bench() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue("1".equals(System.getenv("CHUNKS3_MESH_BENCH")));
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        var biomes = SurfacePacketFixtures.biomes();
        var gen = SurfacePacketFixtures.overworld(12345L);
        int n = 60;
        for (int round = 1; round <= 2; round++) for (int level = 1; level <= 8; level++) {
            int lv = level;
            var keys = new it.unimi.dsi.fastutil.longs.LongArrayList();
            io.github.pirut.chunks3.far.Far.around(3000, -2000, key -> { if (io.github.pirut.chunks3.far.Far.level(key) == lv) keys.add(key); });
            List<FarMesher.Job> jobs = new ArrayList<>();
            FarFaces faces = null; long bytes = 0;
            for (int i = 0; i < n; i++) {
                long key = keys.getLong(i * (keys.size() / n));
                FarColumn column = new FarColumn();
                gen.farColumnCompact(level, io.github.pirut.chunks3.far.Far.x(key), io.github.pirut.chunks3.far.Far.z(key), column);
                boolean packet = column.packet != null;
                if (packet && column.sections.isEmpty()) column.sections.addAll(column.packet.materialize(biomes.asHolderIdMap()));
                FarFaces f = faces(column.sections.toArray(LevelChunkSection[]::new));
                if (faces == null) faces = f; else merge(faces, f);
                jobs.add(packet ? direct(column, level, false, faces) : job(column, level, false, faces));
                if (packet) bytes += column.packet.encode(biomes.asHolderIdMap()).length;
            }
            List<FarMesher.Job> shared = new ArrayList<>();
            for (var j : jobs) shared.add(new FarMesher.Job(j.key(), j.version(), j.level(), j.slot(), j.x0(), j.z0(), j.bottom(), j.sections(), j.drops(), j.sides(), j.diagonals(), j.drawn(), j.textured(), j.looks(), faces, j.shaderIds(), j.shade(), j.white(), j.packet()));
            long quads = 0; long c0 = bean.getCurrentThreadCpuTime();
            for (var j : shared) { var built = FarMesher.build(j); quads += built.quads().length / 4; built.free(); }
            double ms = (bean.getCurrentThreadCpuTime() - c0) / 1e6 / n;
            System.out.printf(java.util.Locale.ROOT, "MESH round=%d level=%d meshMs=%.3f quadsPerColumn=%d packetBytes=%d packets=%b%n", round, level, ms, quads / n, bytes / n, jobs.get(0).packet() != null);
        }
    }
    @SuppressWarnings("unchecked") private static void merge(FarFaces into, FarFaces from) throws Exception {
        var field = FarFaces.class.getDeclaredField("faces"); field.setAccessible(true);
        ((Map<BlockState, FarFaces.Face[]>) field.get(into)).putAll((Map<BlockState, FarFaces.Face[]>) field.get(from));
    }
}
