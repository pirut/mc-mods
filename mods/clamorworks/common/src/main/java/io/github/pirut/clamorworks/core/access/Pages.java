package io.github.pirut.clamorworks.core.access;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Ways;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** All of {@link Ways}, sorted into the pages of recipe viewers of other mods: one for each kind of machine, in the order they come. */
public final class Pages {
    /** What goes in and out of drums, which no machine but a tank does. */
    public static final String DRUMS = "drums";
    private static final String NS = "clamorworks:";
    private static final Map<String, List<Ways.Way>> ALL = new LinkedHashMap<>();

    static {
        for (Ways.Way w : Ways.all()) ALL.computeIfAbsent(of(w), k -> new ArrayList<>()).add(w);
    }

    private static String of(Ways.Way w) {
        MachineSpec m = machine(w);
        return w.recipe() != null ? id(w.recipe().category()) : m == null ? DRUMS : id(m.category());
    }

    public static String id(Category c) {
        return c.name().toLowerCase(Locale.ROOT);
    }

    /** What is on each page, by the page's name: a machine's category in small letters, or {@link #DRUMS}. */
    public static Map<String, List<Ways.Way>> all() {
        return Collections.unmodifiableMap(ALL);
    }

    /** The first of our machines that can do it, which is the simplest; null if it takes none. */
    public static MachineSpec machine(Ways.Way w) {
        for (Ways.Maker m : w.makers()) if (machine(m) != null) return machine(m);
        return null;
    }

    /** Null for what is no machine of ours. */
    public static MachineSpec machine(Ways.Maker m) {
        return m.item().startsWith(NS) ? MachineSpec.byId(m.item().substring(NS.length())) : null;
    }

    /** All of ours that do anything on a page, by item. */
    public static Set<String> makers(String page) {
        Set<String> out = new LinkedHashSet<>();
        for (Ways.Way w : ALL.getOrDefault(page, List.of())) for (Ways.Maker m : w.makers()) if (m.item().startsWith(NS)) out.add(m.item());
        return out;
    }

    private Pages() {}
}
