package io.github.pirut.chunks3;

import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RawTickMigrationTest {
    @Test void singleStackBlockEntitiesCheckTheSavedItemAndItsComponents() {
        SaveTestRegistries.biomes();
        CompoundTag drive = new CompoundTag();
        drive.putString("id", "computercraft:disk_drive");
        CompoundTag disk = new CompoundTag();
        drive.put("Item", disk);
        disk.putString("id", "minecraft:music_disc_cat");
        disk.putInt("count", 1);
        assertFalse(ServerCubeWorld.incompleteInventory(drive));
        disk.putString("id", "missing:disk");
        assertTrue(ServerCubeWorld.incompleteInventory(drive));
        disk.putString("id", "minecraft:music_disc_cat");
        CompoundTag components = new CompoundTag();
        components.putInt("missing:label", 3);
        disk.put("components", components);
        assertTrue(ServerCubeWorld.incompleteInventory(drive));
        disk.remove("id");
        assertFalse(ServerCubeWorld.incompleteInventory(drive));
    }

    @Test void noncanonicalAndRemappedPalettesAreWritable() {
        var biomes = SaveTestRegistries.biomes();
        CubeCodec codec = new CubeCodec(biomes, raw -> {
            CompoundTag mapped = raw.copy();
            for (var entry : mapped.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                CompoundTag state = (CompoundTag) entry;
                if (state.getString("Name").equals("immersive_portals:nether_portal_block"))
                    state.putString("Name", "minecraft:nether_portal");
            }
            return mapped;
        });
        LevelChunkSection section = new LevelChunkSection(biomes);
        var raw = codec.writeGenerated(0, 0, 0, section, List.of());
        var blocks = raw.getCompound("blocks");
        blocks.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0)
                .putString("Name", "immersive_portals:nether_portal_block");
        blocks.putLongArray("data", new long[256]);
        var cube = codec.read(CubeKey.pack(0, 0, 0), raw, true);
        assertFalse(cube.partial());
        assertEquals(Blocks.NETHER_PORTAL, cube.section().getBlockState(0, 0, 0).getBlock());
    }

    @Test void nativeCubeStaysWritableAndReadingItDoesNotRewriteItsRegion(@TempDir Path dir) throws Exception {
        var biomes = SaveTestRegistries.biomes();
        CubeCodec codec = new CubeCodec(biomes);
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.setBlockState(1, 0, 0, Blocks.DIAMOND_BLOCK.defaultBlockState());
        CompoundTag raw = codec.writeGenerated(0, 0, 0, section, List.of());
        var extras = new io.github.pirut.chunks3.gen.CubeExtras();
        extras.postProcess(net.minecraft.core.BlockPos.ZERO);
        extras.blockTicks().add(new net.minecraft.world.ticks.SavedTick<>(Blocks.SAND, net.minecraft.core.BlockPos.ZERO,
                5, net.minecraft.world.ticks.TickPriority.HIGH));
        raw.put("extras", extras.save());
        CubeStorage seed = new CubeStorage(dir);
        long key = CubeKey.pack(0, 0, 0);
        seed.put(key, raw);
        seed.close();
        Path region = dir.resolve("r.0.0.0.nbt");
        byte[] bytes = java.nio.file.Files.readAllBytes(region);
        CubeStorage reopened = new CubeStorage(dir);
        SavedCubeTicks reader = new SavedCubeTicks();
        reopened.read(key, saved -> {
            assertFalse(codec.read(key, saved).partial());
            return reader.read(key, saved);
        }, (saved, owed) -> {
            assertEquals(extras.blockTicks(), owed.blockTicks());
            assertEquals(extras.postProcess(), owed.postProcess());
            return SavedCubeTicks.patch(saved, owed);
        });
        reopened.close();
        assertArrayEquals(bytes, java.nio.file.Files.readAllBytes(region));
        assertTrue(reader.counts().isEmpty());
    }

    @Test void unavailableContentsSurviveTickConversionAndTwoReopens(@TempDir Path dir) throws Exception {
        var biomes = SaveTestRegistries.biomes();
        CubeCodec codec = new CubeCodec(biomes);
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.setBlockState(1, 0, 0, Blocks.CHEST.defaultBlockState());
        CompoundTag inventory = new CompoundTag();
        inventory.putString("id", "fixture:crate");
        inventory.putInt("x", 1);
        inventory.putInt("y", 0);
        inventory.putInt("z", 0);
        CompoundTag item = new CompoundTag();
        item.putByte("Slot", (byte) 4);
        item.putInt("count", 11);
        item.putString("id", "minecraft:diamond");
        CompoundTag components = new CompoundTag();
        components.putString("fixture:engraving", "Kept inventory");
        item.put("components", components);
        ListTag items = new ListTag();
        items.add(item);
        inventory.put("Items", items);
        CompoundTag original = codec.writeGenerated(0, 0, 0, section, List.of(inventory));
        original.remove(CubeCodec.UNTOUCHED);
        for (Tag state : original.getCompound("blocks").getList("palette", Tag.TAG_COMPOUND)) {
            if (((CompoundTag) state).getString("Name").equals("minecraft:chest")) ((CompoundTag) state).putString("Name", "fixture:crate");
        }
        original.getCompound("biomes").getList("palette", Tag.TAG_STRING).set(0, net.minecraft.nbt.StringTag.valueOf("fixture:grove"));
        CompoundTag extra = new CompoundTag();
        extra.putString("extension", "survives");
        original.put("extras", extra);
        CompoundTag raw = original.copy();
        for (String lane : List.of("block_ticks", "fluid_ticks")) {
            CompoundTag tick = new CompoundTag();
            tick.putString("id", "fixture:gone");
            for (String field : List.of("x", "y", "z", "delay", "priority")) tick.putInt(field, 0);
            ListTag ticks = new ListTag();
            ticks.add(tick);
            raw.put(lane, ticks);
        }
        long key = CubeKey.pack(0, 0, 0), neighbor = CubeKey.pack(1, 0, 0);
        CubeStorage first = new CubeStorage(dir);
        first.put(key, raw);
        first.close();
        SavedCubeTicks reader = new SavedCubeTicks();
        for (int reopen = 0; reopen < 2; reopen++) {
            CubeStorage storage = new CubeStorage(dir);
            storage.read(key, saved -> {
                assertTrue(codec.read(key, saved, true).partial());
                return reader.read(key, saved);
            }, SavedCubeTicks::patch);
            storage.retainRaw(key);
            assertThrows(java.io.IOException.class, () -> storage.put(key, new CompoundTag()));
            storage.put(neighbor, inventory);
            storage.close();
        }
        assertEquals(2L, reader.counts().get("unknown or empty type"));
        CubeStorage restored = new CubeStorage(dir);
        assertEquals(original, restored.read(key));
        assertEquals(inventory, restored.read(neighbor));
        restored.close();
    }
}
