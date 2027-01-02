import io.github.pirut.clamorworks.core.*;
import io.github.pirut.clamorworks.core.craft.*;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.settings.*;
import io.github.pirut.clamorworks.core.works.*;
import io.github.pirut.clamorworks.logistics.*;
import java.util.*;
import java.util.stream.*;

/** Prints the machine recipes and the tech tree of the core as JSON for the mock page (see build.py). Not part of the mod. */
public final class DumpCore {
    public static void main(String[] args) {
        System.out.println("{\"recipes\":[" + Recipes.all().stream().map(r -> "{\"id\":" + q(r.id()) + ",\"cat\":" + q(r.category().name()) + ",\"in\":" + ings(r.in()) + ",\"out\":" + ings(r.out())
                + ",\"ticks\":" + r.ticks() + ",\"tech\":" + q(r.tech()) + "}").collect(Collectors.joining(",\n"))
                + "],\n\"techs\":[" + TechTree.all().stream().map(t -> "{\"id\":" + q(t.id()) + ",\"name\":" + q(t.name()) + ",\"blurb\":" + q(t.blurb()) + ",\"icon\":" + q(shortId(t.icon()))
                + ",\"needs\":[" + t.needs().stream().map(DumpCore::q).collect(Collectors.joining(",")) + "],\"cards\":{" + new TreeMap<>(t.cards()).entrySet().stream().map(e -> q(shortId(e.getKey())) + ":" + e.getValue()).collect(Collectors.joining(","))
                + "},\"deed\":" + q(TechTree.deed(t.id())) + ",\"endless\":" + TechTree.endless(t.id()) + ",\"bonus\":{" + new TreeMap<>(t.bonus()).entrySet().stream().map(e -> q(e.getKey()) + ":" + e.getValue()).collect(Collectors.joining(","))
                + "},\"units\":" + t.units() + ",\"x\":" + t.x() + ",\"y\":" + t.y() + "}").collect(Collectors.joining(",\n"))
                // what the handbook shows: every way to make something, where the rest comes from, and the numbers of the machines
                + "],\n\"ways\":[" + Ways.all().stream().map(w -> "{\"by\":[" + w.makers().stream().map(m -> "[" + q(shortId(m.item())) + "," + Math.round(m.ticks() * 10) / 10.0 + "]").collect(Collectors.joining(",")) + "],\"in\":" + ings(w.in()) + ",\"fin\":" + fluids(w.fluidIn())
                + ",\"out\":" + ings(w.out()) + ",\"fout\":" + fluids(w.fluidOut() == null ? List.of() : List.of(w.fluidOut())) + ",\"tech\":" + q(w.tech()) + ",\"note\":" + q(w.note().name()) + "}").collect(Collectors.joining(",\n"))
                + "],\n\"things\":{" + Ways.known().stream().sorted().map(id -> q(key(id)) + ":{\"from\":" + q(Ways.source(id) == null ? null : Ways.source(id).name()) + ",\"uses\":[" + Ways.uses(id).stream().map(u -> "[" + q(u.role().name()) + ","
                + u.by().stream().map(b -> q(shortId(b))).collect(Collectors.joining(",", "[", "]")) + "]").collect(Collectors.joining(",")) + "],\"ours\":" + id.startsWith("clamorworks:") + "}").collect(Collectors.joining(",\n"))
                + "},\n\"fluids\":{" + Arrays.stream(Fluid.values()).map(f -> q(f.id()) + ":" + (f.color() & 0xffffff)).collect(Collectors.joining(","))
                + "},\n\"specs\":{" + Arrays.stream(MachineSpec.values()).map(s -> q(s.id()) + ":{\"cat\":" + q(s.category().name()) + ",\"use\":" + s.powerUse() + ",\"make\":" + s.powerMake() + ",\"store\":" + s.store() + ",\"fuel\":" + s.fuel() + ",\"din\":" + s.din() + ",\"speed\":" + s.speed()
                + ",\"wide\":" + (s.radius() * 2 + 1) + ",\"high\":" + s.height() + ",\"tank\":" + s.tank() + "}").collect(Collectors.joining(",\n"))
                + "},\n\"deeds\":[" + hands() + "],\n\"settings\":[" + settings() + "],\n\"presets\":[" + AllSettings.PRESETS.stream().map(p -> "{\"id\":" + q(p.id()) + ",\"name\":" + q(p.name()) + ",\"line\":" + q(p.line())
                + ",\"values\":" + new TreeMap<>(p.values()).entrySet().stream().map(e -> q(e.getKey()) + ":" + q(e.getValue())).collect(Collectors.joining(",", "{", "}")) + "}").collect(Collectors.joining(","))
                + "],\n\"belts\":{" + Arrays.stream(BeltTier.values()).map(b -> q(b.id) + ":" + Planner.perMinute(b)).collect(Collectors.joining(",")) + "},\n\"echo\":" + echo() + ",\n\"plans\":{" + plans() + "}}");
    }

