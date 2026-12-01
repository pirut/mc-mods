package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisNbtTranslator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AxisNbtTranslatorTest {
    @Test
    void translatesBlockEntityPositionsWithoutMutatingSource() {
        CompoundTag gateway = new CompoundTag();
        gateway.putString("id", "minecraft:end_gateway");
        gateway.putInt("x", 96);
        gateway.putInt("y", 75);
        gateway.putInt("z", 0);
        gateway.putIntArray("exit_portal", new int[]{100, 50, 0});

        CompoundTag shifted = AxisNbtTranslator.translateBlockEntity(gateway, AxisBands.END_OFFSET);
        assertEquals(715, shifted.getInt("y"));
        assertArrayEquals(new int[]{100, 690, 0}, shifted.getIntArray("exit_portal"));
        // Source must stay untouched (detached).
        assertEquals(75, gateway.getInt("y"));
        assertArrayEquals(new int[]{100, 50, 0}, gateway.getIntArray("exit_portal"));

        CompoundTag dummy = new CompoundTag();
        dummy.putString("id", "DUMMY");
        dummy.putInt("x", 10);
        dummy.putInt("y", 40);
        dummy.putInt("z", 12);
        CompoundTag shiftedDummy = AxisNbtTranslator.translateBlockEntity(dummy, AxisBands.NETHER_OFFSET);
        assertEquals("DUMMY", shiftedDummy.getString("id"));
        assertEquals(-360, shiftedDummy.getInt("y"));
    }

    @Test
    void translatesEntityAndPassengersRecursively() {
        CompoundTag frame = new CompoundTag();
        frame.putString("id", "minecraft:item_frame");
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(12.5));
        pos.add(DoubleTag.valueOf(68.5));
        pos.add(DoubleTag.valueOf(-4.5));
        frame.put("Pos", pos);
        frame.putInt("TileX", 12);
        frame.putInt("TileY", 68);
        frame.putInt("TileZ", -5);
        frame.putIntArray("leash", new int[]{12, 69, -5});

        CompoundTag passenger = new CompoundTag();
        passenger.putString("id", "minecraft:vex");
        ListTag pPos = new ListTag();
        pPos.add(DoubleTag.valueOf(12.5));
        pPos.add(DoubleTag.valueOf(69.5));
        pPos.add(DoubleTag.valueOf(-4.5));
        passenger.put("Pos", pPos);
        passenger.putInt("BoundY", 70);
        passenger.putInt("SleepingY", 68);
        passenger.putIntArray("beam_target", new int[]{0, 128, 0});
        ListTag passengers = new ListTag();
        passengers.add(passenger);
        frame.put("Passengers", passengers);

        CompoundTag shifted = AxisNbtTranslator.translateEntity(frame, AxisBands.END_OFFSET);
        assertEquals(708.5, shifted.getList("Pos", Tag.TAG_DOUBLE).getDouble(1), 1.0E-6);
        assertEquals(708, shifted.getInt("TileY"));
        assertArrayEquals(new int[]{12, 709, -5}, shifted.getIntArray("leash"));

        CompoundTag shiftedPassenger = shifted.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(709.5, shiftedPassenger.getList("Pos", Tag.TAG_DOUBLE).getDouble(1), 1.0E-6);
        assertEquals(710, shiftedPassenger.getInt("BoundY"));
        assertEquals(708, shiftedPassenger.getInt("SleepingY"));
        assertArrayEquals(new int[]{0, 768, 0}, shiftedPassenger.getIntArray("beam_target"));

        // Source untouched.
        assertEquals(68, frame.getInt("TileY"));
        assertEquals(70, frame.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0).getInt("BoundY"));
    }

    @Test
    void translatesBastionBruteHomeGlobalPosOnceAndRewritesOverworldMemories() {
        // S2: Vanilla bastion brute Brain.memories.minecraft:home.value is a GlobalPos in minecraft:the_nether.
        CompoundTag brute = new CompoundTag();
        brute.putString("id", "minecraft:piglin_brute");
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(128.5));
        pos.add(DoubleTag.valueOf(64.0));
        pos.add(DoubleTag.valueOf(-42.5));
        brute.put("Pos", pos);

        CompoundTag homeValue = new CompoundTag();
        homeValue.putString("dimension", "minecraft:the_nether");
        homeValue.putIntArray("pos", new int[]{128, 64, -43});
        CompoundTag homeMem = new CompoundTag();
        homeMem.put("value", homeValue);

        CompoundTag customValue = new CompoundTag();
        customValue.putString("dimension", "example:custom_dim");
        customValue.putIntArray("pos", new int[]{1, 2, 3});
        CompoundTag customMem = new CompoundTag();
        customMem.put("value", customValue);

        CompoundTag memories = new CompoundTag();
        memories.put("minecraft:home", homeMem);
        memories.put("example:other", customMem);
        CompoundTag brain = new CompoundTag();
        brain.put("memories", memories);
        brute.put("Brain", brain);

        CompoundTag translated = AxisNbtTranslator.translateEntity(brute, AxisBands.NETHER_OFFSET);
        CompoundTag translatedHome = translated.getCompound("Brain").getCompound("memories")
                .getCompound("minecraft:home").getCompound("value");
        assertEquals("axismundi:world", translatedHome.getString("dimension"));
        assertArrayEquals(new int[]{128, -336, -43}, translatedHome.getIntArray("pos"));

        // Non-source dimension GlobalPos stays untouched.
        CompoundTag translatedCustom = translated.getCompound("Brain").getCompound("memories")
                .getCompound("example:other").getCompound("value");
        assertEquals("example:custom_dim", translatedCustom.getString("dimension"));
        assertArrayEquals(new int[]{1, 2, 3}, translatedCustom.getIntArray("pos"));

        // Source tag stays completely unmutated.
        assertEquals("minecraft:the_nether", homeValue.getString("dimension"));
        assertArrayEquals(new int[]{128, 64, -43}, homeValue.getIntArray("pos"));

        // Idempotent: a second pass must NOT shift the already-translated GlobalPos a second time.
        CompoundTag secondPass = AxisNbtTranslator.translateEntity(translated, AxisBands.NETHER_OFFSET);
        CompoundTag secondHome = secondPass.getCompound("Brain").getCompound("memories")
                .getCompound("minecraft:home").getCompound("value");
        assertEquals("axismundi:world", secondHome.getString("dimension"));
        assertArrayEquals(new int[]{128, -336, -43}, secondHome.getIntArray("pos"));

        // Overworld villager (dy == 0) must still rewrite minecraft:overworld -> axismundi:world (including list memories).
        CompoundTag villager = new CompoundTag();
        villager.putString("id", "minecraft:villager");
        CompoundTag vHomeVal = new CompoundTag();
        vHomeVal.putString("dimension", "minecraft:overworld");
        vHomeVal.putIntArray("pos", new int[]{10, 72, 20});
        CompoundTag vHome = new CompoundTag();
        vHome.put("value", vHomeVal);
        ListTag secondaryList = new ListTag();
        CompoundTag secVal = new CompoundTag();
        secVal.putString("dimension", "minecraft:overworld");
        secVal.putIntArray("pos", new int[]{14, 71, 22});
        secondaryList.add(secVal);
        CompoundTag vSec = new CompoundTag();
        vSec.put("value", secondaryList);
        CompoundTag vMems = new CompoundTag();
        vMems.put("minecraft:home", vHome);
        vMems.put("minecraft:secondary_job_site", vSec);
        CompoundTag vBrain = new CompoundTag();
        vBrain.put("memories", vMems);
        villager.put("Brain", vBrain);

        CompoundTag translatedVillager = AxisNbtTranslator.translateEntity(villager, AxisBands.OVERWORLD_OFFSET);
        CompoundTag tvHome = translatedVillager.getCompound("Brain").getCompound("memories")
                .getCompound("minecraft:home").getCompound("value");
        assertEquals("axismundi:world", tvHome.getString("dimension"));
        assertArrayEquals(new int[]{10, 72, 20}, tvHome.getIntArray("pos"));
        CompoundTag tvSec0 = translatedVillager.getCompound("Brain").getCompound("memories")
                .getCompound("minecraft:secondary_job_site").getList("value", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals("axismundi:world", tvSec0.getString("dimension"));
        assertArrayEquals(new int[]{14, 71, 22}, tvSec0.getIntArray("pos"));
    }
}
