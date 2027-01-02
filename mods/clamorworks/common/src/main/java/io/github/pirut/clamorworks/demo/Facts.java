package io.github.pirut.clamorworks.demo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** How a part of the demo is doing: numbers to read, and what has to hold before it counts as working. */
public final class Facts {
    private final Map<String, String> values = new LinkedHashMap<>();
    private final List<String> failed = new ArrayList<>();
    private int needs;

    public Facts put(String name, Object value) {
        values.put(name, String.valueOf(value));
        return this;
    }

    public Facts put(String name, int value) {
        return put(name, (Object) value);
    }

    /** With one digit after the point. */
    public Facts put(String name, double value) {
        return put(name, (Object) String.format(Locale.ROOT, "%.1f", value));
    }

    /** A hard condition. What it is about should be among the values. */
    public Facts need(String name, boolean holds) {
        needs++;
        if (!holds) failed.add(name);
        return this;
    }

    /** All conditions hold, and there is at least one. */
    public boolean works() {
        return needs > 0 && failed.isEmpty();
    }

    public List<String> failed() {
        return failed;
    }

    public String get(String name) {
        return values.get(name);
    }

    /** Everything, with {@code works} and {@code missing} (the conditions that don't hold) at the end. */
    public Map<String, String> all() {
        Map<String, String> out = new LinkedHashMap<>(values);
        out.put("works", String.valueOf(works()));
        out.put("missing", failed.isEmpty() ? "nothing" : String.join(",", failed));
        return out;
    }

    /** One line of name=value, for logs and scripts. */
    @Override
    public String toString() {
        return all().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(" "));
    }
}
