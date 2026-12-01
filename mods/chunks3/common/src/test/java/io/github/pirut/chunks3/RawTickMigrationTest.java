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
    @Test void unavailableContentsSurviveTickConversionAndTwoReopens(@TempDir Path dir) throws Exception {
        SkylightPolicyTest.registries();
        CubeCodec codec = new CubeCodec(SkylightPolicyTest.biomes);
        LevelChunkSection section = new LevelChunkSection(SkylightPolicyTest.biomes);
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
                assertTrue(codec.read(saved).partial());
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
