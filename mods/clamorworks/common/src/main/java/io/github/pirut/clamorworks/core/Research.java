package io.github.pirut.clamorworks.core;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** What one world has researched. All fields are plain so they can be saved and synced as they are. */
public final class Research {
    public final Set<String> done = new LinkedHashSet<>();
    /** The tech being worked on, or null. */
    public String current;
    /** Units done of {@link #current}. */
    public double progress;
    /** Units done of techs that were put aside. */
    public final Map<String, Double> aside = new HashMap<>();

    /** True when done. Null (no tech needed) is always true. */
    public boolean has(String tech) {
        return tech == null || done.contains(tech);
    }

    public boolean knows(Recipe recipe) {
        return has(recipe.tech());
    }

    /** Sum of a bonus over everything done; 0 when there is none. Keys are in {@link TechTree}. */
    public double bonus(String key) {
        double sum = 0;
        for (String id : done) {
            Tech t = TechTree.byId(id);
            if (t != null) sum += t.bonus().getOrDefault(key, 0.0);
        }
        return sum;
    }

    /** All needs are done and it is not done itself. */
    public boolean canStart(String id) {
        Tech t = TechTree.byId(id);
        return t != null && !done.contains(id) && done.containsAll(t.needs());
    }

    /** Picks what to work on; work on the last one is kept. False when it cannot be researched now. */
    public boolean start(String id) {
        if (!canStart(id)) return false;
        if (id.equals(current)) return true;
        if (current != null && progress > 0) aside.put(current, progress);
        current = id;
        Double kept = aside.remove(id);
        progress = kept == null ? 0 : kept;
        return true;
    }

    /** 0..1 for the current tech. */
    public double fraction() {
        Tech t = current == null ? null : TechTree.byId(current);
        return t == null ? 0 : Math.min(1, progress / t.units());
    }

    /** Adds progress, in units; true when that finished the tech (it is then in {@link #done} and nothing is current). */
    public boolean work(double units) {
        Tech t = current == null ? null : TechTree.byId(current);
        if (t == null || units <= 0) return false;
        progress += units;
        if (progress < t.units() - 1e-6) return false;
        done.add(current);
        current = null;
        progress = 0;
        return true;
    }
}