    /** What bare hands can make, and how long a round takes. */
    private static String hands() {
        List<String> out = new ArrayList<>();
        for (Recipe r : Recipes.in(Category.CRAFT)) for (Deed d : Deeds.byHand(r) ? Deeds.OURS.making(r.out().get(0).item()) : List.<Deed>of()) {
            if (!d.id().equals(r.id())) continue;
            out.add("{\"out\":" + q(shortId(d.out().item())) + ",\"n\":" + d.out().count() + ",\"ticks\":" + d.ticks() + ",\"tech\":" + q(d.tech()) + ",\"in\":"
                    + ings(d.in().stream().map(n -> new Ing(n.any().get(0), n.count())).toList()) + "}");
        }
        return String.join(",\n", out);
    }

    private static String settings() {
        List<String> out = new ArrayList<>();
        for (Setting.Side side : Setting.Side.values()) for (Setting s : AllSettings.of(side)) out.add("{\"id\":" + q(s.id) + ",\"name\":" + q(s.name) + ",\"line\":" + q(s.line) + ",\"kind\":" + q(s.kind.name()) + ",\"side\":" + q(side.name())
                + ",\"holds\":" + q(s.holds.name()) + ",\"normal\":" + q(s.normal) + ",\"least\":" + s.least + ",\"most\":" + s.most + ",\"step\":" + s.step + ",\"choices\":["
                + s.choices.stream().map(c -> "[" + q(c.id()) + "," + q(c.name()) + "," + q(c.line()) + "]").collect(Collectors.joining(",")) + "]}");
        return String.join(",\n", out);
    }

    /** How loud the page's Nether works get in the game's own noise field, once a second for ten minutes, and what the sound-powered machines make of that. */
    private static String echo() {
        MachineSpec[] yard = {MachineSpec.BORE, MachineSpec.BORE, MachineSpec.BORE, MachineSpec.LAVA_ENGINE, MachineSpec.ECHO_CHAMBER, MachineSpec.ECHO_CHAMBER, MachineSpec.ECHO_CHAMBER, MachineSpec.NETHERITE_FABRICATOR, MachineSpec.DEEP_DRILL};
        List<String> out = new ArrayList<>();
        for (int n = 0; n <= yard.length; n++) {
            DinField f = new DinField(true);
            for (int t = 0; t < 600; t++) {
                for (int i = 0; i < n; i++) f.add(0, 0, yard[i].din() * 20);
                f.step();
            }
            double here = f.at(0, 0);
            out.add("[" + q(n == 0 ? null : yard[n - 1].id()) + "," + Math.round(here) + "," + Math.round(Echo.pace(here, true) * 100) / 100.0 + "," + Math.round(MachineSpec.DIN_DYNAMO.powerMake() * Echo.hum(here, 1)) + "]");
        }
        return "[" + String.join(",", out) + "]";
    }

