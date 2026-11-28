package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubeExtras;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A generator's extras (scheduled ticks, post-processing marks, DUMMY block entities) get from the generator to the
 * live world: through a pregenerated save and a reload, applied once each, the rest still owed.
 */
class CubeExtrasTest {
    private static final int CX = 3, CY = 42, CZ = -2;
    private static final BlockPos LAVA = new BlockPos(CX * 16 + 1, CY * 16 + 2, CZ * 16 + 3), WIRE = new BlockPos(CX * 16 + 15, CY * 16 + 15, CZ * 16 + 15),
            FENCE = new BlockPos(CX * 16 + 4, CY * 16, CZ * 16 + 9), CHEST = new BlockPos(CX * 16 + 7, CY * 16 + 7, CZ * 16 + 7);
    private static HolderLookup.Provider registries;

    @BeforeAll static void boot() {
        SkylightPolicyTest.registries();
        registries = VanillaRegistries.createLookup();
    }

    private static CubeExtras sample() {
        CubeExtras extras = new CubeExtras();
        extras.blockTicks().add(new SavedTick<>(Blocks.REDSTONE_WIRE, WIRE, 2, TickPriority.HIGH));
        extras.fluidTicks().add(new SavedTick<>(Fluids.LAVA, LAVA, 30, TickPriority.NORMAL));
        extras.postProcess(FENCE).postProcess(WIRE);
        return extras;
    }

    private static void assertSameExtras(CubeExtras expected, CubeExtras actual) {
        assertEquals(expected.blockTicks(), actual.blockTicks());
        assertEquals(expected.fluidTicks(), actual.fluidTicks());
        assertEquals(expected.postProcess(), actual.postProcess());
    }

    @Test void packsAsVanillaProtoChunksDo() {
        short packed = CubeExtras.pack(FENCE);
        assertEquals((FENCE.getX() & 15) | (FENCE.getY() & 15) << 4 | (FENCE.getZ() & 15) << 8, packed);
        assertEquals(FENCE, CubeExtras.unpack(packed, CX, CY, CZ));
        assertEquals(WIRE, CubeExtras.unpack(CubeExtras.pack(WIRE), CX, CY, CZ));
    }

    @Test void survivesAPregeneratedSaveAndAReload(@TempDir Path folder) throws Exception {
        CubeCodec codec = new CubeCodec(SkylightPolicyTest.biomes);
        LevelChunkSection section = new LevelChunkSection(SkylightPolicyTest.biomes);
        section.setBlockState(CHEST.getX() & 15, CHEST.getY() & 15, CHEST.getZ() & 15, Blocks.CHEST.defaultBlockState());
        CompoundTag dummy = new CompoundTag();
        dummy.putString("id", CubeExtras.DUMMY);
        dummy.putInt("x", CHEST.getX()); dummy.putInt("y", CHEST.getY()); dummy.putInt("z", CHEST.getZ());

        // As ServerCubeWorld.pregenerate stores a cube.
        CompoundTag tag = codec.writeGenerated(CX, CY, CZ, section, List.of(dummy));
        tag.put(CubeCodec.EXTRAS, sample().save());
        long key = CubeKey.pack(CX, CY, CZ);
        CubeStorage storage = new CubeStorage(folder);
        storage.put(key, tag);
        storage.close();

        // As it is read back when first visited, after a restart.
        CompoundTag saved = new CubeStorage(folder).read(key);
        assertNotNull(saved);
        CubeExtras owed = ServerCubeWorld.savedExtras(saved);
        assertNotNull(owed, "the extras are still owed after the reload");
        assertSameExtras(sample(), owed);
        CubeCodec.Decoded decoded = codec.read(saved);
        assertEquals(1, decoded.blockEntities().size());
        CompoundTag entityTag = decoded.blockEntities().get(0);
        BlockEntity entity = ServerCubeWorld.blockEntity(BlockEntity.getPosFromTag(entityTag), decoded.section().getBlockState(7, 7, 7), entityTag, registries);
        assertInstanceOf(ChestBlockEntity.class, entity, "a DUMMY tag becomes the block's own entity");
        assertEquals(CHEST, entity.getBlockPos());

        // A cube saved with nothing owed reads as owing nothing.
        assertNull(ServerCubeWorld.savedExtras(codec.writeGenerated(CX, CY, CZ, section, List.of())));
    }

    @Test void dummyTagsAndRealTags() {
        BlockState spawner = Blocks.SPAWNER.defaultBlockState();
        CompoundTag dummy = new CompoundTag();
        dummy.putString("id", CubeExtras.DUMMY);
        assertInstanceOf(SpawnerBlockEntity.class, ServerCubeWorld.blockEntity(CHEST, spawner, dummy, registries));
        assertNull(ServerCubeWorld.blockEntity(CHEST, Blocks.STONE.defaultBlockState(), dummy, registries), "no entity for a block without one");
        CompoundTag real = new CompoundTag();
        real.putString("id", "minecraft:chest");
        real.put("Items", new ListTag());
        assertInstanceOf(ChestBlockEntity.class, ServerCubeWorld.blockEntity(CHEST, Blocks.CHEST.defaultBlockState(), real, registries));
    }

