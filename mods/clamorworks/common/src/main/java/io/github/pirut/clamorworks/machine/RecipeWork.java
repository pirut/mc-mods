package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.world.Works;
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
    /** Set if the recipe is one of the crafting table's. */
    private Crafts.Craft craft;
    /** Such a recipe's id while there is no level yet to look it up in. */
    private String pending;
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
        lookUp();
        return recipe;
    }

    /** Crafting-table recipes belong to the level, which a block entity only gets after it was read. */
    private void lookUp() {
        if (pending == null || m.getLevel() == null) return;
        Recipe r = Crafts.recipe(m.getLevel(), pending);
        pending = null;
        if (r != null && can(spec, r)) set(r);
    }

    private boolean fits(int input, ItemStack stack) {
        return craft == null ? stack.is(in[input]) : craft.takes(input, stack);
    }

    @Override
    ItemStack product() {
        lookUp();
        return product;
    }

    /** It takes shape under the hammer. */
    @Override
    ItemStack workpiece() {
        return spec.category() == Category.CRAFT ? product() : ItemStack.EMPTY;
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    boolean choose(@Nullable Recipe r, @Nullable Player player) {
        if (r != null && !can(spec, r) || r == null && spec.category() == Category.REFINE) return false;
        pending = null;
        if (same(r)) return true;
        set(r);
        progress = 0;
        m.sortInputs(player);
        return true;
    }

    private boolean same(@Nullable Recipe r) {
        return r == null ? recipe == null : recipe != null && r.id().equals(recipe.id());
    }

    private void set(@Nullable Recipe r) {
        recipe = r;
        craft = r != null && Crafts.isCraft(r) && m.getLevel() != null ? Crafts.craft(m.getLevel(), r.id()) : null;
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

    /** Client: the recipe the server told us of, by id; empty for none. */
    void show(String id) {
        pending = null;
        if (id.indexOf(':') >= 0) {
            if (recipe != null && recipe.id().equals(id)) return;
            set(null);
            pending = id;
            lookUp();
            return;
        }
        Recipe r = Recipes.byId(id);
        if (!same(r)) set(r);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        lookUp();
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
            if (fits(i, have) && have.getCount() >= recipe.in().get(i).count()) continue;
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
        progress += m.speed() * power;
        if (progress < recipe.ticks()) return;
        progress -= recipe.ticks();
        finish();
    }

    private double extra;

    /** Now and then a round for nothing. Not of the crafting table's recipes: blocks that come apart again would grow. */
    private void extra() {
        if (m.extra() <= 0 || craft != null || !Tuning.stretches(recipe)) return;
        extra = Math.min(2, extra + m.extra());
        if (extra < 1) return;
        for (int i = 0; i < out.length; i++) if (!m.fits(i, out[i], recipe.out().get(i).count())) return;
        FluidAmount made = recipe.fluidOut();
        if (made != null && tanks[FLUIDS_IN].room() < made.amount()) return;
        extra -= 1;
        for (int i = 0; i < out.length; i++) m.put(i, new ItemStack(out[i], recipe.out().get(i).count()));
        if (made != null) made(made);
    }

    private void made(FluidAmount f) {
        tanks[FLUIDS_IN].amount += f.amount();
        Works.made(m.getLevel(), f.fluid(), f.amount());
    }

    @Override
    double bonus() {
        return extra;
    }

    private void finish() {
        for (int i = 0; i < in.length; i++) {
            Works.used(m.getLevel(), m.input(i).getItem(), recipe.in().get(i).count());
            m.input(i).shrink(recipe.in().get(i).count());
        }
        for (int i = 0; i < recipe.fluidIn().size(); i++) {
            Works.used(m.getLevel(), tanks[i].fluid, recipe.fluidIn().get(i).amount());
            tanks[i].amount -= recipe.fluidIn().get(i).amount();
        }
        for (int i = 0; i < out.length; i++) m.put(i, new ItemStack(out[i], recipe.out().get(i).count()));
        if (recipe.fluidOut() != null) made(recipe.fluidOut());
        extra();
        m.setChanged();
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        lookUp();
        return input < in.length && fits(input, stack);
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
        if (recipe != null || pending != null) tag.putString("recipe", pending != null ? pending : recipe.id());
        tag.putDouble("progress", progress);
        tag.putDouble("extra", extra);
    }

    @Override
    void load(CompoundTag tag) {
        String id = tag.getString("recipe");
        Recipe r = Recipes.byId(id);
        if (r != null && can(spec, r)) set(r);
        else if (id.indexOf(':') >= 0) pending = id;
        progress = tag.getDouble("progress");
        extra = tag.getDouble("extra");
    }
}
