package io.github.pirut.clamorworks.core.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Any other block on a cable: says what the game tells it to, and checks the block's condition. */
public final class Tie implements SignalGraph.Brain {
    /**
     * @param send  tell the cable what the block has to tell
     * @param when  its condition, or null for none
     * @param show  signs: what to show, line by line
     * @param alarm note blocks: tell all players as well
     */
    public record Settings(boolean send, Condition when, List<String> show, boolean alarm) {
        public static final int MOST_SHOWN = 4;

        public Settings with(Condition when) {
            return new Settings(send, when, show, alarm);
        }

        public String text() {
            StringBuilder b = new StringBuilder(send ? "1" : "0").append('\t').append(alarm ? "1" : "0").append('\t').append(when == null ? "\t\t" : when.text());
            for (String s : show) b.append('\t').append(s);
            return b.toString();
        }

        /** Null if it is no good. */
        public static Settings parse(String s) {
            String[] p = s == null ? new String[0] : s.split("\t", -1);
            if (p.length < 5 || p.length > 5 + MOST_SHOWN) return null;
            Condition when = p[2].isEmpty() ? null : Condition.parse(p[2], p[3], p[4]);
            if (when == null && !p[2].isEmpty()) return null;
            List<String> show = new ArrayList<>();
            for (int i = 5; i < p.length; i++) {
                if (!Sig.valid(p[i])) return null;
                show.add(p[i]);
            }
            return new Settings(p[0].equals("1"), when, List.copyOf(show), p[1].equals("1"));
        }
    }

    private Settings set;
    private Signals words = Signals.NONE;
    private boolean met = true;
    /** The condition is new, or this was just loaded: it has not been looked at yet. */
    private boolean unsure = true;
    /** The block wants to hear everything, condition or not. */
    public boolean curious;
    /** Goes up whenever it heard something new. */
    private int heard;

    public Tie(Settings set) {
        this.set = set;
    }

    public Settings set() {
        return set;
    }

    /** Wake the node afterwards. */
    public void set(Settings set) {
        if (!Objects.equals(this.set.when, set.when)) unsure = true;
        this.set = set;
    }

    /** What the block tells. Wake the node afterwards, or hand it to {@link SignalGraph#say} as well. */
    public void words(Signals words) {
        this.words = words;
    }

    /** Whether the condition was met when it last heard something; true without one. */
    public boolean met() {
        return met;
    }

    /** Whether {@link #met} is the answer to the condition as it is now, and not to an older one or to none. */
    public boolean sure() {
        return !unsure;
    }

    public int heard() {
        return heard;
    }

    @Override
    public boolean deaf() {
        return set.when == null && !curious;
    }

    @Override
    public Signals think(In in) {
        met = set.when == null || set.when.test(in);
        unsure = false;
        heard++;
        return set.send ? words : Signals.NONE;
    }
}
