package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.world.PlateHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** The tuning plates of a machine, as the slots on its screen want them: one plate to a slot. */
record PlateBox(PlateHolder of) implements Container {
    /** Null if that holds no plates. */
    @Nullable
    static PlateBox of(Object machine) {
        return machine instanceof PlateHolder holder && holder.plateSlots() > 0 ? new PlateBox(holder) : null;
    }

    static boolean isPlate(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals(Clamorworks.MOD_ID) && Plate.byId(id.getPath()) != null;
    }

    @Override
    public int getContainerSize() {
        return of.plateSlots();
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < of.plateSlots(); i++) if (!of.plate(i).isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return of.plate(slot);
    }

    /** There is only ever one in a slot. */
    @Override
    public ItemStack removeItem(int slot, int amount) {
        return amount <= 0 ? ItemStack.EMPTY : removeItemNoUpdate(slot);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack had = of.plate(slot);
        if (!had.isEmpty()) of.setPlate(slot, ItemStack.EMPTY);
        return had;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        of.setPlate(slot, stack);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return isPlate(stack);
    }

    /** {@link PlateHolder#setPlate} sees to that. */
    @Override
    public void setChanged() {}

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        for (int i = 0; i < of.plateSlots(); i++) of.setPlate(i, ItemStack.EMPTY);
    }
}
