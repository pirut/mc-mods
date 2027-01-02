package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.machine.Txt;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Choosing what a tag or a radio asks for. The first 18 slots hold pictures, not items: clicking one with an item in the pointer's hand sets
 * it, a right click clears it. Then the radio's bin, whose 9 slots are real, and the player's own.
 */
public final class WishMenu extends AbstractContainerMenu {
    private static final int ON = Wishes.SIZE;

    public final WishKind kind;
    private final Container pictures, bin;
    private final ContainerData data;
    /** Server only. */
    @Nullable
    private final Wishes wishes;
    private final Predicate<Player> valid;

    /** Numbers in the data: an amount for each place, {@link #ON}, and a price for each place. */
    private static final int NUMBERS = ON + 1 + Wishes.SIZE;
    /** In place of a price: nobody has any, and no tower reaches this. Prices begin after that. */
    private static final int NOWHERE = 1, TOO_FAR = 2, PRICES = 3;

    /** Client. */
    public WishMenu(WishKind kind, int id, Inventory inventory) {
        this(kind, id, inventory, new SimpleContainer(Wishes.SIZE), null, new SimpleContainer(Radios.BIN), new SimpleContainerData(NUMBERS), p -> true);
    }

    /** Server. {@code price}: about what one of an item costs to have it brought here, as from {@link DroneLevel#quote}. */
    WishMenu(WishKind kind, int id, Inventory inventory, Wishes wishes, @Nullable Container bin, ToIntFunction<ItemStack> price, Predicate<Player> valid) {
        this(kind, id, inventory, wishes, wishes, bin, new ContainerData() {
            private final int[] prices = new int[Wishes.SIZE];
            private long asked = Long.MIN_VALUE;

            @Override
            public int get(int i) {
                if (i <= ON) return i == ON ? wishes.on() ? 1 : 0 : wishes.amount(i);
                long now = inventory.player.level().getGameTime();
                if (kind.amounts && (asked == Long.MIN_VALUE || Math.abs(now - asked) >= 10)) {
                    asked = now;
                    for (int k = 0; k < prices.length; k++) {
                        int p = wishes.getItem(k).isEmpty() ? 0 : price.applyAsInt(wishes.getItem(k));
                        prices[k] = wishes.getItem(k).isEmpty() ? 0 : p == -1 ? NOWHERE : p < 0 ? TOO_FAR : Math.min(32_000, PRICES + p);
                    }
                }
                return prices[i - ON - 1];
            }

            @Override
            public void set(int i, int value) {}

            @Override
            public int getCount() {
                return NUMBERS;
            }
        }, valid);
    }

    private WishMenu(WishKind kind, int id, Inventory inventory, Container pictures, @Nullable Wishes wishes, @Nullable Container bin, ContainerData data, Predicate<Player> valid) {
        super(DroneContent.wishes(kind), id);
        this.kind = kind;
        this.pictures = pictures;
        this.wishes = wishes;
        this.bin = bin;
        this.data = data;
        this.valid = valid;
        if (kind.items) {
            for (int i = 0; i < Wishes.SIZE; i++) addSlot(new Picture(pictures, i, WishKind.GRID_X + i % 9 * 18, WishKind.GRID_Y + i / 9 * 18));
        }
        if (kind == WishKind.PLAYER && bin != null) for (int i = 0; i < Radios.BIN; i++) addSlot(new Plain(bin, i, 8 + i * 18, kind.binY()));
        int y = kind.inventoryY();
        for (int row = 0; row < 3; row++) for (int c = 0; c < 9; c++) addSlot(new Plain(inventory, 9 + row * 9 + c, 8 + c * 18, y + row * 18));
        for (int c = 0; c < 9; c++) addSlot(new Plain(inventory, c, 8 + c * 18, y + 58));
        addDataSlots(data);
    }

    /** How many of the first slots are only pictures. */
    public int pictures() {
        return kind.items ? Wishes.SIZE : 0;
    }

    public int amount(int i) {
        return data.get(i) & 0xFFFF;
    }

    /** The same as a number; 0 while it isn't known, or can't be had. */
    public int costs(int i) {
        return Math.max(0, data.get(ON + 1 + i) - PRICES);
    }

    /** What one piece of what is wanted in a place costs by drone, in words; null while that isn't known. */
    @Nullable
    public Component price(int i) {
        int p = data.get(ON + 1 + i);
        return p == 0 ? null : p == NOWHERE ? Txt.of("wish.nowhere", "No supply chest has any") : p == TOO_FAR ? Txt.of("wish.too_far", "No Drone Tower reaches this")
                : Txt.of("wish.price", "Each costs about %s power", p - PRICES);
    }

    public boolean on() {
        return data.get(ON) != 0;
    }

    // ------------------------------------------------------------------ from the client

    void amount(int i, int n) {
        if (wishes == null || !kind.amounts || i < 0 || i >= Wishes.SIZE || wishes.getItem(i).isEmpty()) return;
        wishes.set(i, n <= 0 ? ItemStack.EMPTY : wishes.getItem(i), n);
    }

    /** One of these was dragged there out of a list: a full stack, as nobody held any. */
    void picture(int i, ItemStack item) {
        if (wishes != null && i >= 0 && i < pictures() && !item.isEmpty()) wishes.set(i, item, item.getMaxStackSize());
    }

    void flip() {
        if (wishes != null && kind == WishKind.SUPPLY) wishes.on(!wishes.on());
    }

    // ------------------------------------------------------------------ clicks

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot < 0 || slot >= pictures()) {
            super.clicked(slot, button, type, player);
            return;
        }
        // The client only waits for the answer: there is nothing of the player's at stake
        if (wishes == null) return;
        ItemStack held = getCarried();
        boolean clear = button == 1 && type == ClickType.PICKUP || type == ClickType.QUICK_MOVE || type == ClickType.THROW;
        if (type == ClickType.SWAP) {
            ItemStack s = button >= 0 && button < 9 ? player.getInventory().getItem(button) : ItemStack.EMPTY;
            if (!s.isEmpty()) wishes.set(slot, s, s.getCount());
        } else if (clear) {
            wishes.set(slot, ItemStack.EMPTY, 0);
        } else if (!held.isEmpty() && type == ClickType.PICKUP) {
            wishes.set(slot, held, held.getCount());
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (index < pictures() || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        int own = pictures() + (kind == WishKind.PLAYER && bin != null ? Radios.BIN : 0);
        if (own > pictures()) {
            // The radio: between the bin and the pockets
            if (index < own ? !moveItemStackTo(stack, own, slots.size(), true) : !moveItemStackTo(stack, pictures(), own, false)) return ItemStack.EMPTY;
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
            else slot.setChanged();
            return stack.getCount() == before.getCount() ? ItemStack.EMPTY : before;
        }
        // Anywhere else there is nothing to move into: ask for some of it
        if (kind.items && wishes != null) wishes.add(stack);
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !(slot instanceof Picture);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return !(slot instanceof Picture);
    }

    @Override
    public boolean stillValid(Player player) {
        return valid.test(player);
    }

    /** The screen marks the slot under the pointer itself. */
    private static class Plain extends Slot {
        Plain(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean isHighlightable() {
            return false;
        }
    }

    private static final class Picture extends Plain {
        Picture(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }
}