    /** For everything that machines can make: the plan for sixty a minute, with all of the Overworld's research done. Everything in a plan but whole machines grows with the amount. */
    private static String plans() {
        Research r = new Research();
        for (Tech t : TechTree.all()) if (t.y() < 24) r.done.add(t.id());
        List<String> wanted = new ArrayList<>(Ways.known().stream().filter(id -> !Ways.making(id).isEmpty()).sorted().toList()), out = new ArrayList<>();
        wanted.add(0, Planner.POWER);
        for (String id : wanted) {
            StringBuilder b = new StringBuilder(q(key(id)) + ":[");
            for (boolean power : new boolean[] {false, true}) {
                Order o = new Order(id, 60);
                o.research = r;
                o.power = power;
                Plan p;
                try { p = Planner.plan(o); } catch (RuntimeException e) { p = null; }
                if (power) b.append(",");
                b.append(p == null || p.empty() ? "null" : plan(p));
            }
            out.add(b.append("]").toString());
        }
        return String.join(",\n", out);
    }

    private static String plan(Plan p) {
        List<Plan.Step> steps = p.steps();
        return "{\"steps\":[" + steps.stream().map(s -> "[" + q(key(s.product())) + "," + q(shortId(s.machine())) + "," + num(s.count()) + "," + num(s.power()) + "," + num(s.noise()) + "," + s.arms() + "," + flows(s.in()) + "," + flows(s.out()) + "," + q(s.missing()) + "]").collect(Collectors.joining(","))
                + "],\"raw\":" + flows(p.raw()) + ",\"over\":[" + p.surplus().stream().map(s -> "[" + q(key(s.item())) + "," + num(s.perMinute()) + "," + (s.burns() ? 1 : 0) + "]").collect(Collectors.joining(",")) + "],\"missing\":[" + p.missing().stream().map(t -> q(t.id())).collect(Collectors.joining(","))
                + "],\"tree\":" + node(p.trees().get(0), steps, 0) + ",\"belt\":" + q(p.belt().id) + ",\"arm\":" + q(p.arm().id) + ",\"armPower\":" + num(p.totals().armPower()) + ",\"power\":" + num(p.totals().power()) + ",\"most\":" + num(p.totals().most()) + ",\"made\":" + num(p.totals().made()) + "}";
    }

    private static String flows(List<Plan.Flow> l) { return "[" + l.stream().map(f -> "[" + q(key(f.item())) + "," + num(f.perMinute()) + "]").collect(Collectors.joining(",")) + "]"; }

    private static String node(Plan.Node n, List<Plan.Step> steps, int deep) {
        return "[" + q(key(n.item())) + "," + num(n.perMinute()) + "," + (n.step() == null ? -1 : steps.indexOf(n.step())) + "," + num(n.count()) + "," + n.kind().ordinal() + ",[" + (deep > 9 ? "" : n.in().stream().map(i -> node(i, steps, deep + 1)).collect(Collectors.joining(","))) + "]]";
    }

    /** Five digits are plenty. */
    private static String num(double n) { return n == Math.rint(n) ? String.valueOf((long) n) : new java.math.BigDecimal(n).round(new java.math.MathContext(6)).stripTrailingZeros().toPlainString(); }

    private static String ings(List<Ing> l) { return "[" + l.stream().map(i -> "[" + q(shortId(i.item())) + "," + i.count() + "]").collect(Collectors.joining(",")) + "]"; }
    private static String fluids(List<FluidAmount> l) { return "[" + l.stream().map(f -> "[" + q(key(Ways.id(f.fluid()))) + "," + f.amount() + "]").collect(Collectors.joining(",")) + "]"; }
    /** Fluids keep their mark, so that none is mistaken for an item. */
    private static String key(String id) { return id.startsWith("fluid:") || id.indexOf(':') < 0 ? id : shortId(id); }
    private static String shortId(String id) { return id.substring(id.indexOf(':') + 1); }
    private static String q(String s) { return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
}
