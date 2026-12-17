package io.github.pirut.microcosm;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A banner or Field Lantern's center in normal blocks. The ray remembers the spot after removal. */
public record Waymark(ResourceKey<Level> dimension, double x, double y, double z, DyeColor color) {
    private static final String KEY = "microcosm:waymark";
    private static final ResourceLocation FIELD_LANTERN = Microcosm.id("field_lantern");

    static @Nullable DyeColor lanternColor(ResourceLocation blockId) {
        return FIELD_LANTERN.equals(blockId) ? DyeColor.ORANGE : null;
    }

    static @Nullable Waymark at(Slots slots, BlockPos pos, DyeColor color) {
        Slots.Slot slot = slots.atReal(pos.getX(), pos.getZ());
        if (slot == null || pos.getY() < Slots.FLOOR || pos.getY() >= Slots.FLOOR + Slots.SPAN_Y * MicroSpace.SCALE
                || !MicroSpace.covers(slot.normalX(pos.getX()), slot.normalY(pos.getY()), slot.normalZ(pos.getZ()))) return null;
        return new Waymark(Level.OVERWORLD, slot.toNormalX(pos.getX() + 0.5), slot.toNormalY(pos.getY() + 0.5),
                slot.toNormalZ(pos.getZ() + 0.5), color);
    }

    public static @Nullable Waymark read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(KEY)) return null;
        CompoundTag tag = data.copyTag().getCompound(KEY);
        if (!Level.OVERWORLD.location().toString().equals(tag.getString("dimension"))
                || !tag.contains("x", Tag.TAG_DOUBLE) || !tag.contains("y", Tag.TAG_DOUBLE)
                || !tag.contains("z", Tag.TAG_DOUBLE)) return null;
        DyeColor color = DyeColor.byName(tag.getString("color"), null);
        double x = tag.getDouble("x"), y = tag.getDouble("y"), z = tag.getDouble("z");
        if (color == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !MicroSpace.covers((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z))) return null;
        return new Waymark(Level.OVERWORLD, x, y, z, color);
    }

    String toggle(ItemStack stack) {
        Waymark previous = read(stack);
        if (equals(previous)) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.remove(KEY));
            return "microcosm.waymark.cleared";
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", dimension.location().toString());
        tag.putDouble("x", x);
        tag.putDouble("y", y);
        tag.putDouble("z", z);
        tag.putString("color", color.getName());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.put(KEY, tag));
        return previous == null ? "microcosm.waymark.marked" : "microcosm.waymark.replaced";
    }

    /** Vector in the holder's blocks. Even adjacent sectors may be stored millions of blocks apart. */
    public @Nullable Vec3 offset(ResourceKey<Level> here, Vec3 holder, Slots slots) {
        if (!dimension.equals(here)) return null;
        if (!MicroSpace.inZone(holder.x, holder.z)) return new Vec3(x, y, z).subtract(holder);
        Slots.Slot slot = slots.atReal((int) Math.floor(holder.x), (int) Math.floor(holder.z));
        if (slot == null) return null;
        return new Vec3(x - slot.toNormalX(holder.x), y - slot.toNormalY(holder.y),
                z - slot.toNormalZ(holder.z)).scale(MicroSpace.SCALE);
    }
}
