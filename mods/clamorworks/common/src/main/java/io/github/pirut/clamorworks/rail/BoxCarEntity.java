package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.world.Sounds;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * A car with slots: engine (fuel), cargo car, and vanilla carts in a train. Being a container is what lets the game's hoppers find it; they only get at it
 * while the train stands.
 */
public class BoxCarEntity extends CarEntity implements Container, HasCustomInventoryScreen {
    private static final SimpleContainer NOTHING = new SimpleContainer(0);

    public BoxCarEntity(EntityType<? extends BoxCarEntity> type, Level level) {
        super(type, level);
    }

    private SimpleContainer items() {
        CarBox box = box();
        return box == null ? NOTHING : box.items;
    }

    private boolean standing() {
        var t = train();
        return t != null && t.standing();
    }

    @Override
    protected InteractionResult use(Player player, ItemStack held) {
        CarKind kind = kind();
        if (kind == CarKind.ENGINE && CarBox.fuel(held) > 0) {
            if (level().isClientSide) return InteractionResult.SUCCESS;
            CarBox box = box();
            if (box == null) return InteractionResult.PASS;
            ItemStack left = box.port().insert(held.copy(), 0, 0, false);
            if (left.getCount() == held.getCount()) return super.use(player, held);
            if (!player.hasInfiniteMaterials()) held.setCount(left.getCount());
            Sounds.TRAIN_STEAM.from(this, 0.5f, 1.25f);
            return InteractionResult.CONSUME;
        }
        if (!kind.carries()) return super.use(player, held);
        if (player instanceof ServerPlayer p) p.openMenu(new SimpleMenuProvider(this::menu, getDisplayName()));
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Nullable
    private AbstractContainerMenu menu(int id, Inventory inventory, Player player) {
        return switch (kind()) {
            case CARGO -> new ChestMenu(MenuType.GENERIC_9x4, id, inventory, this, 4);
            case CHEST_CART -> ChestMenu.threeRows(id, inventory, this);
            case HOPPER_CART -> new HopperMenu(id, inventory, this);
            default -> null;
        };
    }

    /** The inventory key, while riding. */
    @Override
    public void openCustomInventoryScreen(Player player) {
        if (player instanceof ServerPlayer p) openTrain(p);
    }

    // ------------------------------------------------------------------ Container

    @Override
    public int getContainerSize() {
        return level().isClientSide ? CarBox.slots(kind()) : items().getContainerSize();
    }

    @Override
    public int getMaxStackSize() {
        return kind() == CarKind.WAGON ? CarTurret.STACK : Container.super.getMaxStackSize();
    }

    @Override
    public boolean isEmpty() {
        return items().isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return items().getItem(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return items().removeItem(slot, amount);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return items().removeItemNoUpdate(slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < items().getContainerSize()) items().setItem(slot, stack);
    }

    @Override
    public void setChanged() {
        items().setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return !isRemoved() && player.distanceToSqr(this) < 64;
    }

    /** Asked by hoppers, not by players' menus. */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return standing() && items().canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItem(Container into, int slot, ItemStack stack) {
        // Fuel stays in the engine
        return standing() && kind() != CarKind.WAGON && (kind() != CarKind.ENGINE || CarBox.fuel(stack) <= 0);
    }

    @Override
    public void clearContent() {
        items().clearContent();
    }
}
