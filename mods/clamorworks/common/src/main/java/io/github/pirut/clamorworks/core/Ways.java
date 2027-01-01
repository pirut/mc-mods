package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.plate.Plate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where everything comes from and what it is good for, looked up from either end: the recipes, and all that machines do without one
 * (digging, pumping, boiling, burning cells, filling drums). Things are named by a full item id, or "fluid:water" ({@link #id(Fluid)}).
 *
 * <p>The handbook shows this. What only the game itself knows (its crafting table, what burns in a furnace) is added there.
 */
public final class Ways {
    /** Who does it, and in how many ticks with nothing to speed it up or slow it down; 0 for at once, or for as long as it takes. */
    public record Maker(String item, double ticks) {}

    /** What else there is to know. */
    public enum Note {
        NONE,
        /** It stands on what it digs or pumps. */
        ON_TOP,
        /** At water. */
        AT_WATER,
        /** At a lake of lava: fastest in the Nether. */
        AT_LAVA,
        BURNS_FUEL,
        /** With the heat of a reactor. */
        NEEDS_HEAT,
        /** What a cell turns to after a life in tune, and after any other. */
        IN_TUNE, OUT_OF_TUNE
    }

    /**
     * One way to get something. {@code in} may hold a count of 0: that has to be there, but isn't used up. {@code recipe} is null for what
     * no recipe is behind, {@code tech} for what is known from the start.
     */
    public record Way(List<Maker> makers, List<Ing> in, List<FluidAmount> fluidIn, List<Ing> out, FluidAmount fluidOut, String tech, Recipe recipe, Note note) {
        public Way {
            makers = List.copyOf(makers);
            in = List.copyOf(in);
            fluidIn = List.copyOf(fluidIn);
            out = List.copyOf(out);
        }
    }

    /** Where something comes from that nobody makes. */
    public enum Source {
        /** Patches of it at the surface; far out only; the same for oil. */
        GROUND, FAR_GROUND, WELL,
        /** Patches of it in the Nether, and the same for what lies deep there and is scarce. */
        NETHER_GROUND, NETHER_DEEP,
        /** Skarn nests themselves, and what they and the Skarn leave behind. */
        NEST, SKARN,
        /** The great nest deep in the Nether, and what its Colossus leaves behind. */
        SEAM, COLOSSUS,
        /** Made by a recipe too, but the bell also gives some. */
        BELL,
        CREATIVE
    }

    /** What something is for besides being an ingredient. */
    public enum Role { AMMO, RESEARCH, CASTING, PLATE, PLUG, MENDS, HOME, FEEDS, PART }

    /** That role, and by whom. */
    public record Use(Role role, List<String> by) {}

    /** Water from a pump beside it, oil from a seep, steam from a boiler: what a machine does in this many ticks is one go. */
    private static final int GO = 20;
    /** Acid that frees one raw ember. */
    public static final int EMBER_ACID = 6;
    /** What fits in a drum. */
    public static final int DRUM = 200;
    private static final int FURNACE = 200, BLAST_FURNACE = 100;
    private static final String NS = "clamorworks:", MC = "minecraft:";

    private static final Map<String, List<Way>> MAKING = new LinkedHashMap<>(), USING = new LinkedHashMap<>();
    private static final Map<String, Source> SOURCES = new LinkedHashMap<>();
    private static final Map<String, List<Use>> USES = new LinkedHashMap<>();
    private static final List<Way> ALL = new ArrayList<>();
    /** Burn fuel, the game's furnaces included. */
    private static final List<String> BURNERS = new ArrayList<>();

    static {
        for (Recipe r : Recipes.all()) add(new Way(makers(r), r.in(), r.fluidIn(), r.out(), r.fluidOut(), r.category() == Category.SMELT ? null : r.tech(), r, Note.NONE));

        dig("lode_iron", MC + "raw_iron");
        dig("lode_copper", MC + "raw_copper");
        dig("lode_coal", MC + "coal");
        dig("lode_stone", MC + "cobblestone");
        // As skarn.LodeBlock has it
        dig(MC + "iron_ore", MC + "raw_iron");
        dig(MC + "copper_ore", MC + "raw_copper");
        dig(MC + "coal_ore", MC + "coal");
        dig(MC + "gold_ore", MC + "raw_gold");
        dig(MC + "redstone_ore", MC + "redstone");
        dig(MC + "lapis_ore", MC + "lapis_lazuli");
        dig(MC + "diamond_ore", MC + "diamond");
        dig(MC + "emerald_ore", MC + "emerald");
        dig(MC + "nether_quartz_ore", MC + "quartz");
        dig(MC + "nether_gold_ore", MC + "gold_nugget");
        dig("lode_quartz", MC + "quartz");
        dig("lode_glow", MC + "glowstone_dust");
        add(new Way(List.of(new Maker(NS + "bore", Echo.ANCIENT_TOIL * MachineSpec.DRILL_TICKS / MachineSpec.BORE.speed())), there("lode_ancient"),
                List.of(), one(MC + "netherite_scrap"), null, null, null, Note.ON_TOP));
        add(new Way(List.of(new Maker(NS + "bore", MachineSpec.DRILL_TICKS / MachineSpec.BORE.speed())), there("lode_ember"),
                List.of(new FluidAmount(Fluid.ACID, EMBER_ACID)), one("raw_ember"), null, null, null, Note.ON_TOP));

        flow(MachineSpec.INTAKE_PUMP, List.of(), null, Fluid.WATER, 1, Note.AT_WATER);
        add(new Way(List.of(new Maker(NS + "intake_pump", GO)), List.of(), List.of(), List.of(), new FluidAmount(Fluid.LAVA, (int) Math.round(Echo.LAVA_NETHER * GO)),
                null, null, Note.AT_LAVA));
        flow(MachineSpec.SEEP_JACK, there("seep"), null, Fluid.CRUDE, 1, Note.ON_TOP);
        flow(MachineSpec.BOILER, List.of(), Fluid.WATER, Fluid.STEAM, 1, Note.BURNS_FUEL);
        flow(MachineSpec.HEAT_EXCHANGER, there("ember_reactor"), Fluid.WATER, Fluid.DRY_STEAM, 1, Note.NEEDS_HEAT);
        flow(MachineSpec.HEAT_EXCHANGER, there("ember_reactor"), Fluid.HOT_WATER, Fluid.DRY_STEAM, 1, Note.NEEDS_HEAT);
        flow(MachineSpec.TURBINE, List.of(), Fluid.DRY_STEAM, Fluid.HOT_WATER, Exchange.BACK, Note.NONE);

        for (String cell : List.of("ember_cell", "bright_cell")) {
            add(new Way(List.of(new Maker(NS + "ember_reactor", 0)), one(cell), List.of(), one("spent_cell"), null, null, null, Note.OUT_OF_TUNE));
            add(new Way(List.of(new Maker(NS + "ember_reactor", 0)), one(cell), List.of(), one("glowing_cell"), null, null, null, Note.IN_TUNE));
        }
        List<String> ours = Recipes.items();
        for (Fluid f : Fluid.values()) {
            String full = NS + "drum_" + f.id();
            if (!ours.contains(full)) continue;
            List<Maker> tank = List.of(new Maker(NS + "tank", 0));
            FluidAmount load = new FluidAmount(f, DRUM);
            add(new Way(tank, one("drum"), List.of(load), List.of(new Ing(full, 1)), null, null, null, Note.NONE));
            add(new Way(tank, List.of(new Ing(full, 1)), List.of(), one("drum"), load, null, null, Note.NONE));
        }

        for (String id : "lode_iron lode_copper lode_coal lode_stone".split(" ")) SOURCES.put(NS + id, Source.GROUND);
        SOURCES.put(NS + "lode_ember", Source.FAR_GROUND);
        SOURCES.put(NS + "seep", Source.WELL);
        SOURCES.put(NS + "lode_quartz", Source.NETHER_GROUND);
        SOURCES.put(NS + "lode_glow", Source.NETHER_GROUND);
        SOURCES.put(NS + "lode_ancient", Source.NETHER_DEEP);
        SOURCES.put(NS + "geode", Source.NEST);
        SOURCES.put(NS + "skarn_shard", Source.SKARN);
        SOURCES.put(NS + "star_card", Source.BELL);
        SOURCES.put(NS + "mother_seam", Source.SEAM);
        SOURCES.put(NS + "seam_heart", Source.COLOSSUS);

        for (MachineSpec m : MachineSpec.values()) if (m.fuel()) BURNERS.add(NS + m.id());
        Collections.addAll(BURNERS, NS + "burner_arm", NS + "engine", MC + "furnace", MC + "blast_furnace", MC + "smoker");

        for (String card : "brass verdigris iron tar volt star echo".split(" ")) use(card + "_card", Role.RESEARCH, "reckoner");
        use("bell_cast", Role.CASTING, "great_bell");
        for (Gun gun : Gun.values()) for (Gun.Load l : gun.loads) {
            use(l.item(), Role.AMMO, gun.id);
            // Whatever a rifle fires, the crossbow turret does too; shells and flasks also go into the crawler
            if (gun == Gun.REPEATER) use(l.item(), Role.AMMO, "bolt_turret", "gun_wagon", "skyship");
            if (gun == Gun.LAUNCHER || gun == Gun.LANCE) use(l.item(), Role.AMMO, "crawler");
        }
        use("long_shell", Role.AMMO, "long_gun", "gun_car");
        // Dropped from above, and what keeps it up there
        for (String charge : "blast_charge slow_charge swarm_charge ember_shell".split(" ")) use(charge, Role.AMMO, "skyship");
        for (String hot : "drum_lava ember_cell bright_cell".split(" ")) use(hot, Role.FEEDS, "skyship");
        String[] plated = Arrays.stream(MachineSpec.values()).filter(m -> m.plates() > 0).map(MachineSpec::id).toArray(String[]::new);
        for (String plate : Plate.ids()) use(plate, Role.PLATE, plated);
        for (Plug p : Plug.values()) if (ours.contains(NS + p.id)) use(p.id, Role.PLUG, MC + "iron_helmet", MC + "iron_chestplate", MC + "iron_leggings", MC + "iron_boots");
        use("frame", Role.MENDS, "ember_reactor");
        use("carrier_drone", Role.HOME, "drone_tower");
        use("builder_drone", Role.HOME, "drone_tower");
        use(id(Fluid.STEAM), Role.FEEDS, "steam_engine");
        use(id(Fluid.LAVA), Role.FEEDS, "lava_engine");
        use("echo_crystal", Role.FEEDS, "hush_post");
        use("crystal_clapper", Role.PART, "great_bell");
        for (Fluid oil : List.of(Fluid.CRUDE, Fluid.HEAVY, Fluid.LIGHT)) use(id(oil), Role.FEEDS, "flame_turret");
    }

    /** How a fluid is named here, and on a signal cable. */
    public static String id(Fluid f) {
        return Sig.fluid(f.name());
    }

    /** The fluid of that name; null for an item. */
    public static Fluid fluid(String id) {
        return id.startsWith(Sig.FLUID) ? Fluid.byId(id.substring(Sig.FLUID.length())) : null;
    }

    /** Every way to get it, the simplest first. */
    public static List<Way> making(String id) {
        return MAKING.getOrDefault(id, List.of());
    }

    /** Every way it goes into. */
    public static List<Way> using(String id) {
        return USING.getOrDefault(id, List.of());
    }

    /** What else it is for. */
    public static List<Use> uses(String id) {
        return USES.getOrDefault(id, List.of());
    }

    /** Where it comes from, if not (only) out of a machine; null for everything else. */
    public static Source source(String id) {
        Source s = SOURCES.get(id);
        return s == null && id.startsWith(NS) && id.endsWith("_egg") ? Source.CREATIVE : s;
    }

    /** True if there is anything here about where it comes from. */
    public static boolean explained(String id) {
        return MAKING.containsKey(id) || source(id) != null;
    }

    public static List<Way> all() {
        return Collections.unmodifiableList(ALL);
    }

    /** What burns fuel: bare furnaces, drills, boilers, arms and engines. */
    public static List<String> burners() {
        return Collections.unmodifiableList(BURNERS);
    }

    /** Everything, ours or not, that is made, used or found in any way. */
    public static Set<String> known() {
        Set<String> out = new LinkedHashSet<>(MAKING.keySet());
        out.addAll(USING.keySet());
        out.addAll(SOURCES.keySet());
        out.addAll(USES.keySet());
        return out;
    }

    // ---- putting it together ----

    /** Whoever can make a recipe: the crafting table if that will do, the furnaces, then the machines from the smallest up. */
    private static List<Maker> makers(Recipe r) {
        List<Maker> out = new ArrayList<>();
        if (Recipes.hand().contains(r)) out.add(new Maker(MC + "crafting_table", 0));
        if (r.category() == Category.SMELT) {
            out.add(new Maker(MC + "furnace", FURNACE));
            String in = r.in().get(0).item();
            if (in.startsWith(MC + "raw_") || in.startsWith(NS)) out.add(new Maker(MC + "blast_furnace", BLAST_FURNACE));
        }
        for (MachineSpec m : MachineSpec.values()) {
            if (m.category() != r.category() || m.inputs() < r.in().size() || m.outputs() < r.out().size()) continue;
            out.add(new Maker(NS + m.id(), r.ticks() / m.speed()));
        }
        return out;
    }

    /** The machines that could make a recipe of this many ingredients on a crafting table, with the table itself first: for the game's own recipes. */
    public static List<Maker> table(Recipe r) {
        List<Maker> out = new ArrayList<>();
        out.add(new Maker(MC + "crafting_table", 0));
        out.addAll(makers(r));
        return out;
    }

    private static void dig(String lode, String unit) {
        List<Maker> drills = new ArrayList<>();
        for (MachineSpec m : MachineSpec.values()) if (m.category() == Category.DRILL) drills.add(new Maker(NS + m.id(), MachineSpec.DRILL_TICKS / m.speed()));
        add(new Way(drills, there(lode), List.of(), List.of(new Ing(unit, 1)), null, null, null, Note.ON_TOP));
    }

    private static void flow(MachineSpec m, List<Ing> there, Fluid in, Fluid out, double back, Note note) {
        int n = (int) Math.round(m.speed() * GO);
        add(new Way(List.of(new Maker(NS + m.id(), GO)), there, in == null ? List.of() : List.of(new FluidAmount(in, n)), List.of(),
                new FluidAmount(out, (int) Math.round(n * back)), null, null, note));
    }

    private static List<Ing> one(String id) {
        return List.of(new Ing(full(id), 1));
    }

    private static List<Ing> there(String id) {
        return List.of(new Ing(full(id), 0));
    }

    private static String full(String id) {
        return id.indexOf(':') < 0 ? NS + id : id;
    }

    private static void use(String id, Role role, String... by) {
        List<Use> uses = USES.computeIfAbsent(full(id), k -> new ArrayList<>());
        List<String> all = new ArrayList<>();
        for (Use u : uses) if (u.role == role) all.addAll(u.by);
        for (String b : by) if (!all.contains(full(b))) all.add(full(b));
        uses.removeIf(u -> u.role == role);
        uses.add(new Use(role, List.copyOf(all)));
    }

    private static void add(Way w) {
        ALL.add(w);
        Set<String> out = new HashSet<>(), in = new HashSet<>();
        for (Ing i : w.out) out.add(i.item());
        if (w.fluidOut != null) out.add(id(w.fluidOut.fluid()));
        for (Ing i : w.in) in.add(i.item());
        for (FluidAmount f : w.fluidIn) in.add(id(f.fluid()));
        for (String o : out) MAKING.computeIfAbsent(o, k -> new ArrayList<>()).add(w);
        for (String i : in) USING.computeIfAbsent(i, k -> new ArrayList<>()).add(w);
    }

    private Ways() {}
}
