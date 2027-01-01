package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

/** Recipes and research in words. */
public final class Words {
    /** What a recipe makes: "2 Relay", or its own name when several make the same thing. */
    public static Component made(Recipe r) {
        return switch (r.id()) {
            case "plain_cut" -> Txt.of("recipe.plain_cut", "Plain cut");
            case "steam_cut" -> Txt.of("recipe.steam_cut", "Steam cut");
            case "long_soak" -> Txt.of("recipe.long_soak", "Long soak");
            case "gold_rinse" -> Txt.of("recipe.gold_rinse", "Gold rinse");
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

    /** "3.5 s" for a recipe in a machine at full pace. */
    public static String seconds(Recipe r, MachineSpec in) {
        return seconds(r.ticks() / in.speed());
    }

    public static String seconds(double ticks) {
        double s = ticks / 20;
        return s >= 9.95 ? Math.round(s) + " s" : String.format(Locale.ROOT, "%.1f s", s);
    }

    /** Everything about a recipe, a line each. */
    public static List<Component> recipe(Recipe r, MachineSpec in, boolean fits) {
        List<Component> out = new ArrayList<>();
        out.add(made(r));
        for (Ing i : r.in()) out.add(item(i, true));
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
