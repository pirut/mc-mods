package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Fabricators, the mixer and the still: one chosen recipe, over and over. Input slot i is for the recipe's ingredient i.
 * Ingredients are used up when the work is done, so nothing is lost by changing one's mind.
 */
final class RecipeWork extends Work {
    /** Two tanks in, one out. */
    static final int FLUIDS_IN = 2;

    private final Tank[] tanks;
    private Recipe recipe;
    private Item[] in = {}, out = {};
    /** One of the first product. */
    private ItemStack product = ItemStack.EMPTY;
    private double progress;
    private boolean ready;

    RecipeWork(MachineBlockEntity m) {
        super(m);
        tanks = spec.category() == Category.CRAFT ? NO_TANKS
                : new Tank[] {new Tank(spec.tank(), false), new Tank(spec.tank(), false), new Tank(spec.tank(), true)};
        // A still works at once; its other cuts are picked on its screen
        if (spec.category() == Category.REFINE) set(Recipes.in(Category.REFINE).get(0));
    }

    /** Whether a machine could ever make this recipe (research aside). */
    static boolean can(MachineSpec spec, Recipe r) {
        return r.category() == spec.category() && r.in().size() <= spec.inputs() && r.out().size() <= spec.outputs();
    }

    @Nullable
    @Override
    Recipe recipe() {
        return recipe;
    }

    @Override
    ItemStack product() {
        return product;
    }

    /** It takes shape under the hammer. */
    @Override
    ItemStack workpiece() {
        return spec.category() == Category.CRAFT ? product : ItemStack.EMPTY;
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    boolean choose(@Nullable Recipe r, @Nullable Player player) {
        if (r != null && !can(spec, r) || r == null && spec.category() == Category.REFINE) return false;
        if (r == recipe) return true;
        set(r);
        progress = 0;
        m.sortInputs(player);
        return true;
    }

    private void set(@Nullable Recipe r) {
        recipe = r;
        in = new Item[r == null ? 0 : r.in().size()];
        out = new Item[r == null ? 0 : r.out().size()];
        for (int i = 0; i < in.length; i++) in[i] = ModItems.item(r.in().get(i).item());
        for (int i = 0; i < out.length; i++) out[i] = ModItems.item(r.out().get(i).item());
        product = out.length == 0 ? ItemStack.EMPTY : new ItemStack(out[0]);
        for (int i = 0; i < tanks.length; i++) {
            FluidAmount f = r == null ? null : i < FLUIDS_IN ? i < r.fluidIn().size() ? r.fluidIn().get(i) : null : r.fluidOut();
            // What is left of the last product stays until the pipes have taken it, unless another one needs the room
            if (tanks[i].out && f == null) continue;
            tanks[i].use(f == null ? null : f.fluid());
        }
    }

    /** Client: the recipe the server told us of. */
    void show(@Nullable Recipe r) {
        if (r != recipe) set(r);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        if (recipe == null) {
            m.halt(Status.CHOOSE, 0);
            return;
        }
        if (!TechState.get(level.getServer()).unlocked(recipe)) {
            m.halt(Status.LOCKED, 0);
            return;
        }
        for (int i = 0; i < in.length; i++) {
            ItemStack have = m.input(i);
            if (have.is(in[i]) && have.getCount() >= recipe.in().get(i).count()) continue;
            m.halt(Status.NEEDS_ITEM, Item.getId(in[i]));
            return;
        }
        for (int i = 0; i < recipe.fluidIn().size(); i++) {
            FluidAmount f = recipe.fluidIn().get(i);
            if (tanks[i].fluid == f.fluid() && tanks[i].amount >= f.amount()) continue;
            m.halt(Status.NEEDS_FLUID, arg(f.fluid()));
            return;
        }
        for (int i = 0; i < out.length; i++) {
            if (m.fits(i, out[i], recipe.out().get(i).count())) continue;
            m.halt(Status.FULL, 0);
            return;
        }
        FluidAmount made = recipe.fluidOut();
        if (made != null && tanks[FLUIDS_IN].room() < made.amount()) {
            m.halt(Status.FLUID_FULL, arg(made.fluid()));
            return;
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        m.run(power);
        progress += spec.speed() * power;
        if (progress < recipe.ticks()) return;
        progress -= recipe.ticks();
        finish();
    }

    private void finish() {
        for (int i = 0; i < in.length; i++) m.input(i).shrink(recipe.in().get(i).count());
        for (int i = 0; i < recipe.fluidIn().size(); i++) tanks[i].amount -= recipe.fluidIn().get(i).amount();
        for (int i = 0; i < out.length; i++) m.put(i, new ItemStack(out[i], recipe.out().get(i).count()));
        if (recipe.fluidOut() != null) tanks[FLUIDS_IN].amount += recipe.fluidOut().amount();
        m.setChanged();
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        return input < in.length && stack.is(in[input]);
    }

    @Override
    int wants(int input, ItemStack stack) {
        // Enough for the next two rounds after this one, which keeps a fast machine busy between two arm swings
        return input < in.length ? Math.max(4, recipe.in().get(input).count() * 3) : 0;
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    float progress() {
        return recipe == null ? 0 : (float) (progress / recipe.ticks());
    }

    @Override
    void save(CompoundTag tag) {
        if (recipe != null) tag.putString("recipe", recipe.id());
        tag.putDouble("progress", progress);
    }

    @Override
    void load(CompoundTag tag) {
        Recipe r = Recipes.byId(tag.getString("recipe"));
        if (r != null && can(spec, r)) set(r);
        progress = tag.getDouble("progress");
    }
}
