package io.github.pirut.clamorworks.core.logic;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Names of signals, the things a cable carries a number for. A signal is a string:
 *
 * <ul>
 * <li>an item, by its full id: {@code minecraft:iron_ingot}
 * <li>{@code fluid:water}, {@code fluid:crude} ...: a fluid, by its name in lower case
 * <li>{@code letter:a} to {@code letter:z} and {@code letter:0} to {@code letter:9}: free for the player to use
 * <li>{@code color:red} and the other 15 dyes: the same
 * <li>{@code stat:power_made} ...: how something is doing; see {@link #STATS}
 * <li>{@code name:Coal needed}: anything a player typed, up to {@link #LONGEST} characters
 * </ul>
 *
 * Inside the networks each string stands for a small whole number, which lasts as long as the game runs: never save one.
 */
public final class Sig {
    public static final String FLUID = "fluid:", LETTER = "letter:", COLOR = "color:", STAT = "stat:", NAME = "name:";
    public static final int LONGEST = 24;
    public static final String LETTERS = "abcdefghijklmnopqrstuvwxyz0123456789";
    public static final List<String> COLORS = List.of("white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow", "lime", "green", "cyan",
            "light_blue", "blue", "purple", "magenta", "pink");

    public static final String REDSTONE = "stat:redstone", FULL = "stat:full", WORKING = "stat:working", PROGRESS = "stat:progress",
            POWER_MADE = "stat:power_made", POWER_WANTED = "stat:power_wanted", POWER_STORED = "stat:power_stored", POWER_ROOM = "stat:power_room",
            POWER_GOT = "stat:power_got", TRAINS = "stat:trains", DRONES = "stat:drones", DRONES_FREE = "stat:drones_free", SHOTS = "stat:shots",
            NOISE = "stat:noise", HEAT = "stat:heat", DAYTIME = "stat:daytime";
    /** Every stat there is: strength of redstone, percent full, 1 while it works, percent done, power ... Systems may add to it while the mod starts. */
    public static final List<String> STATS = new CopyOnWriteArrayList<>(List.of(REDSTONE, FULL, WORKING, PROGRESS, POWER_MADE, POWER_WANTED,
            POWER_STORED, POWER_ROOM, POWER_GOT, TRAINS, DRONES, DRONES_FREE, SHOTS, NOISE, HEAT, DAYTIME));

    private static final ConcurrentHashMap<String, Integer> KEYS = new ConcurrentHashMap<>();
    private static volatile String[] names = new String[256];
    private static int count;

    /** The number that stands for a signal while the game runs. */
    public static int key(String signal) {
        Integer k = KEYS.get(signal);
        return k != null ? k : add(signal);
    }

    /** The same, but -1 for a signal nobody has ever used. */
    public static int find(String signal) {
        Integer k = KEYS.get(signal);
        return k == null ? -1 : k;
    }

    private static synchronized int add(String signal) {
        Integer k = KEYS.get(signal);
        if (k != null) return k;
        // A new array each time it grows; the volatile write at the end shows the entry to other threads before its key is known
        String[] to = count == names.length ? Arrays.copyOf(names, count * 2) : names;
        to[count] = signal;
        names = to;
        KEYS.put(signal, count);
        return count++;
    }

    public static String name(int key) {
        return names[key];
    }

    public static String fluid(String name) {
        return FLUID + name.toLowerCase(Locale.ROOT);
    }

    /** True for anything but an item. */
    public static boolean named(String signal) {
        return signal.startsWith(LETTER) || signal.startsWith(COLOR) || signal.startsWith(NAME) || signal.startsWith(STAT) || signal.startsWith(FLUID);
    }

    /** Whether a name a client sent can be used. Item ids have to be looked up in the registry on top of that. */
    public static boolean valid(String s) {
        if (s == null || s.length() < 3 || s.length() > 160) return false;
        if (s.startsWith(LETTER)) return s.length() == LETTER.length() + 1 && LETTERS.indexOf(s.charAt(LETTER.length())) >= 0;
        if (s.startsWith(COLOR)) return COLORS.contains(s.substring(COLOR.length()));
        if (s.startsWith(STAT)) return STATS.contains(s);
        if (s.startsWith(NAME)) {
            String n = s.substring(NAME.length());
            return !n.isBlank() && n.length() <= LONGEST && n.equals(n.strip()) && n.chars().noneMatch(c -> c < 32 || c == 167 || c == 127);
        }
        if (s.startsWith(FLUID)) return s.substring(FLUID.length()).matches("[a-z_]+");
        return s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    private Sig() {}
}
