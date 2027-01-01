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
                + "},\"units\":" + t.units() + ",\"x\":" + t.x() + ",\"y\":" + t.y() + "}").collect(Collectors.joining(",\n")) + "]}");
    }

    private static String ings(List<Ing> l) { return "[" + l.stream().map(i -> "[" + q(shortId(i.item())) + "," + i.count() + "]").collect(Collectors.joining(",")) + "]"; }
    private static String shortId(String id) { return id.substring(id.indexOf(':') + 1); }
    private static String q(String s) { return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
}
