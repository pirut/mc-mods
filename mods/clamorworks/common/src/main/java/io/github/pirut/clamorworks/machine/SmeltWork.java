package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** The arc kiln: our own recipes, and whatever a furnace can smelt. */
final class SmeltWork extends Work {
    /** A furnace's cooking time is shortened by this much, to match our own recipes. */
    private static final double FURNACE = 0.5;

    /** What is being made: from one of our recipes, or a furnace's. */
    private Recipe own;
    private ItemStack result = ItemStack.EMPTY;
    private int ticks;
    /** How much of the input goes. */
    private int take;

    private double progress, extra;
    private boolean ready;
    /** What is being smelted, so changing the ingredient starts over but running dry doesn't. */
    private Item doing;

    /** One of what is in the fire and one of what it will be, on both sides. */
    private ItemStack inFire = ItemStack.EMPTY, becomes = ItemStack.EMPTY;

    // Client: the last furnace recipe asked for; looking one up means going through all of them
    private Item asked;
    private long askedAt;
    private AbstractCookingRecipe found;

    SmeltWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        ItemStack in = m.input(0);
        if (in.isEmpty() || !match(level, Teams.research(m), in)) {
            own = null;
            show(null, null);
            m.halt(Status.IDLE, 0);
            return;
        }
        show(in.getItem(), result.getItem());
        if (in.getCount() < take) {
            m.halt(Status.NEEDS_ITEM, Item.getId(in.getItem()));
            return;
        }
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
        m.run(power);
        progress += m.speed() * power;
        if (progress < ticks) return;
        progress -= ticks;
        Works.used(level, in.getItem(), take);
        in.shrink(take);
        m.put(0, result.copy());
        // Only of our own recipes: a furnace can dry a sponge, and a wet one is easily had
        if (own == null || m.extra() <= 0) return;
        extra = Math.min(2, extra + m.extra());
        if (extra < 1 || !m.fits(0, result)) return;
        extra -= 1;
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

    /** Finds something to make from what is in the slot: ours first, then a furnace's. */
    private boolean match(ServerLevel level, TechState tech, ItemStack in) {
        own = ours(tech, in);
        if (own != null) {
            Ing out = own.out().get(0);
            result = ModItems.stack(out.item(), out.count());
            ticks = own.ticks();
            take = own.in().get(0).count();
            return true;
        }
        AbstractCookingRecipe f = furnace(level, in);
        if (f == null) return false;
        result = f.assemble(new SingleRecipeInput(in), level.registryAccess());
        ticks = Math.max(1, (int) (f.getCookingTime() * FURNACE));
        take = 1;
        return !result.isEmpty();
    }

    /** Our recipe for an ingredient, if it is known. {@code tech} is null on the client, which leaves that to the server. */
    @Nullable
    private static Recipe ours(@Nullable TechState tech, ItemStack in) {
        for (Recipe r : Recipes.in(Category.SMELT)) {
            if (in.is(ModItems.item(r.in().get(0).item())) && (tech == null || tech.unlocked(r))) return r;
        }
        return null;
    }

    @Nullable
    private AbstractCookingRecipe furnace(Level level, ItemStack stack) {
        // Arms beside a belt ask for one thing after the other, every tick
        if (!level.isClientSide) return Furnaces.recipe(level, RecipeType.SMELTING, stack).orElse(null);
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
        return ours(level instanceof ServerLevel ? Teams.research(m) : null, stack) != null || furnace(level, stack) != null;
    }

    @Override
    int wants(int input, ItemStack stack) {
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
    double bonus() {
        return extra;
    }

    @Override
    float progress() {
        return ticks <= 0 ? 0 : (float) (progress / ticks);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("progress", progress);
        tag.putDouble("extra", extra);
        if (doing != null) tag.putString("doing", ModItems.id(doing));
    }

    @Override
    void load(CompoundTag tag) {
        progress = tag.getDouble("progress");
        extra = tag.getDouble("extra");
        doing = tag.contains("doing") ? ModItems.item(tag.getString("doing")) : null;
    }
}
