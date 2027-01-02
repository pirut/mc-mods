package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The crafting table's recipes as the fabricators see them: whatever Minecraft, or another mod, makes from plain items on a
 * table. Each is a {@link Recipe} like ours whose id has a colon in it ("minecraft:chest"). Where the table takes any of
 * several items (any planks), so does the fabricator, as long as all of one ingredient are of the same kind.
 */
public final class Crafts {
    /** {@code any}: for each ingredient of the recipe, everything that will do. */
    public record Craft(Recipe recipe, List<Ingredient> any) {
        public boolean takes(int ingredient, ItemStack stack) {
            return ingredient < any.size() && any.get(ingredient).test(stack);
        }

        /** Whether there is a choice. */
        public boolean open(int ingredient) {
            return any.get(ingredient).getItems().length > 1;
        }

        /** One thing that will do; another one for every {@code turn}. */
        public ItemStack example(int ingredient, int turn) {
            ItemStack[] all = any.get(ingredient).getItems();
            return all.length == 0 ? ItemStack.EMPTY : all[Math.floorMod(turn, all.length)];
        }
    }

    /** Most different ingredients any fabricator has slots for. */
    private static final int MOST = 6;

    /** One for each side: in a single-player game both are in the same process, on two threads. */
    private static final class Book {
        /** The recipe manager's own collection, which is a new one whenever the recipes change. */
        Collection<?> from;
        List<Craft> all = List.of();
        Map<String, Craft> byId = Map.of();
    }

    private static final Book SERVER = new Book(), CLIENT = new Book();

    private static Book book(Level level) {
        Book b = level.isClientSide ? CLIENT : SERVER;
        Collection<?> now = level.getRecipeManager().getRecipes();
        if (b.from != now) {
            b.from = now;
            read(level, b);
        }
        return b;
    }

    /** All of them, by mod (Minecraft first) and then in the order of their items. */
    public static List<Craft> all(Level level) {
        return book(level).all;
    }

    /** Null if there is none by that id, or it isn't one a fabricator can make. */
    @Nullable
    public static Craft craft(Level level, String id) {
        return book(level).byId.get(id);
    }

    /** One of ours or one of these, by id. */
    @Nullable
    public static Recipe recipe(Level level, String id) {
        if (id.indexOf(':') < 0) return Recipes.byId(id);
        Craft c = craft(level, id);
        return c == null ? null : c.recipe;
    }

    static boolean isCraft(Recipe r) {
        return r.id().indexOf(':') >= 0;
    }

    /** The server closed; the next one has its own recipes. */
    static void stopped() {
        SERVER.from = null;
        SERVER.all = List.of();
        SERVER.byId = Map.of();
    }

    // ------------------------------------------------------------------ reading

    private static void read(Level level, Book book) {
        List<Craft> out = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> h : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            // Ours are on the fabricator's other page already
            if (h.id().getNamespace().equals(Clamorworks.MOD_ID)) continue;
            try {
                Craft c = read(level, h);
                if (c != null) out.add(c);
            } catch (RuntimeException e) {
                Clamorworks.LOG.debug("Leaving out the recipe {}", h.id(), e);
            }
        }
        out.sort(Comparator.comparingInt((Craft c) -> c.recipe.out().get(0).item().startsWith("minecraft:") ? 0 : 1)
                .thenComparingInt(c -> BuiltInRegistries.ITEM.getId(ModItems.item(c.recipe.out().get(0).item()))).thenComparing(c -> c.recipe.id()));
        Map<String, Craft> byId = new LinkedHashMap<>();
        for (Craft c : out) byId.put(c.recipe.id(), c);
        book.all = List.copyOf(out);
        book.byId = byId;
    }

    /** Null if the recipe works by its own rules (dyeing, repairing, filling maps) or needs more than plain items. */
    @Nullable
    private static Craft read(Level level, RecipeHolder<CraftingRecipe> holder) {
        CraftingRecipe recipe = holder.value();
        if (recipe.isSpecial()) return null;
        ItemStack result = recipe.getResultItem(level.registryAccess());
        // A fabricator puts out plain stacks: nothing with a name, a potion or an enchantment on it
        if (result.isEmpty() || !result.getComponentsPatch().isEmpty()) return null;
        List<Ingredient> kinds = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        int pieces = 0;
        for (Ingredient i : recipe.getIngredients()) {
            if (i.isEmpty()) continue;
            ItemStack[] items = i.getItems();
            if (items.length == 0) return null;
            for (ItemStack s : items) {
                // Buckets and bottles come back from a table; a fabricator has nowhere to put them
                if (s.getItem().hasCraftingRemainingItem() || !s.getComponentsPatch().isEmpty()) return null;
            }
            pieces++;
            int same = 0;
            while (same < kinds.size() && !alike(kinds.get(same).getItems(), items)) same++;
            if (same < kinds.size()) {
                counts.set(same, counts.get(same) + 1);
            } else {
                kinds.add(i);
                counts.add(1);
            }
        }
        if (kinds.isEmpty() || kinds.size() > MOST) return null;
        List<Ing> in = new ArrayList<>();
        for (int i = 0; i < kinds.size(); i++) {
            ItemStack[] items = kinds.get(i).getItems();
            // Nine of something that doesn't stack would never fit a slot
            for (ItemStack s : items) if (s.getMaxStackSize() < counts.get(i)) return null;
            in.add(new Ing(ModItems.id(items[0]), counts.get(i)));
        }
        Recipe r = new Recipe(holder.id().toString(), Category.CRAFT, in, List.of(), List.of(new Ing(ModItems.id(result), result.getCount())), null,
                20 + 6 * pieces, null);
        return new Craft(r, List.copyOf(kinds));
    }

    private static boolean alike(ItemStack[] a, ItemStack[] b) {
        if (a == b) return true;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i].getItem() != b[i].getItem()) return false;
        return true;
    }

    /** The item that stands for an ingredient in status lines. */
    static Item item(Recipe r, int ingredient) {
        return ModItems.item(r.in().get(ingredient).item());
    }

    private Crafts() {}
}
