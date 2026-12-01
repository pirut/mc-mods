package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SavedCubeTicksTest {
    @BeforeAll static void boot() { SaveTestRegistries.biomes(); }

    private static CompoundTag legacy(String type, int y) {
        CompoundTag entry = new CompoundTag();
        entry.putString("id", type);
        entry.putInt("x", 0);
        entry.putInt("y", y);
        entry.putInt("z", -1);
        entry.putInt("delay", 3);
        entry.putInt("priority", TickPriority.HIGH.getValue());
        return entry;
    }

    @Test void cleanLegacyListsStayRawAndTheSavedOwnerSurvivesAnotherDimensionDefault() {
        CompoundTag cube = new CompoundTag();
        ListTag ticks = new ListTag();
        ticks.add(legacy("minecraft:sand", 1600));
        cube.put("block_ticks", ticks);
        var reader = new SavedCubeTicks();
        var owed = reader.read(CubeKey.pack(0, 100, -1), cube);
        var owner = CubicDimension.TickOwnership.CUBE.resolve(cube);
        assertSame(cube, SavedCubeTicks.patch(cube, owed, owner));
        assertFalse(cube.contains(CubicDimension.TickOwnership.FIELD));
        CompoundTag next = new CompoundTag();
        next.put("extras", owed.save());
        owner.write(next);
        assertEquals(owner, CubicDimension.TickOwnership.CARRIER.resolve(next));
        assertEquals(owed.blockTicks(), reader.read(CubeKey.pack(0, 100, -1), next).blockTicks());
        next.putString(CubicDimension.TickOwnership.FIELD, "unrecognized");
        assertThrows(IllegalArgumentException.class, () -> owner.resolve(next));
    }

    @Test void mixedLanesKeepOrderAndDuplicatesAtCubicHeights() {
        for (int y : new int[]{3205, -1020}) {
            SavedCubeTicks reader = new SavedCubeTicks();
            long key = CubeKey.pack(0, y >> 4, -1);
            CompoundTag cube = new CompoundTag();
            assertNull(reader.read(key, cube));
            ListTag blocks = new ListTag();
            blocks.add(legacy("minecraft:sand", y));
            blocks.add(legacy("minecraft:gravel", y));
            blocks.add(legacy("minecraft:sand", y));
            cube.put("block_ticks", blocks);
            CubeExtras nativeExtras = new CubeExtras();
            BlockPos pos = new BlockPos(0, y, -1);
            SavedTick<net.minecraft.world.level.block.Block> sand = new SavedTick<>(Blocks.SAND, pos, 3, TickPriority.HIGH);
            SavedTick<net.minecraft.world.level.block.Block> gravel = new SavedTick<>(Blocks.GRAVEL, pos, 3, TickPriority.HIGH);
            SavedTick<net.minecraft.world.level.material.Fluid> water = new SavedTick<>(Fluids.WATER, pos, 3, TickPriority.HIGH);
            nativeExtras.fluidTicks().add(water);
            nativeExtras.postProcess(pos);
            cube.put("extras", nativeExtras.save());
            assertEquals(List.of(sand, gravel, sand), reader.read(key, cube).blockTicks());
            nativeExtras.blockTicks().addAll(List.of(sand, gravel, sand));
            cube.put("extras", nativeExtras.save());
            CubeExtras mirror = reader.read(key, cube);
            assertEquals(nativeExtras.blockTicks(), mirror.blockTicks());
            assertEquals(List.of(water), mirror.fluidTicks());
            assertEquals(nativeExtras.postProcess(), mirror.postProcess());
            blocks.remove(0);
            assertThrows(IllegalArgumentException.class, () -> reader.read(key, cube));
        }
    }

    @Test void negativeDelaysMirrorAndMalformedPostProcessFailsTheCube() {
        long key = CubeKey.pack(0, 0, -1);
        CompoundTag cube = new CompoundTag();
        CompoundTag tick = legacy("minecraft:sand", 0);
        tick.putInt("delay", -2);
        ListTag list = new ListTag();
        list.add(tick);
        cube.put("block_ticks", list);
        CubeExtras extras = new CubeExtras();
        extras.blockTicks().add(new SavedTick<>(Blocks.SAND, new BlockPos(0, 0, -1), -1, TickPriority.HIGH));
        CompoundTag nested = extras.save();
        cube.put("extras", nested);
        SavedCubeTicks codec = new SavedCubeTicks();
        assertEquals(0, codec.read(key, cube).blockTicks().getFirst().delay());
        nested.putString("post_process", "invalid");
        assertThrows(IllegalArgumentException.class, () -> codec.validate(key, cube));
    }

    @Test void rejectsBadEntriesIndividuallyAndCountsEveryOccurrence() {
        SavedCubeTicks reader = new SavedCubeTicks();
        CompoundTag cube = new CompoundTag();
        ListTag ticks = new ListTag();
        cube.put("fluid_ticks", ticks);
        for (String id : List.of("missing:fluid", "bad id", "minecraft:empty", "minecraft:water")) ticks.add(legacy(id, 0));
        ticks.add(legacy("minecraft:lava", 16));
        CompoundTag bad = legacy("minecraft:lava", 0);
        bad.putString("x", "0");
        ticks.add(bad);
        long key = CubeKey.pack(0, 0, -1);
        assertEquals(List.of(new SavedTick<>(Fluids.WATER, new BlockPos(0, 0, -1), 3, TickPriority.HIGH)),
                reader.read(key, cube).fluidTicks());
        reader.validate(key, cube);
        assertEquals(5L, reader.counts().values().stream().mapToLong(Long::longValue).sum());
        assertNull(reader.read(CubeKey.pack(1, 0, -1), cube));
        CompoundTag nested = new CompoundTag();
        ListTag nonCompound = new ListTag();
        nonCompound.add(StringTag.valueOf("invalid"));
        nested.put("block_ticks", nonCompound);
        cube.put("extras", nested);
        reader.read(key, cube);
        assertEquals(1L, reader.counts().get("non-compound entry"));
        nested.putInt("fluid_ticks", 0);
        assertThrows(IllegalArgumentException.class, () -> reader.read(key, cube));
    }
}
