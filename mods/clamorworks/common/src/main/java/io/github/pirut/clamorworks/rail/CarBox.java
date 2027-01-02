package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.heat.HeatContent;
import io.github.pirut.clamorworks.machine.Fuel;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What is in a car, and how whole it is. Kept with the train, not with the entity one sees, so it is there when nobody is near. */
final class CarBox {
    static final int TANK = 2400;

    final Car car;
    final SimpleContainer items;
    /** Only a long gun wagon has the one, and only a gun wagon the other. */
    @Nullable
    final CarGun gun;
    @Nullable
    final CarTurret turret;
    @Nullable
    Fluid fluid;
    int amount;
    /** Who put the car on the rails. */
    @Nullable
    UUID owner;
    /** What it can still take, 0..1. */
    float health = 1;
    /** The one players see and touch; null while no chunk is ticking there. */
    @Nullable
    CarEntity entity;
    /** Something in here changed since the train was looked at. */
    boolean changed = true;

    CarBox(Car car) {
        this.car = car;
        items = new SimpleContainer(slots(car.kind)) {
            @Override
            public void setChanged() {
                super.setChanged();
                changed = true;
            }

            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return car.kind == CarKind.WAGON ? WagonGun.takes(stack) : car.kind != CarKind.ENGINE || fuel(stack) > 0;
            }

            @Override
            public int getMaxStackSize() {
                return car.kind == CarKind.WAGON ? CarTurret.STACK : super.getMaxStackSize();
            }
        };
        gun = car.kind == CarKind.GUN ? new CarGun(this) : null;
        turret = car.kind == CarKind.WAGON ? new CarTurret(this) : null;
        car.box = this;
    }

    static CarBox of(Car car) {
        return car.box instanceof CarBox box ? box : new CarBox(car);
    }

    /** How many ticks a piece burns in a furnace; 0 if it doesn't. */
    static int fuel(ItemStack stack) {
        return Fuel.ticks(stack);
    }

    /** How much hotter than coal it burns, 0..1. */
    static double heat(ItemStack stack) {
        if (stack.is(Items.LAVA_BUCKET)) return 1;
        if (stack.is(Items.BLAZE_ROD)) return 0.7;
        return HeatContent.burns(stack) > 0 ? 0.5 : 0;
    }

    static int slots(CarKind kind) {
        return switch (kind) {
            case ENGINE, WAGON -> 3;
            case CARGO -> 36;
            case CHEST_CART -> 27;
            case HOPPER_CART -> 5;
            case TANK, CART, GUN -> 0;
        };
    }

    /** How full it is, 0..1. */
    double load() {
        if (car.kind == CarKind.TANK) return Mth.clamp(amount / (double) TANK, 0, 1);
        if (turret != null) return turret.load();
        int n = items.getContainerSize();
        if (n == 0 || car.kind == CarKind.ENGINE) return 0;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            ItemStack s = items.getItem(i);
            if (!s.isEmpty()) sum += Math.min(1, s.getCount() / (double) s.getMaxStackSize());
        }
        return sum / n;
    }

    /** No empty slot left: with odd ends in some, a car never gets any fuller than that. */
    boolean packed() {
        if (car.kind == CarKind.TANK) return amount >= TANK;
        for (int i = 0; i < items.getContainerSize(); i++) if (items.getItem(i).isEmpty()) return false;
        return items.getContainerSize() > 0;
    }

    /** What a car can take, in the same measure as a creature's health: a chipper bites with two or three, a monolith hits with up to forty. */
    static float toughness(CarKind kind) {
        return switch (kind) {
            case ENGINE, GUN -> 160;
            case WAGON -> 140;
            case CARGO, TANK -> 90;
            case CHEST_CART, HOPPER_CART, CART -> 30;
        };
    }

    /** Takes a blow. True if that was the end of it. */
    boolean hurt(float by) {
        health -= by / toughness(car.kind);
        return health <= 0;
    }

    /** Mends a share of it. True if there was anything to mend. */
    boolean mend(float share) {
        if (health >= 1) return false;
        health = Math.min(1, health + share);
        changed = true;
        return true;
    }

    /** All that is in it, for when it is taken apart; then it is empty. What a tank holds is lost. */
    List<ItemStack> spill() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < items.getContainerSize(); i++) out.add(items.removeItemNoUpdate(i));
        if (gun != null) out.add(gun.core.empty());
        if (turret != null) out.addAll(List.of(turret.gun.empty()));
        out.removeIf(ItemStack::isEmpty);
        items.setChanged();
        return out;
    }

    // ------------------------------------------------------------------ for arms

    /** The slots as arms and hoppers see them; null if it has none. */
    @Nullable
    ItemPort port() {
        if (gun != null) return gun;
        return items.getContainerSize() == 0 ? null : new Port(items, car.kind == CarKind.ENGINE ? s -> fuel(s) <= 0 : car.kind == CarKind.WAGON ? s -> false : s -> true);
    }

    /** Any plain container, as an arm sees it. {@code loose}: what may be taken out again. */
    record Port(net.minecraft.world.Container box, Predicate<ItemStack> loose) implements ItemPort {
        @Override
        public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
            if (max <= 0) return ItemStack.EMPTY;
            for (int i = 0; i < box.getContainerSize(); i++) {
                ItemStack have = box.getItem(i);
                if (have.isEmpty() || !want.test(have) || !loose.test(have)) continue;
                int n = Math.min(max, have.getCount());
                if (simulate) return have.copyWithCount(n);
                ItemStack got = box.removeItem(i, n);
                box.setChanged();
                return got;
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
            if (stack.isEmpty()) return stack;
            int left = stack.getCount();
            // Started stacks first
            for (int pass = 0; pass < 2 && left > 0; pass++) {
                for (int i = 0; i < box.getContainerSize() && left > 0; i++) {
                    ItemStack have = box.getItem(i);
                    if (have.isEmpty() != (pass == 1) || !box.canPlaceItem(i, stack) || pass == 0 && !ItemStack.isSameItemSameComponents(have, stack)) continue;
                    int n = Math.min(left, Math.min(box.getMaxStackSize(), stack.getMaxStackSize()) - have.getCount());
                    if (n <= 0) continue;
                    left -= n;
                    if (simulate) continue;
                    if (pass == 0) have.grow(n);
                    else box.setItem(i, stack.copyWithCount(n));
                }
            }
            if (!simulate && left < stack.getCount()) box.setChanged();
            return left == stack.getCount() ? stack : left == 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
        }
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", car.id);
        if (!items.isEmpty()) ContainerHelper.saveAllItems(tag, items.getItems(), registries);
        if (fluid != null && amount > 0) {
            tag.putString("fluid", fluid.id());
            tag.putInt("amount", amount);
        }
        if (health < 1) tag.putFloat("health", health);
        if (owner != null) tag.putUUID("owner", owner);
        if (gun != null) {
            CompoundTag g = new CompoundTag();
            gun.core.save(g, registries);
            tag.put("gun", g);
        }
        if (turret != null) {
            CompoundTag g = new CompoundTag();
            turret.gun.save(g, registries);
            tag.put("gun", g);
        }
        return tag;
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        ContainerHelper.loadAllItems(tag, items.getItems(), registries);
        fluid = Fluid.byId(tag.getString("fluid"));
        amount = fluid == null ? 0 : Mth.clamp(tag.getInt("amount"), 0, TANK);
        if (tag.contains("health")) health = Mth.clamp(tag.getFloat("health"), 0.01f, 1);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (gun != null && tag.contains("gun")) {
            gun.core.load(tag.getCompound("gun"), registries);
            gun.faced();
        }
        if (turret != null && tag.contains("gun")) turret.gun.load(tag.getCompound("gun"), registries);
        changed = true;
    }
}
