package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.machine.Crafts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;

/** What the crafting table and the furnace do, beyond what {@link Ways} knows, in the same words: looked through once, whenever the recipes change. */
final class GameWays {
    private static List<?> from;
    private static final Map<String, List<Ways.Way>> MAKING = new HashMap<>(), USING = new HashMap<>();

    /** The ways to an item. */
    static List<Ways.Way> making(String id) {
        read();
        return MAKING.getOrDefault(id, List.of());
    }

    /** The ways it goes into. */
    static List<Ways.Way> using(String id) {
        read();
        return USING.getOrDefault(id, List.of());
    }

    private static void read() {
        Level level = Minecraft.getInstance().level;
        List<Crafts.Craft> now = level == null ? List.of() : Crafts.all(level);
        if (from == now) return;
        from = now;
        MAKING.clear();
        USING.clear();
        if (level == null) return;
        for (Crafts.Craft c : now) {
            Recipe r = c.recipe();
            Ways.Way w = new Ways.Way(Ways.table(r), r.in(), List.of(), r.out(), null, null, r, Ways.Note.NONE);
            add(MAKING, r.out().get(0).item(), w);
            Set<String> in = new LinkedHashSet<>();
            for (Ingredient i : c.any()) for (ItemStack s : i.getItems()) in.add(ModItems.id(s));
            for (String i : in) add(USING, i, w);
        }
        for (RecipeHolder<SmeltingRecipe> h : level.getRecipeManager().getAllRecipesFor(RecipeType.SMELTING)) {
            if (h.id().getNamespace().equals(Clamorworks.MOD_ID) || h.value().getIngredients().isEmpty()) continue;
            ItemStack made = h.value().getResultItem(level.registryAccess());
            if (made.isEmpty()) continue;
            Ing out = new Ing(ModItems.id(made), made.getCount());
            boolean first = true;
            for (ItemStack s : h.value().getIngredients().get(0).getItems()) {
                String in = ModItems.id(s);
                if (Ways.making(out.item()).stream().anyMatch(w -> w.in().size() == 1 && w.in().get(0).item().equals(in))) break;
                int ticks = h.value().getCookingTime();
                // The arc kiln takes half a furnace's time, and then its own pace
                List<Ways.Maker> makers = List.of(new Ways.Maker("minecraft:furnace", ticks), new Ways.Maker("clamorworks:arc_kiln", ticks * 0.5 / MachineSpec.ARC_KILN.speed()));
                Ways.Way w = new Ways.Way(makers, List.of(new Ing(in, 1)), List.of(), List.of(out), null, null, null, Ways.Note.NONE);
                if (first) add(MAKING, out.item(), w);
                first = false;
                add(USING, in, w);
            }
        }
    }

    private static void add(Map<String, List<Ways.Way>> to, String id, Ways.Way w) {
        to.computeIfAbsent(id, k -> new ArrayList<>()).add(w);
    }

    private GameWays() {}
}
