package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WaymarkTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void consumeTheBannerEvenWhenTheClientHasNoSlotMap() {
        Slots slots = new Slots(null);
        Slots.Slot slot = slots.give(1, 64, 1);
        BlockPos pos = new BlockPos(slot.originX(), 0, slot.originZ());
        ItemStack ray = new ItemStack(Items.SPYGLASS);
        List<String> messages = new ArrayList<>();
        assertEquals(InteractionResult.SUCCESS, ShrinkRayItem.useBanner(true, Blocks.RED_BANNER, pos, ray, null, messages::add));
        assertEquals(InteractionResult.SUCCESS, ShrinkRayItem.useBanner(true, Blocks.RED_WALL_BANNER, pos, ray, slots, messages::add));
        Slots missing = new Slots(null);
        assertEquals(InteractionResult.CONSUME, ShrinkRayItem.useBanner(false, Blocks.RED_BANNER, pos, ray, missing, messages::add));
        assertEquals(0, missing.version());
        assertEquals(InteractionResult.PASS, ShrinkRayItem.useBanner(false, Blocks.DIRT, pos, ray, slots, messages::add));
        assertTrue(messages.isEmpty());
        assertNull(Waymark.read(ray));
    }

    @Test void fieldLanternConsumesUseEvenWithoutASlotMap() {
        DyeColor lantern = Waymark.lanternColor(ResourceLocation.parse("microcosm:field_lantern"));
        assertEquals(DyeColor.ORANGE, lantern);
        assertNull(Waymark.lanternColor(ResourceLocation.parse("other:field_lantern")));
        ItemStack ray = new ItemStack(Items.SPYGLASS);
        List<String> messages = new ArrayList<>();
        Slots slots = new Slots(null);
        Slots.Slot slot = slots.give(1, 64, 1);
        BlockPos pos = new BlockPos(slot.originX(), 0, slot.originZ());
        assertEquals(InteractionResult.PASS, ShrinkRayItem.useBanner(true, Blocks.LANTERN, pos, ray, null, messages::add));
        assertEquals(InteractionResult.SUCCESS, ShrinkRayItem.useMarker(true, lantern, pos, ray, null, messages::add));
        assertEquals(InteractionResult.SUCCESS, ShrinkRayItem.useMarker(true, lantern, pos, ray, slots, messages::add));
        assertEquals(InteractionResult.CONSUME, ShrinkRayItem.useMarker(false, lantern, pos, ray, null, messages::add));
        Slots missing = new Slots(null);
        assertEquals(InteractionResult.CONSUME, ShrinkRayItem.useMarker(false, lantern, pos, ray, missing, messages::add));
        assertEquals(0, missing.version());
        assertTrue(messages.isEmpty());
        assertNull(Waymark.read(ray));
    }

    @Test void lanternAndBannerShareOneSavedMark() {
        DyeColor lantern = Waymark.lanternColor(ResourceLocation.parse("microcosm:field_lantern"));
        Slots slots = new Slots(null);
        Slots.Slot slot = slots.give(-1, 64, 1);
        BlockPos pos = BlockPos.containing(slot.toRealX(-1), slot.toRealY(64), slot.toRealZ(1));
        ItemStack ray = new ItemStack(Items.SPYGLASS);
        CustomData.update(DataComponents.CUSTOM_DATA, ray, data -> data.putInt("unrelated", 42));
        List<String> messages = new ArrayList<>();
        assertEquals(InteractionResult.CONSUME, ShrinkRayItem.useMarker(false, lantern, pos, ray, slots, messages::add));
        var registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        ItemStack saved = ItemStack.parse(registry, ray.save(registry)).orElseThrow();
        double half = 0.5 / MicroSpace.SCALE;
        Waymark camp = new Waymark(Level.OVERWORLD, -1 + half, 64 + half, 1 + half, DyeColor.ORANGE);
        assertEquals(camp, Waymark.read(saved));
        ShrinkRayItem.useBanner(false, Blocks.BLUE_WALL_BANNER, pos.east(), saved, slots, messages::add);
        assertEquals(Waymark.at(slots, pos.east(), DyeColor.BLUE), Waymark.read(saved));
        ShrinkRayItem.useMarker(false, lantern, pos, saved, slots, messages::add);
        assertEquals(camp, Waymark.read(saved));
        ShrinkRayItem.useMarker(false, lantern, pos, saved, slots, messages::add);
        assertNull(Waymark.read(saved));
        assertEquals(42, saved.get(DataComponents.CUSTOM_DATA).copyTag().getInt("unrelated"));
        assertEquals(List.of("microcosm.waymark.marked", "microcosm.waymark.replaced",
                "microcosm.waymark.replaced", "microcosm.waymark.cleared"), messages);
    }

    @Test void markReplaceClearAndTradeRetainUnrelatedDataAndExactNegativeCoordinates() {
        Slots slots = new Slots(null);
        Slots.Slot slot = slots.give(-24_000_011, -259, -1);
        BlockPos pos = BlockPos.containing(slot.toRealX(-24_000_011), slot.toRealY(-259), slot.toRealZ(-1));
        ItemStack ray = new ItemStack(Items.SPYGLASS);
        CustomData.update(DataComponents.CUSTOM_DATA, ray, data -> data.putInt("unrelated", 42));
        List<String> messages = new ArrayList<>();
        assertEquals(InteractionResult.CONSUME, ShrinkRayItem.useBanner(false, Blocks.BLUE_BANNER, pos, ray, slots, messages::add));
        double half = 0.5 / MicroSpace.SCALE;
        Waymark first = new Waymark(Level.OVERWORLD, -24_000_011 + half, -259 + half, -1 + half, DyeColor.BLUE);
        assertEquals(first, Waymark.read(ray));
        assertEquals(new Vec3(half, half, half), first.offset(Level.OVERWORLD, new Vec3(-24_000_011, -259, -1), slots));
        var registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        ItemStack traded = ItemStack.parse(registry, ray.save(registry)).orElseThrow();
        assertEquals(first, Waymark.read(traded));
        ShrinkRayItem.useBanner(false, Blocks.CYAN_WALL_BANNER, pos.east(), traded, slots, messages::add);
        assertEquals(new Waymark(Level.OVERWORLD, first.x() + 2 * half, first.y(), first.z(), DyeColor.CYAN), Waymark.read(traded));
        ShrinkRayItem.useBanner(false, Blocks.CYAN_WALL_BANNER, pos.east(), traded, slots, messages::add);
        assertNull(Waymark.read(traded));
        assertEquals(42, traded.get(DataComponents.CUSTOM_DATA).copyTag().getInt("unrelated"));
        assertEquals(first, Waymark.read(ray));
        assertEquals(List.of("microcosm.waymark.marked", "microcosm.waymark.replaced", "microcosm.waymark.cleared"), messages);
    }

    @Test void aStepEastIsOneTinyBlockAcrossJoinedAndSeparatedSlots() {
        int westIndex = Slots.cell(112, -2);
        for (int eastIndex : new int[]{Slots.cell(113, -2), Slots.cell(175, 3)}) {
            Slots slots = new Slots(null);
            slots.told(new int[]{westIndex, -1, 0, 0, eastIndex, 0, 0, 0});
            Slots.Slot west = slots.of(-1, 64, 0), east = slots.of(0, 64, 0);
            Vec3 holder = new Vec3(west.originX() + Slots.SIZE - 0.5, -1.5, west.originZ() + 4.5);
            Waymark mark = Waymark.at(slots, new BlockPos(east.originX(), 0, east.originZ() + 7), DyeColor.LIME);
            assertNotNull(mark);
            assertEquals(new Vec3(1, 2, 3), mark.offset(Level.OVERWORLD, holder, slots));
            assertNull(mark.offset(Level.NETHER, holder, slots));
            assertNull(mark.offset(Level.END, Vec3.ZERO, slots));
            slots.forget();
            assertNull(mark.offset(Level.OVERWORLD, holder, slots));
        }
    }

    @Test void rejectMalformedPinsAndCoordinatesOutsideTheBuildableSpace() {
        Slots slots = new Slots(null);
        Slots.Slot slot = slots.give(0, MicroSpace.PLACE_MAX_Y, 0);
        BlockPos top = BlockPos.containing(slot.originX(), slot.toRealY(MicroSpace.PLACE_MAX_Y + 1) - 1, slot.originZ());
        assertNull(Waymark.at(slots, top.above(), DyeColor.RED));
        assertNull(Waymark.at(slots, top.atY(Slots.FLOOR - 1), DyeColor.RED));
        ItemStack ray = new ItemStack(Items.SPYGLASS);
        Waymark.at(slots, top, DyeColor.RED).toggle(ray);
        assertNotNull(Waymark.read(ray));
        for (Consumer<CompoundTag> corrupt : List.<Consumer<CompoundTag>>of(
                tag -> tag.remove("x"), tag -> tag.putFloat("z", 0), tag -> tag.putDouble("x", Double.NaN),
                tag -> tag.putDouble("z", Double.POSITIVE_INFINITY), tag -> tag.putDouble("x", 30_000_000),
                tag -> tag.putDouble("y", -2048.01), tag -> tag.putDouble("y", 2048),
                tag -> tag.putString("color", "bogus"), tag -> tag.putString("dimension", "minecraft:the_end"))) {
            ItemStack copy = ray.copy();
            CustomData.update(DataComponents.CUSTOM_DATA, copy, data -> corrupt.accept(data.getCompound("microcosm:waymark")));
            assertNull(Waymark.read(copy));
        }
    }
}
