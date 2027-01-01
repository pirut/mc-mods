package io.github.pirut.clamorworks.drone;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** A Drone Tower's slots (only drones go in), and how its net is doing. */
public final class TowerMenu extends AbstractContainerMenu {
    public static final int COLUMNS = 6, HEIGHT = 206, INVENTORY_Y = 124;

    private final Container box;
    private final ContainerData data;

    /** Client. */
    public TowerMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(TowerBlockEntity.SLOTS), new SimpleContainerData(TowerBlockEntity.DATA_SIZE));
    }

    /** Server. */
    TowerMenu(int id, Inventory inventory, TowerBlockEntity tower) {
        this(id, inventory, tower, tower.data);
    }

    private TowerMenu(int id, Inventory inventory, Container box, ContainerData data) {
        super(DroneContent.TOWER_MENU.get(), id);
        this.box = box;
        this.data = data;
        for (int i = 0; i < TowerBlockEntity.SLOTS; i++) addSlot(new Bed(box, i, 8 + i % COLUMNS * 18, 20 + i / COLUMNS * 18));
        for (int row = 0; row < 3; row++) for (int c = 0; c < 9; c++) addSlot(new Plain(inventory, 9 + row * 9 + c, 8 + c * 18, INVENTORY_Y + row * 18));
        for (int c = 0; c < 9; c++) addSlot(new Plain(inventory, c, 8 + c * 18, INVENTORY_Y + 58));
        addDataSlots(data);
    }

    // ------------------------------------------------------------------ what the screen reads

    private int number(int i) {
        return data.get(i) & 0xFFFF;
    }

    public boolean wired() {
        return data.get(TowerBlockEntity.D_POWER) >= 0;
    }

    /** 0..1 */
    public float power() {
        return Math.max(0, data.get(TowerBlockEntity.D_POWER)) / 1000f;
    }

    public int resting(boolean builders) {
        return number(builders ? TowerBlockEntity.D_REST_B : TowerBlockEntity.D_REST_C);
    }

    public int flying(boolean builders) {
        return number(builders ? TowerBlockEntity.D_FLY_B : TowerBlockEntity.D_FLY_C);
    }

    /** Deliveries waiting for a drone. */
    public int waiting() {
        return number(TowerBlockEntity.D_WAITING);
    }

    /** Blocks to work on. */
    public int sites() {
        return number(TowerBlockEntity.D_SITES);
    }

    public int charging() {
        return number(TowerBlockEntity.D_PADS);
    }

    public int queued() {
        return number(TowerBlockEntity.D_QUEUE);
    }

    public int towers() {
        return number(TowerBlockEntity.D_TOWERS);
    }

    public int chests() {
        return number(TowerBlockEntity.D_CHESTS);
    }

    public boolean noStore() {
        return number(TowerBlockEntity.D_NO_STORE) != 0;
    }

    /** Power the whole net draws. */
    public int draw() {
        return number(TowerBlockEntity.D_DRAW);
    }

    /** Power a piece took that was brought lately; 0 if nothing was. */
    public int each() {
        return number(TowerBlockEntity.D_EACH);
    }

    /** What goes the same way all the time and should be on a belt, or a train if it is {@link #far}: AIR for nothing. */
    public Item habit() {
        return Item.byId(number(TowerBlockEntity.D_HABIT));
    }

    public boolean far() {
        return number(TowerBlockEntity.D_HABIT_FAR) != 0;
    }

    /** {@link #habit} in numbers, and what would be better. */
    public List<Component> habitNote() {
        return DroneLevel.note(habit(), number(TowerBlockEntity.D_HABIT_RATE), number(TowerBlockEntity.D_HABIT_POWER), far());
    }

    /** What the net is short of: EMPTY from the first that isn't there. */
    public ItemStack shortOf(int i) {
        int id = i < TowerBlockEntity.SHORTS ? number(TowerBlockEntity.D_SHORT + 2 * i) : 0;
        return id == 0 ? ItemStack.EMPTY : new ItemStack(Item.byId(id));
    }

    public int shortBy(int i) {
        return number(TowerBlockEntity.D_SHORT + 2 * i + 1);
    }

    // ------------------------------------------------------------------ vanilla's side

    @Override
    public boolean stillValid(Player player) {
        return box.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        int own = TowerBlockEntity.SLOTS, hotbar = own + 27;
        boolean moved = index < own ? moveItemStackTo(stack, own, own + 36, true)
                : TowerBlockEntity.kind(stack) != null && moveItemStackTo(stack, 0, own, false)
                || (index < hotbar ? moveItemStackTo(stack, hotbar, hotbar + 9, false) : moveItemStackTo(stack, own, hotbar, false));
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return before;
    }

    private static class Plain extends Slot {
        Plain(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean isHighlightable() {
            return false;
        }
    }

    private static final class Bed extends Plain {
        Bed(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return TowerBlockEntity.kind(stack) != null;
        }
    }
}
