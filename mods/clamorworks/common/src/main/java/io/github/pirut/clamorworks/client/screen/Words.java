package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Recipes and research in words. */
public final class Words {
    /** What a recipe makes: "2 Relay", or its own name when several make the same thing. */
    public static Component made(Recipe r) {
        return switch (r.id()) {
            case "plain_cut" -> Txt.of("recipe.plain_cut", "Plain cut");
            case "steam_cut" -> Txt.of("recipe.steam_cut", "Steam cut");
            case "long_soak" -> Txt.of("recipe.long_soak", "Long soak");
            case "gold_rinse" -> Txt.of("recipe.gold_rinse", "Gold rinse");
            case "heavy_cut" -> Txt.of("recipe.heavy_cut", "Heavy cut");
            case "light_cut" -> Txt.of("recipe.light_cut", "Light cut");
            case "heavy_break" -> Txt.of("recipe.heavy_break", "Light oil from heavy");
            case "light_break" -> Txt.of("recipe.light_break", "Vapor from light oil");
            case "spent_wash" -> Txt.of("recipe.spent_wash", "Wash spent cells");
            case "glow_wash" -> Txt.of("recipe.glow_wash", "Wash glowing cells");
            case "greased_motor" -> Txt.of("recipe.greased_motor", "Greased motors");
            case "greased_belt" -> Txt.of("recipe.greased_belt", "Greased belts");
            case "bottled_blaze" -> Txt.of("recipe.bottled_blaze", "Blaze rod from lava");
            case "black_glass" -> Txt.of("recipe.black_glass", "Obsidian from lava");
            case "old_bones" -> Txt.of("recipe.old_bones", "Netherite, sung together");
            case "crystal_garden" -> Txt.of("recipe.crystal_garden", "Crystals, watered with lava");
            case "bright_star_card" -> Txt.of("recipe.bright_star_card", "Star cards from bright ember");
            default -> {
                if (r.out().isEmpty()) yield r.fluidOut() == null ? Component.literal(r.id()) : Status.fluidTitle(r.fluidOut().fluid());
                yield item(r.out().get(0), false);
            }
        };
    }

    /** "3 Cog"; a single one only gets its number when {@code always} is set. */
    public static Component item(Ing i, boolean always) {
        MutableComponent name = Component.empty().append(ModItems.stack(i.item(), 1).getHoverName());
        return i.count() == 1 && !always ? name : Component.literal(i.count() + " ").append(name);
    }

    public static Component fluid(FluidAmount f) {
        return Component.literal(f.amount() + " ").append(Status.fluid(f.fluid()));
    }

    /** What to do with more of an oil than anybody needs; null if there is nothing to say. */
    public static Component spare(Fluid f) {
        return switch (f) {
            case HEAVY -> Txt.of("spare.heavy", "Too much? A mixer makes light oil of it, with steam");
            case LIGHT -> Txt.of("spare.light", "Too much? A mixer makes vapor of it, with steam");
            case VAPOR -> Txt.of("spare.vapor", "Too much? Use another cut");
            default -> null;
        };
    }

    /** "3.5 s" for a recipe in a machine at full pace. */
    public static String seconds(Recipe r, MachineSpec in) {
        return seconds(r.ticks() / in.speed());
    }

    public static String seconds(double ticks) {
        double s = ticks / 20;
        return s >= 9.95 ? Math.round(s) + " s" : String.format(Locale.ROOT, "%.1f s", s);
    }

    /** A crafting-table recipe with its choices, or null if it is one of ours. */
    public static Crafts.Craft craft(Recipe r) {
        Level level = Minecraft.getInstance().level;
        return level == null || r.id().indexOf(':') < 0 ? null : Crafts.craft(level, r.id());
    }

    /** An ingredient to show: where several things will do, each of them in turn. */
    public static ItemStack example(Recipe r, int ingredient) {
        Crafts.Craft c = craft(r);
        return c == null ? ModItems.stack(r.in().get(ingredient).item(), 1) : c.example(ingredient, (int) (System.nanoTime() / 1_000_000_000L));
    }

    /** "3 Cog", or "8 Oak Planks or similar". */
    public static Component ingredient(Recipe r, int i) {
        Component name = item(r.in().get(i), true);
        Crafts.Craft c = craft(r);
        return c != null && c.open(i) ? Txt.of("recipe.similar", "%s or similar", name) : name;
    }

    /** Everything about a recipe, a line each. */
    public static List<Component> recipe(Recipe r, MachineSpec in, boolean fits) {
        List<Component> out = new ArrayList<>();
        out.add(made(r));
        for (int i = 0; i < r.in().size(); i++) out.add(ingredient(r, i));
        for (FluidAmount f : r.fluidIn()) out.add(fluid(f));
        if (r.out().size() > 1 || r.fluidOut() != null || r.id().equals("plain_cut") || r.id().equals("steam_cut") || r.id().equals("long_soak")) {
            List<Component> gives = new ArrayList<>();
            for (Ing i : r.out()) gives.add(item(i, true));
            if (r.fluidOut() != null) gives.add(fluid(r.fluidOut()));
            MutableComponent all = Component.empty();
            for (int i = 0; i < gives.size(); i++) {
                if (i > 0) all.append(", ");
                all.append(gives.get(i));
            }
            out.add(Txt.of("recipe.gives", "Gives %s", all));
        }
        out.add(Component.literal(seconds(r, in)));
        if (!ClientTech.unlocked(r)) {
            Tech t = TechTree.byId(r.tech());
            out.add(Txt.of("recipe.needs_tech", "Needs %s", t == null ? r.tech() : t.name()));
        } else if (!fits) {
            out.add(Txt.of("recipe.too_many", "Too many parts for this machine"));
        }
        return out;
    }

    /** What to draw for a recipe; EMPTY if it only makes a fluid. */
    public static ItemStack icon(Recipe r) {
        return r.icon() == null ? ItemStack.EMPTY : ModItems.stack(r.icon(), 1);
    }

    private Words() {}
}
