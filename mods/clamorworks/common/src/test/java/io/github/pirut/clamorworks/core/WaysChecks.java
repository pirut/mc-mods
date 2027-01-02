package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The handbook's lookup: nothing of ours may be without a word on where it comes from. */
final class WaysChecks {
    /** Ours that no recipe names, as they are registered with the land and the Skarn. */
    private static final String LAND = "lode_iron lode_copper lode_coal lode_stone lode_ember seep geode skarn_chipper_egg skarn_ram_egg skarn_lobber_egg skarn_monolith_egg skarn_chipper_cinder_egg skarn_ram_cinder_egg skarn_lobber_cinder_egg skarn_monolith_cinder_egg spire_cinder_egg mother_seam colossus_egg";

    static void ways() {
        List<String> wrong = new ArrayList<>();
        Set<String> ours = new HashSet<>(Recipes.items());
        for (String id : LAND.split(" ")) ours.add("clamorworks:" + id);

        for (String id : ours) {
            Check.count++;
            if (!Ways.explained(id)) wrong.add(id + ": no way to make it, and core.Ways doesn't say where it is found. Add it to SOURCES there");
        }
        for (Recipe r : Recipes.all()) {
            for (Ing i : r.out()) if (Ways.making(i.item()).stream().noneMatch(w -> w.recipe() == r)) wrong.add(r.id() + " is no way to make " + i.item());
            for (Ing i : r.in()) if (Ways.using(i.item()).stream().noneMatch(w -> w.recipe() == r)) wrong.add(r.id() + " is no use for " + i.item());
            for (FluidAmount f : r.fluidIn()) if (Ways.using(Ways.id(f.fluid())).stream().noneMatch(w -> w.recipe() == r)) wrong.add(r.id() + " is no use for " + f.fluid());
            Check.count += 3;
        }
        for (Ways.Way w : Ways.all()) {
            String at = w.recipe() != null ? w.recipe().id() : w.out() + " " + w.fluidOut();
            if (w.makers().isEmpty()) wrong.add(at + ": nobody can make it");
            if (w.out().isEmpty() && w.fluidOut() == null) wrong.add(at + ": nothing comes out");
            if (w.tech() != null && TechTree.byId(w.tech()) == null) wrong.add(at + ": no tech " + w.tech());
            List<String> named = new ArrayList<>();
            for (Ways.Maker m : w.makers()) {
                named.add(m.item());
                if (!(m.ticks() >= 0 && m.ticks() < 100_000)) wrong.add(at + ": takes " + m.ticks() + " in " + m.item());
            }
            for (Ing i : w.in()) named.add(i.item());
            for (Ing i : w.out()) named.add(i.item());
            known(wrong, ours, at, named);
            Check.count += 4;
        }
        for (String id : Ways.known()) for (Ways.Use u : Ways.uses(id)) {
            List<String> named = new ArrayList<>(u.by());
            if (Ways.fluid(id) == null) named.add(id);
            known(wrong, ours, "what " + id + " is for", named);
            Check.count++;
        }
        known(wrong, ours, "what burns fuel", Ways.burners());
        for (Fluid f : Fluid.values()) {
            String id = Ways.id(f);
            if (Ways.fluid(id) != f) wrong.add("no way back from " + id);
            if (Ways.making(id).isEmpty()) wrong.add(id + ": nothing gives it");
            if (Ways.using(id).isEmpty() && Ways.uses(id).isEmpty()) wrong.add(id + ": good for nothing");
            Check.count += 3;
        }
        Check.that(Ways.making("clamorworks:cog").get(0).makers().get(0).item().equals("minecraft:crafting_table"), "the crafting table comes first");
        Check.that(Ways.making("clamorworks:motor").size() >= 2, "a motor can be made two ways");
        Check.that(Ways.making("minecraft:iron_ingot").get(0).makers().size() == 3, "iron: furnace, blast furnace, arc kiln");
        if (!wrong.isEmpty()) throw new AssertionError(wrong.size() + " wrong:\n  - " + String.join("\n  - ", wrong));
    }

    /** Ours have to exist; vanilla's are vouched for by the recipe checks or by the game. */
    private static void known(List<String> wrong, Set<String> ours, String at, List<String> ids) {
        for (String id : ids) if (id.startsWith("clamorworks:") ? !ours.contains(id) : !id.startsWith("minecraft:")) wrong.add(at + ": no such item " + id);
    }

    private WaysChecks() {}
}
