package io.github.pirut.clamorworks.gear;

import com.mojang.serialization.Codec;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Sounds;
import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;

/**
 * Plug-ins inside ordinary armour. They are a data component on the piece itself, so they go along into a chest, through an anvil and
 * through the smithing table, where a better material makes the grid larger. Where the piece itself is used up, they come back out of it first.
 */
public final class Plugs {
    public static final Reg<DataComponentType<PlugGrid>> COMPONENT = Reg.of(Registries.DATA_COMPONENT_TYPE, "plugs",
            () -> DataComponentType.<PlugGrid>builder().persistent(Codec.STRING.xmap(PlugGrid::read, PlugGrid::write))
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8.map(PlugGrid::read, PlugGrid::write)).build());

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    static void init() {}

    public static ItemStack worn(Player player, PlugGrid.Piece piece) {
        return player.getItemBySlot(SLOTS[piece.ordinal()]);
    }

    /** Whether there is anything plugged into it. */
    public static boolean has(ItemStack stack) {
        return stack.has(COMPONENT.get());
    }

    public static PlugGrid grid(ItemStack armour) {
        return armour.getOrDefault(COMPONENT.get(), PlugGrid.EMPTY);
    }

    /** Cells of a piece as {across, down}, or null if nothing can be plugged into it. */
    @Nullable
    public static int[] size(ItemStack armour, PlugGrid.Piece piece) {
        if (!(armour.getItem() instanceof ArmorItem a) || a.getEquipmentSlot() != SLOTS[piece.ordinal()]) return null;
        ArmorMaterial m = a.getMaterial().value();
        int tier = PlugGrid.tier(m.getDefense(ArmorItem.Type.CHESTPLATE), m.toughness());
        return new int[]{PlugGrid.width(piece, tier), PlugGrid.height(piece, tier)};
    }

    /** What a stack plugs in, or null. */
    @Nullable
    public static Plug plug(ItemStack stack) {
        return stack.getItem() instanceof PlugItem p ? p.plug : null;
    }

    private static void set(ItemStack armour, PlugGrid grid) {
        if (grid.isEmpty()) armour.remove(COMPONENT.get());
        else armour.set(COMPONENT.get(), grid);
    }

    /**
     * From the plug-in screen: {op, piece, x, y, slot}. put: from a bag slot into a cell; take: what covers a cell back into the bag;
     * flip: switch it on or off.
     */
    static void answer(ServerPlayer player, CompoundTag tag) {
        int p = tag.getInt("piece");
        if (!player.isAlive() || player.isSpectator() || p < 0 || p > 3) return;
        PlugGrid.Piece piece = PlugGrid.Piece.values()[p];
        ItemStack armour = worn(player, piece);
        int[] size = size(armour, piece);
        if (size == null || armour.getCount() != 1) return;
        PlugGrid grid = grid(armour);
        int x = tag.getInt("x"), y = tag.getInt("y");
        switch (tag.getString("op")) {
            case "put" -> {
                Inventory bag = player.getInventory();
                int slot = tag.getInt("slot");
                if (slot < 0 || slot >= bag.items.size()) return;
                ItemStack from = bag.items.get(slot);
                Plug plug = plug(from);
                PlugGrid next = plug == null ? null : grid.with(plug, x, y, size[0], size[1]);
                if (next == null) return;
                from.shrink(1);
                bag.setChanged();
                set(armour, next);
                click(player, 1.5f);
            }
            case "take" -> {
                int i = grid.at(x, y);
                if (i < 0) return;
                set(armour, grid.without(i));
                player.getInventory().placeItemBackInInventory(ModItems.stack("clamorworks:" + grid.spots().get(i).plug().id, 1));
                click(player, 1.1f);
            }
            case "flip" -> {
                int i = grid.at(x, y);
                if (i < 0) return;
                set(armour, grid.flip(i));
                click(player, 1.8f);
            }
            default -> {}
        }
    }

    private static void click(ServerPlayer player, float pitch) {
        (pitch == 1.1f ? Sounds.SUIT_PLUG_OUT : Sounds.SUIT_PLUG_IN).from(player, 1, pitch > 1.5f ? 1.25f : 1);
    }

    /** A piece about to break hands its plug-ins back first. */
    static void rescue(ServerPlayer player, ItemStack armour) {
        rescue(player, armour, 4);
    }

    private static void rescue(ServerPlayer player, ItemStack armour, double wear) {
        if (!armour.has(COMPONENT.get()) || !armour.isDamageableItem() || armour.getMaxDamage() - armour.getDamageValue() > wear) return;
        out(player, armour);
        player.displayClientMessage(Txt.of("plug.rescued", "%s is about to break: its plug-ins are in your bag", armour.getHoverName()), true);
    }

    /** A blow is about to land: every piece wears by a quarter of it, a helmet under something that falls by twice that. One big enough breaks a piece at once. */
    static void brace(ServerPlayer player, float blow) {
        double wear = 2 * Math.max(1, Math.ceil(blow / 4.0));
        for (PlugGrid.Piece piece : PlugGrid.Piece.values()) rescue(player, worn(player, piece), wear);
    }

    /** All plug-ins of a piece into the player's bag. */
    private static void out(ServerPlayer player, ItemStack armour) {
        PlugGrid grid = grid(armour);
        armour.remove(COMPONENT.get());
        for (PlugGrid.Spot s : grid.spots()) player.getInventory().placeItemBackInInventory(ModItems.stack("clamorworks:" + s.plug().id, 1));
    }

    // ------------------------------------------------------------------ on a workbench

    /** Told of every change in a menu right after the click that made it, before the next one is read. */
    private record Watch(ServerPlayer player) implements ContainerListener {
        @Override
        public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
            bench(player, menu);
        }

        @Override
        public void dataChanged(AbstractContainerMenu menu, int what, int value) {}
    }

    /** Every tick: a menu that is watched already stays as it is. */
    static void watch(ServerPlayer player) {
        player.containerMenu.addSlotListener(new Watch(player));
    }

    /** Two pieces of armour put together make one without plug-ins (in the crafting grid), or with those of the first (anvil, grindstone). What would be lost comes out. */
    private static void bench(ServerPlayer player, AbstractContainerMenu menu) {
        if (menu instanceof AnvilMenu || menu instanceof GrindstoneMenu) {
            Slot second = menu.slots.get(1);
            if (second.getItem().is(menu.slots.get(0).getItem().getItem())) strip(player, second);
            return;
        }
        for (Slot a : menu.slots) {
            if (!(a.container instanceof CraftingContainer grid) || !a.getItem().has(COMPONENT.get())) continue;
            if (grid.countItem(a.getItem().getItem()) > 1) strip(player, a);
        }
    }

    private static void strip(ServerPlayer player, Slot slot) {
        if (!slot.getItem().has(COMPONENT.get())) return;
        ItemStack bare = slot.getItem().copy();
        out(player, bare);
        // Set anew, so that the menu works out again what comes of it
        slot.set(bare);
        player.displayClientMessage(Txt.of("plug.taken_out", "%s is about to be used up: its plug-ins are in your bag", bare.getHoverName()), true);
    }

    private Plugs() {}
}
