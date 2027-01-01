import io.github.pirut.clamorworks.core.*;
import java.util.*;
import java.util.stream.*;

/** Prints the machine recipes and the tech tree of the core as JSON for the mock page (see build.py). Not part of the mod. */
public final class DumpCore {
    public static void main(String[] args) {
        System.out.println("{\"recipes\":[" + Recipes.all().stream().map(r -> "{\"id\":" + q(r.id()) + ",\"cat\":" + q(r.category().name()) + ",\"in\":" + ings(r.in()) + ",\"out\":" + ings(r.out())
                + ",\"ticks\":" + r.ticks() + ",\"tech\":" + q(r.tech()) + "}").collect(Collectors.joining(",\n"))
                + "],\n\"techs\":[" + TechTree.all().stream().map(t -> "{\"id\":" + q(t.id()) + ",\"name\":" + q(t.name()) + ",\"blurb\":" + q(t.blurb()) + ",\"icon\":" + q(shortId(t.icon()))
                + ",\"needs\":[" + t.needs().stream().map(DumpCore::q).collect(Collectors.joining(",")) + "],\"cards\":{" + new TreeMap<>(t.cards()).entrySet().stream().map(e -> q(shortId(e.getKey())) + ":" + e.getValue()).collect(Collectors.joining(","))
                + "},\"units\":" + t.units() + ",\"x\":" + t.x() + ",\"y\":" + t.y() + "}").collect(Collectors.joining(",\n"))
                // what the handbook shows: every way to make something, where the rest comes from, and the numbers of the machines
                + "],\n\"ways\":[" + Ways.all().stream().map(w -> "{\"by\":[" + w.makers().stream().map(m -> "[" + q(shortId(m.item())) + "," + Math.round(m.ticks() * 10) / 10.0 + "]").collect(Collectors.joining(",")) + "],\"in\":" + ings(w.in()) + ",\"fin\":" + fluids(w.fluidIn())
                + ",\"out\":" + ings(w.out()) + ",\"fout\":" + fluids(w.fluidOut() == null ? List.of() : List.of(w.fluidOut())) + ",\"tech\":" + q(w.tech()) + ",\"note\":" + q(w.note().name()) + "}").collect(Collectors.joining(",\n"))
                + "],\n\"things\":{" + Ways.known().stream().sorted().map(id -> q(key(id)) + ":{\"from\":" + q(Ways.source(id) == null ? null : Ways.source(id).name()) + ",\"uses\":[" + Ways.uses(id).stream().map(u -> "[" + q(u.role().name()) + ","
                + u.by().stream().map(b -> q(shortId(b))).collect(Collectors.joining(",", "[", "]")) + "]").collect(Collectors.joining(",")) + "],\"ours\":" + id.startsWith("clamorworks:") + "}").collect(Collectors.joining(",\n"))
                + "},\n\"fluids\":{" + Arrays.stream(Fluid.values()).map(f -> q(f.id()) + ":" + (f.color() & 0xffffff)).collect(Collectors.joining(","))
                + "},\n\"specs\":{" + Arrays.stream(MachineSpec.values()).map(s -> q(s.id()) + ":{\"cat\":" + q(s.category().name()) + ",\"use\":" + s.powerUse() + ",\"make\":" + s.powerMake() + ",\"store\":" + s.store() + ",\"fuel\":" + s.fuel() + ",\"din\":" + s.din() + ",\"speed\":" + s.speed()
                + ",\"wide\":" + (s.radius() * 2 + 1) + ",\"high\":" + s.height() + ",\"tank\":" + s.tank() + "}").collect(Collectors.joining(",\n")) + "}}");
    }

    private static String ings(List<Ing> l) { return "[" + l.stream().map(i -> "[" + q(shortId(i.item())) + "," + i.count() + "]").collect(Collectors.joining(",")) + "]"; }
    private static String fluids(List<FluidAmount> l) { return "[" + l.stream().map(f -> "[" + q(key(Ways.id(f.fluid()))) + "," + f.amount() + "]").collect(Collectors.joining(",")) + "]"; }
    /** Fluids keep their mark, so that none is mistaken for an item. */
    private static String key(String id) { return id.startsWith("fluid:") ? id : shortId(id); }
    private static String shortId(String id) { return id.substring(id.indexOf(':') + 1); }
    private static String q(String s) { return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
}
