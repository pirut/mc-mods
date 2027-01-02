package io.github.pirut.clamorworks.core.craft;

import io.github.pirut.clamorworks.core.Ing;
import java.util.List;

/**
 * Something a player can make with bare hands: a recipe with neither fluid nor heat. {@code ticks} is what one round takes by hand. {@code tech}
 * is null for what is known from the start. Ids of the game's own recipes have a colon in them ("minecraft:chest"), ours have none.
 */
public record Deed(String id, String tech, List<Need> in, Ing out, int ticks) {
    /** So many of any of these, also mixed. */
    public record Need(List<String> any, int count) {
        public Need {
            any = List.copyOf(any);
            if (any.isEmpty() || count <= 0) throw new IllegalArgumentException("needs nothing");
        }
    }

    public Deed {
        in = List.copyOf(in);
        if (in.isEmpty() || out.count() <= 0 || ticks <= 0) throw new IllegalArgumentException(id);
    }

    public boolean ours() {
        return id.indexOf(':') < 0;
    }
}