    /** Records what owed work runs. */
    private static final class Ran implements OwedExtras.Sink {
        final List<String> log = new ArrayList<>();
        @Override public void postProcess(BlockPos pos) { log.add("settle " + pos.toShortString()); }
        @Override public void blockTick(BlockPos pos, Block block) { log.add("tick " + block.getDescriptionId()); }
        @Override public void fluidTick(BlockPos pos, Fluid fluid) { log.add("flow " + net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(fluid).getPath()); }
    }

    /**
     * Ticks stay with the cube until it is ready (neighbors loaded, carrier ticking), however long that takes; they run
     * once, when due, in order; what is left is saved with the delay that remains and runs on time after a reload (S3, S4).
     */
    @Test void ticksStayWithTheCubeUntilTheyRun() {
        Ran ran = new Ran();
        long loaded = 1000;
        OwedExtras owed = new OwedExtras(sample(), loaded);
        // The carrier exists but the neighbors don't: nothing runs, even long after the ticks fell due.
        assertFalse(owed.run(loaded + 100, false, CX, CY, CZ, ran));
        assertTrue(ran.log.isEmpty());

        // Saved now (the cube unloads): everything still owed, with the delay that remains.
        CubeExtras saved = owed.save(loaded + 1);
        assertEquals(List.of(new SavedTick<>(Blocks.REDSTONE_WIRE, WIRE, 1, TickPriority.HIGH)), saved.blockTicks());
        assertEquals(List.of(new SavedTick<>(Fluids.LAVA, LAVA, 29, TickPriority.NORMAL)), saved.fluidTicks());
        assertEquals(sample().postProcess(), saved.postProcess());

        // Reloaded much later: delays count from the reload, as vanilla's do while a chunk is unloaded.
        CubeExtras reread = CubeExtras.load(saved.save());
        long back = 50_000;
        OwedExtras again = new OwedExtras(reread, back);
        assertTrue(again.run(back, true, CX, CY, CZ, ran), "ready: post-processing runs at once");
        assertEquals(List.of("settle " + FENCE.toShortString(), "settle " + WIRE.toShortString()), ran.log);
        assertFalse(again.run(back, true, CX, CY, CZ, ran), "nothing more is due yet");
        assertTrue(again.run(back + 1, true, CX, CY, CZ, ran));
        assertEquals("tick " + Blocks.REDSTONE_WIRE.getDescriptionId(), ran.log.get(2));
        assertFalse(again.run(back + 28, true, CX, CY, CZ, ran));
        assertFalse(again.run(back + 40, false, CX, CY, CZ, ran), "a due tick waits while the cube isn't ready");
        assertTrue(again.run(back + 41, true, CX, CY, CZ, ran));
        assertEquals("flow lava", ran.log.get(3));
        assertTrue(again.isEmpty());
        assertFalse(again.run(back + 100, true, CX, CY, CZ, ran), "never twice");
        assertEquals(4, ran.log.size());
        assertTrue(again.save(back + 100).isEmpty(), "and its save owes nothing");
    }

    @Test void dueTicksRunInOrder() {
        CubeExtras extras = new CubeExtras();
        extras.blockTicks().add(new SavedTick<>(Blocks.STONE, WIRE, 5, TickPriority.NORMAL));
        extras.blockTicks().add(new SavedTick<>(Blocks.DIRT, WIRE, 2, TickPriority.NORMAL));
        extras.blockTicks().add(new SavedTick<>(Blocks.SAND, WIRE, 2, TickPriority.EXTREMELY_HIGH));
        extras.fluidTicks().add(new SavedTick<>(Fluids.WATER, LAVA, 0, TickPriority.NORMAL));
        Ran ran = new Ran();
        new OwedExtras(extras, 0).run(10, true, CX, CY, CZ, ran);
        assertEquals(List.of("tick " + Blocks.SAND.getDescriptionId(), "tick " + Blocks.DIRT.getDescriptionId(), "tick " + Blocks.STONE.getDescriptionId(), "flow water"), ran.log);
    }

    /** A cube that had extras is written at once, never left to a write in flight when the server stops (S5). */
    @Test void cubesWithExtrasAreStoredAtOnce() {
        Cube plain = new Cube(CX, CY, CZ, new LevelChunkSection(SkylightPolicyTest.biomes)), owing = new Cube(CX, CY, CZ, new LevelChunkSection(SkylightPolicyTest.biomes));
        owing.syncSave = true;
        assertTrue(ServerCubeWorld.storesLater(plain, false), "an untouched cube is still encoded on a worker");
        assertFalse(ServerCubeWorld.storesLater(owing, false));
        assertFalse(ServerCubeWorld.storesLater(plain, true));
    }

    /** Pregeneration never puts back a cube that was saved meanwhile (S6). */
    @Test void pregenerationOnlyFillsCubesWithNoSave(@TempDir Path folder) throws Exception {
        CubeStorage storage = new CubeStorage(folder);
        long key = CubeKey.pack(CX, CY, CZ);
        assertTrue(ServerCubeWorld.absent(storage, key));
        storage.put(key, new CompoundTag());
        assertFalse(ServerCubeWorld.absent(storage, key), "loaded, settled and saved since the pregeneration began");
        storage.close();
    }

    @Test void unknownTickTypesAreDropped() {
        CompoundTag tag = sample().save();
        ListTag ticks = tag.getList("block_ticks", 10);
        ticks.getCompound(0).putString("i", "nosuchmod:gone");
        CubeExtras loaded = CubeExtras.load(tag);
        assertTrue(loaded.blockTicks().isEmpty());
        assertEquals(1, loaded.fluidTicks().size());
    }
}
