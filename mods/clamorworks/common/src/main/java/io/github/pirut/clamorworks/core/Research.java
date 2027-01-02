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
    /** How often each endless tech has been finished; those at least once are in {@link #done} too. */
    public final Map<String, Integer> levels = new HashMap<>();
    /** How often a great bell has been rung in this world. */
    public int rings;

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
            if (t != null) sum += t.bonus().getOrDefault(key, 0.0) * Math.max(1, level(id));
        }
        return sum + rings * TechTree.ring(key);
    }

    /** How often a tech has been finished: 0 or 1, or more for an endless one. */
    public int level(String id) {
        return TechTree.endless(id) ? levels.getOrDefault(id, done.contains(id) ? 1 : 0) : done.contains(id) ? 1 : 0;
    }

    /** Units it takes now: an endless tech costs more every time. */
    public int units(Tech t) {
        return TechTree.units(t, level(t.id()));
    }

    /** All needs are done and it is not done itself. Never for what takes a deed and no cards ({@link TechTree#deed}). */
    public boolean canStart(String id) {
        Tech t = TechTree.byId(id);
        return t != null && TechTree.deed(id) == null && (!done.contains(id) || TechTree.endless(id)) && done.containsAll(t.needs());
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
        return t == null ? 0 : Math.min(1, progress / units(t));
    }

    /** Adds progress, in units; true when that finished the tech (it is then in {@link #done} and nothing is current). */
    public boolean work(double units) {
        Tech t = current == null ? null : TechTree.byId(current);
        if (t == null || units <= 0) return false;
        progress += units;
        if (progress < units(t) - 1e-6) return false;
        if (TechTree.endless(current)) levels.put(current, level(current) + 1);
        done.add(current);
        current = null;
        progress = 0;
        return true;
    }
}
