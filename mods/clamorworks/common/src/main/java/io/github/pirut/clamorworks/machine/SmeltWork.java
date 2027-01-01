package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** The kilns: our own recipes, which may need both slots, and whatever a furnace can smelt. */
final class SmeltWork extends Work {
    /** A furnace's cooking time is shortened by this much, to match our own recipes. */
    private static final double FURNACE = 0.5;

    /** What is being made: from one of our recipes, or a furnace's. */
    private Recipe own;
    private ItemStack result = ItemStack.EMPTY;
    private int ticks;
    /** Which slot holds which ingredient, and how much of it goes. */
    private final int[] take = new int[2];

    private double progress;
    private boolean ready;
    /** What is being smelted, so changing the ingredients starts over but running dry doesn't. */
    private Item doing;

    /** One of what is in the fire and one of what it will be, on both sides. */
    private ItemStack inFire = ItemStack.EMPTY, becomes = ItemStack.EMPTY;

    // The last furnace recipe asked for; looking one up means going through all of them
    private Item asked;
    private long askedAt;
    private SmeltingRecipe found;

    SmeltWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        ItemStack a = m.input(0), b = m.input(1);
        if (a.isEmpty() && b.isEmpty()) {
            own = null;
            show(null, null);
            m.halt(Status.IDLE, 0);
            return;
        }
        TechState tech = TechState.get(level.getServer());
        if (!match(level, tech, a, b)) {
            show(null, null);
            Recipe almost = almost(tech, a, b);
            if (almost == null) {
                m.halt(Status.IDLE, 0);
                return;
            }
            for (Ing ing : almost.in()) {
                Item item = ModItems.item(ing.item());
                if (a.is(item) && a.getCount() >= ing.count() || b.is(item) && b.getCount() >= ing.count()) continue;
                m.halt(Status.NEEDS_ITEM, Item.getId(item));
                return;
            }
            m.halt(Status.IDLE, 0);
            return;
        }
        show((take[0] > 0 ? a : b).getItem(), result.getItem());
        if (doing != result.getItem()) {
            doing = result.getItem();
            progress = 0;
        }
        if (!m.fits(0, result)) {
            m.halt(Status.FULL, 0);
            return;
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        if (spec.fuel() && !m.burn()) {
            m.halt(Status.NO_FUEL, 0);
            return;
        }
        m.run(power);
        progress += spec.speed() * power;
        if (progress < ticks) return;
        progress -= ticks;
        for (int i = 0; i < 2; i++) if (take[i] > 0) m.input(i).shrink(take[i]);
        m.put(0, result.copy());
    }

    private void show(@Nullable Item in, @Nullable Item out) {
        if (in == null ? inFire.isEmpty() && becomes.isEmpty() : inFire.is(in) && becomes.is(out)) return;
        inFire = in == null ? ItemStack.EMPTY : new ItemStack(in);
        becomes = out == null ? ItemStack.EMPTY : new ItemStack(out);
        m.changed();
    }

    @Override
    ItemStack product() {
        return becomes;
    }

    @Override
    ItemStack workpiece() {
        return inFire;
    }

    @Override
    void writeSync(CompoundTag tag) {
        if (inFire.isEmpty()) return;
        tag.putString("in", ModItems.id(inFire));
        tag.putString("out", ModItems.id(becomes));
    }

    @Override
    void readSync(CompoundTag tag) {
        boolean any = tag.contains("in");
        show(any ? ModItems.item(tag.getString("in")) : null, any ? ModItems.item(tag.getString("out")) : null);
    }

    /** Finds something to make from what is in the slots: ours first, then a furnace recipe for either slot. */
    private boolean match(ServerLevel level, TechState tech, ItemStack a, ItemStack b) {
        own = null;
        for (Recipe r : Recipes.in(Category.SMELT)) {
            if (!tech.unlocked(r) || !fill(r, a, b)) continue;
            own = r;
            result = ModItems.stack(r.out().get(0).item(), r.out().get(0).count());
            ticks = r.ticks();
            return true;
        }
        for (int i = 0; i < 2; i++) {
            ItemStack s = i == 0 ? a : b;
            SmeltingRecipe f = s.isEmpty() ? null : furnace(level, s);
            if (f == null) continue;
            take[i] = 1;
            take[1 - i] = 0;
            result = f.assemble(new SingleRecipeInput(s), level.registryAccess());
            ticks = Math.max(1, (int) (f.getCookingTime() * FURNACE));
            return !result.isEmpty();
        }
        return false;
    }

    /** Sets {@link #take} if the two slots hold the recipe's ingredients, in either order. */
    private boolean fill(Recipe r, ItemStack a, ItemStack b) {
        List<Ing> in = r.in();
        if (in.size() > 2) return false;
        take[0] = take[1] = 0;
        for (Ing ing : in) {
            Item item = ModItems.item(ing.item());
            if (take[0] == 0 && a.is(item) && a.getCount() >= ing.count()) take[0] = ing.count();
            else if (take[1] == 0 && b.is(item) && b.getCount() >= ing.count()) take[1] = ing.count();
            else return false;
        }
        return true;
    }

    /** A recipe one of whose ingredients is here, to say what is missing. */
    @Nullable
    private static Recipe almost(TechState tech, ItemStack a, ItemStack b) {
        for (Recipe r : Recipes.in(Category.SMELT)) if (tech.unlocked(r) && (uses(r, a) || uses(r, b))) return r;
        return null;
    }

    private static boolean uses(Recipe r, ItemStack s) {
        if (s.isEmpty()) return false;
        for (Ing ing : r.in()) if (s.is(ModItems.item(ing.item()))) return true;
        return false;
    }

    @Nullable
    private SmeltingRecipe furnace(Level level, ItemStack stack) {
        long now = level.getGameTime();
        if (stack.getItem() != asked || now - askedAt > 200 || now < askedAt) {
            asked = stack.getItem();
            askedAt = now;
            found = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack), level).map(RecipeHolder::value).orElse(null);
        }
        return found;
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        Level level = m.getLevel();
        if (level == null || stack.isEmpty()) return false;
        TechState tech = level instanceof ServerLevel s ? TechState.get(s.getServer()) : null;
        ItemStack here = m.input(input), other = m.input(1 - input);
        boolean fuel = spec.fuel() && MachineBlockEntity.fuelTicks(stack) > 0;
        for (Recipe r : Recipes.in(Category.SMELT)) {
            if (tech != null && !tech.unlocked(r) || !uses(r, stack)) continue;
            if (r.in().size() == 1) return true;
            // Half of a pair: only next to its other half, or coal would clog both slots
            boolean partner = !other.isEmpty() && uses(r, other) && !other.is(stack.getItem());
            if (partner || other.isEmpty() && !fuel || here.is(stack.getItem())) return true;
        }
        return furnace(level, stack) != null;
    }

    @Override
    int wants(int input, ItemStack stack) {
        // The same thing in both slots would leave no room for the other half of a pair
        ItemStack other = m.input(1 - input);
        if (m.input(input).isEmpty() && other.is(stack.getItem())) return 0;
        return 12;
    }

    @Nullable
    @Override
    Recipe recipe() {
        return own;
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    float progress() {
        return ticks <= 0 ? 0 : (float) (progress / ticks);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("progress", progress);
        if (doing != null) tag.putString("doing", ModItems.id(doing));
    }

    @Override
    void load(CompoundTag tag) {
        progress = tag.getDouble("progress");
        doing = tag.contains("doing") ? ModItems.item(tag.getString("doing")) : null;
    }
}
