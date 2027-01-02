package io.github.pirut.clamorworks.core.craft;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** All that can be made by hand, by what comes out. Ours come before the game's own. Doesn't change once it is made, but isn't for two threads. */
public final class Deeds {
    /** Ours alone. */
    public static final Deeds OURS = new Deeds(List.of());
    private final Map<String, List<Deed>> making = new LinkedHashMap<>();
    private final Map<String, Set<Deed>> under = new HashMap<>();

    public Deeds(Collection<Deed> theGames) {
        for (Recipe r : Recipes.in(Category.CRAFT)) if (byHand(r)) add(of(r));
        for (Deed d : theGames) add(d);
    }

    /** Whether hands can do it at all, research aside. */
    public static boolean byHand(Recipe r) {
        return r.category() == Category.CRAFT && r.fluidIn().isEmpty() && r.fluidOut() == null && r.out().size() == 1 && !r.in().isEmpty();
    }

    /** One of ours, at the pace of a stone fabricator. */
    private static Deed of(Recipe r) {
        List<Deed.Need> in = new ArrayList<>();
        for (Ing i : r.in()) in.add(new Deed.Need(List.of(i.item()), i.count()));
        return new Deed(r.id(), r.tech(), in, r.out().get(0), (int) Math.ceil(r.ticks() / MachineSpec.STONE_FABRICATOR.speed()));
    }

    private void add(Deed d) {
        making.computeIfAbsent(d.out().item(), k -> new ArrayList<>()).add(d);
    }

    /** The ways to make it by hand. */
    public List<Deed> making(String item) {
        return making.getOrDefault(item, List.of());
    }

    /** For how many things {@link #under} has an answer ready. */
    public int remembered() {
        return under.size();
    }

    /** Every deed that can have a part in making it, however far down. */
    Set<Deed> under(String item) {
        // Names come from clients too: what nobody can make isn't worth remembering
        if (!making.containsKey(item)) return Set.of();
        return under.computeIfAbsent(item, k -> {
            Set<Deed> out = new HashSet<>();
            Set<String> seen = new HashSet<>();
            Deque<String> todo = new ArrayDeque<>(List.of(item));
            while (!todo.isEmpty()) {
                String next = todo.poll();
                if (!seen.add(next)) continue;
                for (Deed d : making(next)) if (out.add(d)) for (Deed.Need n : d.in()) todo.addAll(n.any());
            }
            return out;
        });
    }
}
