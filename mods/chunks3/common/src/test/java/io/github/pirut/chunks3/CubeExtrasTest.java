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

    @Test void appliedOnceWhenTheWorldIsReady() {
        CubeExtras extras = sample();
        List<SavedTick<Block>> blockTicks = new ArrayList<>();
        List<SavedTick<Fluid>> fluidTicks = new ArrayList<>();
        List<BlockPos> settled = new ArrayList<>();
        OwedExtras.Sink sink = new OwedExtras.Sink() {
            @Override public void blockTick(SavedTick<Block> tick) { blockTicks.add(tick); }
            @Override public void fluidTick(SavedTick<Fluid> tick) { fluidTicks.add(tick); }
            @Override public void postProcess(BlockPos pos) { settled.add(pos); }
        };

        assertFalse(OwedExtras.apply(extras, CX, CY, CZ, false, () -> true, sink), "nothing without the carrier chunk's tick lists");
        assertTrue(blockTicks.isEmpty() && settled.isEmpty());

        // Carrier chunk loaded, neighbors not yet: the ticks go, post-processing waits.
        assertTrue(OwedExtras.apply(extras, CX, CY, CZ, true, () -> false, sink));
        assertEquals(sample().blockTicks(), blockTicks);
        assertEquals(sample().fluidTicks(), fluidTicks);
        assertTrue(settled.isEmpty());
        assertTrue(extras.blockTicks().isEmpty() && extras.fluidTicks().isEmpty());

        // Saved now (the cube unloads), it owes only the post-processing; reloaded, that is applied once.
        CubeExtras reloaded = CubeExtras.load(extras.save());
        assertTrue(reloaded.blockTicks().isEmpty() && reloaded.fluidTicks().isEmpty(), "ticks already applied are not saved again");
        assertEquals(sample().postProcess(), reloaded.postProcess());
        assertFalse(OwedExtras.apply(reloaded, CX, CY, CZ, true, () -> false, sink));
        assertTrue(OwedExtras.apply(reloaded, CX, CY, CZ, true, () -> true, sink));
        assertEquals(List.of(FENCE, WIRE), settled);
        assertTrue(reloaded.isEmpty());
        assertFalse(OwedExtras.apply(reloaded, CX, CY, CZ, true, () -> true, sink), "never twice");
        assertEquals(1, blockTicks.size());
        assertEquals(2, settled.size());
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
