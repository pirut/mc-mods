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
        CubeExtras owed = new SavedCubeTicks().read(key, saved);
        assertNotNull(owed, "the extras are still owed after the reload");
        assertSameExtras(sample(), owed);
        CubeCodec.Decoded decoded = codec.read(saved);
        assertEquals(1, decoded.blockEntities().size());
        CompoundTag entityTag = decoded.blockEntities().get(0);
        BlockEntity entity = ServerCubeWorld.blockEntity(BlockEntity.getPosFromTag(entityTag), decoded.section().getBlockState(7, 7, 7), entityTag, registries);
        assertInstanceOf(ChestBlockEntity.class, entity, "a DUMMY tag becomes the block's own entity");
        assertEquals(CHEST, entity.getBlockPos());

        // A cube saved with nothing owed reads as owing nothing.
        assertNull(new SavedCubeTicks().read(key, codec.writeGenerated(CX, CY, CZ, section, List.of())));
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

    /** Records what the extras hand to the world. */
    private static final class Ran implements OwedExtras.Sink {
        final List<String> log = new ArrayList<>();
        final List<SavedTick<?>> scheduled = new ArrayList<>();
        @Override public void postProcess(BlockPos pos) { log.add("settle " + pos.toShortString()); }
        @Override public void blockTick(SavedTick<Block> tick) { log.add("schedule " + tick.type().getDescriptionId()); scheduled.add(tick); }
        @Override public void fluidTick(SavedTick<Fluid> tick) { log.add("schedule fluid"); scheduled.add(tick); }
    }

    /**
     * Nothing reaches the world until the cube is ready, however long that takes; then, once, post-processing runs and
     * each tick is scheduled through the level with its own delay and priority, in the generator's order, and the
     * cube owes nothing more.
     */
    @Test void handedToTheWorldOnceWhenReady() {
        Ran ran = new Ran();
        CubeExtras extras = sample();
        extras.blockTicks().add(new SavedTick<>(Blocks.STONE, WIRE, 0, TickPriority.LOW));
        assertFalse(OwedExtras.apply(extras, false, CX, CY, CZ, ran), "not ready: the carrier or a neighbor is missing");
        assertTrue(ran.log.isEmpty());
        // Saved while waiting, and reloaded: still all owed.
        CubeExtras reloaded = CubeExtras.load(extras.save());
        assertEquals(extras.blockTicks(), reloaded.blockTicks());

        assertTrue(OwedExtras.apply(reloaded, true, CX, CY, CZ, ran));
        assertEquals(List.of("settle " + FENCE.toShortString(), "settle " + WIRE.toShortString(),
                "schedule " + Blocks.REDSTONE_WIRE.getDescriptionId(), "schedule " + Blocks.STONE.getDescriptionId(), "schedule fluid"), ran.log);
        assertEquals(List.of(new SavedTick<>(Blocks.REDSTONE_WIRE, WIRE, 2, TickPriority.HIGH), new SavedTick<>(Blocks.STONE, WIRE, 0, TickPriority.LOW),
                new SavedTick<>(Fluids.LAVA, LAVA, 30, TickPriority.NORMAL)), ran.scheduled, "each with its own delay and priority");
        assertTrue(reloaded.isEmpty(), "the save owes nothing more");
        assertFalse(OwedExtras.apply(reloaded, true, CX, CY, CZ, ran), "never twice");
        assertEquals(5, ran.log.size());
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
