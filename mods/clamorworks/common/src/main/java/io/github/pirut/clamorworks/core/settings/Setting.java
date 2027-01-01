package io.github.pirut.clamorworks.core.settings;

import java.util.List;
import java.util.Locale;

/**
 * One thing that can be set: what it is called, what it may be, and what it is now. All of them are in {@link AllSettings}. Values are kept as
 * the text that stands in the file, so a screen, a command, a packet and the file all speak of the same thing.
 */
public final class Setting {
    /** The world's are decided by the server; the others are each player's own. */
    public enum Side { WORLD, OWN }

    /** When a change takes hold. */
    public enum Holds { AT_ONCE, NEW_LAND, RESTART }

    public enum Kind { SWITCH, WHOLE, NUMBER, CHOICE }

    /** One of several: what stands in the file, what a player reads, and what that means. */
    public record Choice(String id, String name, String line) {}

    /** No value is longer: whatever somebody sends. */
    private static final int LONGEST = 40;

    public final String id, name;
    /** What it does, in one plain sentence without the full stop. */
    public final String line;
    public final Kind kind;
    public final Side side;
    public final Holds holds;
    /** What it is if nobody says anything else. */
    public final String normal;
    /** For numbers: the range, and how far one click goes. */
    public final double least, most, step;
    public final List<Choice> choices;

    private volatile String value;
    private volatile double number;

    private Setting(Kind kind, Side side, Holds holds, String id, String name, String line, String normal, double least, double most, double step, List<Choice> choices) {
        this.kind = kind;
        this.side = side;
        this.holds = holds;
        this.id = id;
        this.name = name;
        this.line = line;
        this.normal = normal;
        this.least = least;
        this.most = most;
        this.step = step;
        this.choices = choices;
        if (!normal.equals(read(normal))) throw new IllegalArgumentException(id + " can't be " + normal);
        put(normal);
    }

    static Setting onOff(Side side, Holds holds, String id, String name, String line, boolean normal) {
        return new Setting(Kind.SWITCH, side, holds, id, name, line, String.valueOf(normal), 0, 1, 1, List.of());
    }

    static Setting whole(Side side, Holds holds, String id, String name, String line, int normal, int least, int most, int step) {
        return new Setting(Kind.WHOLE, side, holds, id, name, line, String.valueOf(normal), least, most, step, List.of());
    }

    static Setting number(Side side, Holds holds, String id, String name, String line, double normal, double least, double most, double step) {
        return new Setting(Kind.NUMBER, side, holds, id, name, line, write(normal), least, most, step, List.of());
    }

    static Setting choice(Side side, Holds holds, String id, String name, String line, String normal, Choice... choices) {
        return new Setting(Kind.CHOICE, side, holds, id, name, line, normal, 0, choices.length - 1, 1, List.of(choices));
    }

    // ------------------------------------------------------------------ now

    public String value() {
        return value;
    }

    public boolean on() {
        return number != 0;
    }

    public int whole() {
        return (int) number;
    }

    public double number() {
        return number;
    }

    /** True if it was something else. The text has to be one that {@link #read} gave. */
    boolean put(String text) {
        if (text.equals(value)) return false;
        number = toNumber(text);
        value = text;
        return true;
    }

    // ------------------------------------------------------------------ text and numbers

    /** What a text means for this setting, as it is written to the file: a number out of range becomes the nearest in it. Null if it means nothing. */
    public String read(String text) {
        if (text == null || text.length() > LONGEST) return null;
        String t = text.trim().toLowerCase(Locale.ROOT);
        switch (kind) {
            case SWITCH -> {
                return switch (t) {
                    case "true", "on", "yes" -> "true";
                    case "false", "off", "no" -> "false";
                    default -> null;
                };
            }
            case CHOICE -> {
                for (Choice c : choices) if (c.id.equals(t)) return c.id;
                return null;
            }
            default -> {
                double n;
                try {
                    n = Double.parseDouble(t);
                } catch (NumberFormatException e) {
                    return null;
                }
                return Double.isNaN(n) ? null : from(n);
            }
        }
    }

    /** The text for a number: the value itself, 0 or 1 for a switch, which one for a choice. */
    public String from(double n) {
        double in = Math.max(least, Math.min(most, n));
        return switch (kind) {
            case SWITCH -> String.valueOf(in >= 0.5);
            case CHOICE -> choices.get((int) Math.round(in)).id;
            case WHOLE -> String.valueOf(Math.round(in));
            case NUMBER -> write(in);
        };
    }

    /** The other way round, for a text that {@link #read} gave. */
    public double toNumber(String text) {
        return switch (kind) {
            case SWITCH -> text.equals("true") ? 1 : 0;
            case CHOICE -> {
                for (int i = 0; i < choices.size(); i++) if (choices.get(i).id.equals(text)) yield i;
                yield 0;
            }
            default -> Double.parseDouble(text);
        };
    }

    /** At most two digits after the point, and no more than it takes. */
    private static String write(double n) {
        long hundredths = Math.round(n * 100);
        if (hundredths % 100 == 0) return String.valueOf(hundredths / 100);
        String s = String.format(Locale.ROOT, "%.2f", hundredths / 100.0);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }

    /** The comment over it in the file, a line each. */
    List<String> comment() {
        StringBuilder b = new StringBuilder(line).append(". ");
        switch (kind) {
            case SWITCH -> b.append("true or false");
            case CHOICE -> {
                for (int i = 0; i < choices.size(); i++) b.append(i == 0 ? "" : "; ").append(choices.get(i).id).append(": ").append(choices.get(i).line);
            }
            default -> b.append(write(least)).append(" to ").append(write(most));
        }
        b.append(". Normally ").append(normal).append('.');
        if (holds == Holds.RESTART) b.append(" Needs a restart.");
        if (holds == Holds.NEW_LAND) b.append(" Only matters for land that nobody has seen yet.");
        return List.of(b.toString());
    }
}
