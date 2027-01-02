package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.team.Teams;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The slots and numbers behind every machine's screen. Slot order: the machine's (inputs, fuel, outputs), then the
 * player's 27 and the hotbar, then the tuning plates. On the client {@link #machine()} finds the block entity by the position that is sent along.
 */
public final class MachineMenu extends AbstractContainerMenu {
    public final MachineSpec spec;
    private final Container box;
    private final ContainerData data;
    private final int boxSize;
    /** Server only. */
    @Nullable
    private final MachineBlockEntity owner;
    private final Player player;

    /** Client. */
    public MachineMenu(MachineSpec spec, int id, Inventory inventory) {
        this(spec, id, inventory, new SimpleContainer(MachineBlockEntity.slotCount(spec)), new SimpleContainerData(MachineBlockEntity.DATA_SIZE), null);
    }

    /** Server. */
    MachineMenu(int id, Inventory inventory, MachineBlockEntity machine) {
        this(machine.spec(), id, inventory, machine, machine.data, machine);
    }

    private MachineMenu(MachineSpec spec, int id, Inventory inventory, Container box, ContainerData data, @Nullable MachineBlockEntity owner) {
        super(MachineContent.menu(spec), id);
        this.spec = spec;
        this.box = box;
        this.data = data;
        this.owner = owner;
        player = inventory.player;
        boxSize = box.getContainerSize();
        MachineLayout l = MachineLayout.of(spec);
        int slot = 0;
        for (int i = 0; i < spec.inputs(); i++) addSlot(new InputSlot(box, slot++, l.inputs[i][0], l.inputs[i][1]));
        if (spec.fuel()) addSlot(new FuelSlot(box, slot++, l.fuel[0], l.fuel[1]));
        for (int i = 0; i < spec.outputs(); i++) addSlot(new OutputSlot(box, slot++, l.outputs[i][0], l.outputs[i][1]));
        int y = l.inventoryY();
        for (int row = 0; row < 3; row++) {
            for (int c = 0; c < 9; c++) addSlot(new PlainSlot(inventory, 9 + row * 9 + c, 8 + c * 18, y + row * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new PlainSlot(inventory, c, 8 + c * 18, y + 58));
        int plates = plateCount();
        Container holder = owner == null ? null : owner.plates();
        if (holder == null) holder = new SimpleContainer(plates);
        for (int i = 0; i < plates; i++) addSlot(new PlateSlot(holder, i, l.plateAt(i)[0], l.plateAt(i)[1]));
        addDataSlots(data);
    }

    // ------------------------------------------------------------------ what the screen reads

    /** How many slots for tuning plates there are, in the side panel. */
    public int plateCount() {
        return MachineBlockEntity.plateSlots(spec);
    }

    /** Index of the first of them. */
    public int firstPlate() {
        return boxSize + 36;
    }

    /** Index of the first output slot; equal to the number of the machine's slots if it has none. */
    public int firstOutput() {
        return spec.inputs() + (spec.fuel() ? 1 : 0);
    }

    /** The machine, on either side; null on a client that doesn't have it (yet). */
    @Nullable
    public MachineBlockEntity machine() {
        if (owner != null) return owner;
        return player.level().getBlockEntity(pos()) instanceof MachineBlockEntity m && m.spec() == spec ? m : null;
    }

    public BlockPos pos() {
        int x = number(MachineBlockEntity.D_POS) | data.get(MachineBlockEntity.D_POS + 1) << 16;
        int z = number(MachineBlockEntity.D_POS + 3) | data.get(MachineBlockEntity.D_POS + 4) << 16;
        return new BlockPos(x, data.get(MachineBlockEntity.D_POS + 2), z);
    }

    /** Numbers arrive as signed 16 bits. */
    private int number(int i) {
        return data.get(i) & 0xFFFF;
    }

    public float progress() {
        return data.get(MachineBlockEntity.D_PROGRESS) / 1000f;
    }

    /** 0..1: power got, or for engines output drawn. */
    public float power() {
        return Math.max(0, data.get(MachineBlockEntity.D_POWER)) / 1000f;
    }

    public boolean wired() {
        return data.get(MachineBlockEntity.D_POWER) >= 0;
    }

    public Status status() {
        return Status.byOrdinal(data.get(MachineBlockEntity.D_STATUS));
    }

    public int statusArg() {
        return number(MachineBlockEntity.D_ARG);
    }

    /** How much of the burning piece of fuel is left, 0..1. */
    public float burn() {
        return data.get(MachineBlockEntity.D_BURN) / 1000f;
    }

    /** Stored power, or castings in the great bell. */
    public int count() {
        return number(MachineBlockEntity.D_COUNT);
    }

    /** Power the whole network wants, makes and has stored. */
    public int networkDemand() {
        return data.get(MachineBlockEntity.D_DEMAND);
    }

    public int networkSupply() {
        return data.get(MachineBlockEntity.D_SUPPLY);
    }

    public int networkStored() {
        return data.get(MachineBlockEntity.D_BANK);
    }

    /** 0..1, how close the next thing for nothing is. */
    public float bonus() {
        return data.get(MachineBlockEntity.D_BONUS) / 1000f;
    }

    /** In percent, with plates, masts and research: pace, power, extra output, noise. */
    public int pace() {
        return number(MachineBlockEntity.D_PACE);
    }

    public int use() {
        return number(MachineBlockEntity.D_USE);
    }

    public int extra() {
        return number(MachineBlockEntity.D_EXTRA);
    }

    public int noise() {
        return number(MachineBlockEntity.D_NOISE);
    }

    /** A number only this kind of machine has; see {@link Work#dial}. */
    public int dial(int i) {
        return data.get(MachineBlockEntity.D_DIAL + i);
    }

    /** What a tank holds or is for; null for nothing. */
    @Nullable
    public Fluid fluid(int tank) {
        int f = data.get(MachineBlockEntity.D_TANKS + tank * 2) - 1;
        return f < 0 || f >= Fluid.values().length ? null : Fluid.values()[f];
    }

    public int amount(int tank) {
        return data.get(MachineBlockEntity.D_TANKS + tank * 2 + 1);
    }

    @Nullable
    public Recipe recipe() {
        int i = number(MachineBlockEntity.D_RECIPE) - 1;
        if (i + 1 == MachineBlockEntity.CRAFT_RECIPE) return machine() == null ? null : machine().recipe();
        List<Recipe> all = Recipes.all();
        return i < 0 || i >= all.size() ? null : all.get(i);
    }

    // ------------------------------------------------------------------ from the client

    /** A recipe was clicked. Null clears it. */
    void pick(Player by, @Nullable Recipe recipe) {
        if (owner == null || by.getServer() == null || recipe != null && !Teams.research(owner).unlocked(recipe)) return;
        owner.choose(recipe, by);
    }

    /** Null if this isn't a menu of a machine on the server. */
    @Nullable
    MachineBlockEntity owner() {
        return owner;
    }

    // ------------------------------------------------------------------ vanilla's side of a menu

    @Override
    public boolean stillValid(Player player) {
        return box.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        if (index < boxSize || index >= firstPlate()) {
            if (!moveItemStackTo(stack, boxSize, boxSize + 36, true)) return ItemStack.EMPTY;
            slot.onQuickCraft(stack, before);
        } else if (!intoMachine(stack)) {
            // Nothing for the machine: between the inventory and the hotbar, as everywhere
            int hotbar = boxSize + 27;
            if (!(index < hotbar ? moveItemStackTo(stack, hotbar, hotbar + 9, false) : moveItemStackTo(stack, boxSize, hotbar, false))) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return before;
    }

    private boolean intoMachine(ItemStack stack) {
        boolean moved = false;
        for (int i = firstPlate(); i < slots.size() && !stack.isEmpty(); i++) {
            if (slots.get(i).mayPlace(stack)) moved |= moveItemStackTo(stack, i, i + 1, false);
        }
        int fuel = spec.fuel() ? spec.inputs() : -1;
        if (fuel >= 0 && slots.get(fuel).getItem().isEmpty() && slots.get(fuel).mayPlace(stack)) moved = moveItemStackTo(stack, fuel, fuel + 1, false);
        for (int i = 0; i < boxSize && !stack.isEmpty(); i++) {
            if (slots.get(i).mayPlace(stack)) moved |= moveItemStackTo(stack, i, i + 1, false);
        }
        return moved;
    }

    /** The screen marks the slot under the pointer itself, so vanilla's grey veil stays off. */
    private static class PlainSlot extends Slot {
        PlainSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean isHighlightable() {
            return false;
        }
    }

    /** Takes what the machine has a use for. Fabricator slots that the recipe doesn't need aren't there at all. */
    private final class InputSlot extends PlainSlot {
        InputSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            MachineBlockEntity m = machine();
            return m != null && isActive() && m.canPlaceItem(getContainerSlot(), stack);
        }

        @Override
        public boolean isActive() {
            if (spec.category() != Category.CRAFT && spec.category() != Category.CHEM && spec.category() != Category.ECHO && spec.category() != Category.TUNE || hasItem()) return true;
            Recipe r = recipe();
            return r != null && getContainerSlot() < r.in().size();
        }
    }

    private final class PlateSlot extends PlainSlot {
        PlateSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return PlateBox.isPlate(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private static final class FuelSlot extends PlainSlot {
        FuelSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return Fuel.ticks(stack) > 0;
        }
    }

    private final class OutputSlot extends PlainSlot {
        OutputSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean isActive() {
            if (spec.category() != Category.CHEM && spec.category() != Category.ECHO && spec.category() != Category.DEEP || hasItem()) return true;
            Recipe r = recipe();
            return r != null && getContainerSlot() - spec.inputs() < r.out().size();
        }
    }
}
