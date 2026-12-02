package io.github.pirut.bloodfeud.feud;

import java.util.List;
import java.util.UUID;

/**
 * Something that happened on paper, for the players it matters to.
 *
 * @param kind     what sort of thing it was
 * @param text     what to tell players
 * @param dimension where it happened
 * @param x        roughly where (x)
 * @param z        roughly where (z)
 * @param brutes   the Brutes it is about
 * @param msg      the same, as a message every language can tell (null for a line from before)
 */
public record News(Kind kind, String text, String dimension, int x, int z, List<UUID> brutes, Msg msg) {
    public News(Kind kind, String text, String dimension, int x, int z, List<UUID> brutes) {
        this(kind, text, dimension, x, z, brutes, null);
    }

    /** What happened, in a player's language ({@link #text} is the English). */
    public String text(Lang lang) {
        return msg == null ? text : msg.render(lang);
    }

    public enum Kind { ROSE, FORMED, JOINED, GREW, SETTLED, CHALLENGE, RAID, SWALLOWED, CROWNED, SPLIT, RETURNED, HUNTING, FADED, PACT, TRADE }
}
