package io.github.pirut.clamorworks.core.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which block is the next better one of its kind: what the Upgrade Marker goes by. Full ids, slowest first. */
public final class Tiers {
    public enum Step { UP, TOP, DOWN }

    private static final Map<String, List<String>> CHAIN = new LinkedHashMap<>();

    static {
        add("clamorworks:stone_belt", "clamorworks:iron_belt", "clamorworks:diamond_belt", "clamorworks:netherite_belt");
        add("clamorworks:stone_dive", "clamorworks:iron_dive", "clamorworks:diamond_dive", "clamorworks:netherite_dive");
        add("clamorworks:stone_divider", "clamorworks:iron_divider", "clamorworks:diamond_divider", "clamorworks:netherite_divider");
        add("clamorworks:burner_arm", "clamorworks:swing_arm", "clamorworks:quick_arm", "clamorworks:bulk_arm");
        add("clamorworks:stone_fabricator", "clamorworks:iron_fabricator", "clamorworks:diamond_fabricator", "clamorworks:netherite_fabricator");
        add("minecraft:furnace", "minecraft:blast_furnace");
        add("minecraft:rail", "clamorworks:high_speed_rail");
    }

    /** One more line of blocks that do the same, the worst first. Blocks that don't exist in this game are skipped over. */
    public static void add(String... ids) {
        List<String> chain = List.of(ids);
        for (String id : chain) CHAIN.put(id, chain);
    }

    /** Whether two blocks are the same thing in two tiers. */
    public static boolean alike(String a, String b) {
        return !a.equals(b) && CHAIN.getOrDefault(a, List.of()).contains(b);
    }

    /**
     * What to change a block into; null if it stays as it is.
     *
     * @param exists tells which ids there are
     */
    public static String after(String id, Step step, java.util.function.Predicate<String> exists) {
        List<String> chain = new ArrayList<>(CHAIN.getOrDefault(id, List.of()));
        chain.removeIf(s -> !s.equals(id) && !exists.test(s));
        int at = chain.indexOf(id);
        if (at < 0) return null;
        int to = switch (step) {
            case UP -> at + 1;
            case TOP -> chain.size() - 1;
            case DOWN -> at - 1;
        };
        return to < 0 || to >= chain.size() || to == at ? null : chain.get(to);
    }

    private Tiers() {}
}
