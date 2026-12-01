package io.github.pirut.chunks3.config;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The engine flags Earth Platform read as {@code -Dearthplatform.*}, which Chunks3 reads as {@code -Dchunks3.*}.
 * An old flag given on the command line sets its Chunks3 twin before any class reads the twin, unless the twin
 * is given too: a {@code -Dchunks3.*} flag always wins. Every flag is listed in {@code legacy-flags.csv} beside this
 * class, with the class that read it, its default and whether it changes what a world generates or saves.
 *
 * <p>An old flag with no twin and no listing is warned about once, in the log and to operators (the notes wait
 * in {@link #takeNote}); startup fails only for a listed flag that changes the world and has no twin. Earth's own
 * flags ({@code retained}) stay Earth's and are left alone. This class names no Minecraft class, so it is safe
 * from the earliest class loads, mixin plugins included.
 */
public final class LegacyFlags {
    private LegacyFlags() {}

    private static final Logger LOGGER = LoggerFactory.getLogger("Chunks3");
    private static final String OLD_PREFIX = "earthplatform.";
    private static final String RESOURCE = "legacy-flags.csv";

    /** Whether using the flag changes what is generated or saved. */
    public enum Impact { NONE, GENERATION, SAVE }

    /** What becomes of an old flag. */
    public enum Disposition { ALIAS, RETAINED, REMOVED }

    /**
     * One row of the inventory.
     *
     * @param newKey the {@code chunks3.*} twin of an {@link Disposition#ALIAS}; empty otherwise
     */
    public record Entry(String oldKey, String newKey, Disposition disposition, Impact impact, String earthReadSite, String chunks3ReadSite,
                        String defaultValue, String note) {}

    /** What one pass over the system properties did. */
    public record Report(List<String> aliased, List<String> warnings, List<String> failures) {
        public boolean failed() { return !failures.isEmpty(); }
    }

    private static volatile List<Entry> inventory;
    private static Report applied;
    private static final ConcurrentLinkedQueue<String> NOTES = new ConcurrentLinkedQueue<>();
    private static volatile boolean notes;

    /** Every listed flag, by old name. */
    public static synchronized List<Entry> inventory() {
        List<Entry> now = inventory;
        if (now == null) inventory = now = List.copyOf(parse(readResource()));
        return now;
    }

    /**
     * Sets each twin from the old flags given on the command line, once per JVM, before the engine's first static
     * read: the first call of {@link Chunks3Config}, {@code Cubic} and every loader entry point. Never throws; a
     * failure is in {@link Report#failures} and stops startup in {@link #startup}.
     */
    public static synchronized Report aliasOnce() {
        if (applied == null) {
            applied = apply(System.getProperties(), inventory());
            applied.aliased().forEach(line -> LOGGER.info("Chunks3: {}", line));
            applied.warnings().forEach(line -> { LOGGER.warn("Chunks3: {}", line); note(line); });
            applied.failures().forEach(line -> LOGGER.error("Chunks3: {}", line));
        }
        return applied;
    }

    /** {@link #aliasOnce} and then a failure of startup, for a listed flag that changes the world and cannot be aliased. */
    public static Report startup() {
        Report report = aliasOnce();
        if (report.failed()) throw new IllegalStateException(String.join("\n", report.failures()));
        return report;
    }

    /**
     * The pure pass: sets {@code properties}' twins from the old flags in it. A twin already in {@code properties}
     * is kept, and said so when its value differs.
     */
    static Report apply(Properties properties, List<Entry> table) {
        Map<String, Entry> byOld = new TreeMap<>();
        for (Entry entry : table) byOld.put(entry.oldKey(), entry);
        List<String> aliased = new ArrayList<>(), warnings = new ArrayList<>(), failures = new ArrayList<>();
        List<String> given = new ArrayList<>();
        for (String name : properties.stringPropertyNames()) if (name.startsWith(OLD_PREFIX)) given.add(name);
        Collections.sort(given);
        for (String old : given) {
            String value = properties.getProperty(old);
            Entry entry = byOld.get(old);
            if (entry == null) {
                warnings.add("-D" + old + " is not a flag Chunks3 knows and is ignored. Earth Platform's engine flags are -Dchunks3.* now (see FLAGS.md).");
            } else switch (entry.disposition()) {
                case RETAINED -> { /* Earth's own flag; its owner reads it. */ }
                case ALIAS -> {
                    String twin = properties.getProperty(entry.newKey());
                    if (twin == null) {
                        properties.setProperty(entry.newKey(), value);
                        aliased.add("-D" + old + " was read as -D" + entry.newKey() + " (the old name still works, but is renamed).");
                    } else if (!twin.equals(value)) {
                        warnings.add("-D" + old + "=" + value + " is ignored: -D" + entry.newKey() + "=" + twin + " is given too, and wins.");
                    }
                }
                case REMOVED -> {
                    String why = "-D" + old + " was removed" + (entry.note().isEmpty() ? "." : ": " + entry.note());
                    if (entry.impact() == Impact.NONE) warnings.add(why + " It is ignored.");
                    else failures.add(why + " It changed what the world " + (entry.impact() == Impact.SAVE ? "saves" : "generates")
                            + ", has no Chunks3 twin, and the world cannot be opened without knowing it. Remove it from the launch arguments.");
                }
            }
        }
        return new Report(List.copyOf(aliased), List.copyOf(warnings), List.copyOf(failures));
    }

    private static void note(String line) {
        NOTES.add(line);
        notes = true;
    }

    /** Whether an operator has something to read; cheap enough for every tick. */
    public static boolean hasNotes() { return notes; }

    /** Takes the next line for the operators' notice, or null: said once each, when an operator is online. */
    public static String takeNote() {
        String line = NOTES.poll();
        if (NOTES.isEmpty()) notes = false;
        return line;
    }

    /** For tests: forgets the one pass and its notes, and reads the inventory again, or {@code table} in its place. */
    static synchronized void reset(List<Entry> table) {
        applied = null;
        inventory = table == null ? null : List.copyOf(table);
        NOTES.clear();
        notes = false;
    }

    private static String readResource() {
        try (InputStream in = LegacyFlags.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is missing from the Chunks3 jar");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder text = new StringBuilder();
                for (String line; (line = reader.readLine()) != null; ) text.append(line).append('\n');
                return text.toString();
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read " + RESOURCE, failure);
        }
    }

    /** The inventory's text: {@code #} lines are comments, the first other line names the columns, fields may be quoted with commas. */
    static List<Entry> parse(String text) {
        List<Entry> entries = new ArrayList<>();
        boolean header = true;
        for (String line : text.split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            if (header) { header = false; continue; }
            List<String> cells = split(line);
            if (cells.size() != 8) throw new IllegalStateException("legacy-flags.csv row has " + cells.size() + " columns, not 8: " + line);
            entries.add(new Entry(cells.get(0), cells.get(1), Disposition.valueOf(cells.get(2).toUpperCase(java.util.Locale.ROOT)),
                    Impact.valueOf(cells.get(3).toUpperCase(java.util.Locale.ROOT)), cells.get(4), cells.get(5), cells.get(6), cells.get(7)));
        }
        return entries;
    }

    private static List<String> split(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else if (c == '"') quoted = false;
                else cell.append(c);
            } else if (c == '"') quoted = true;
            else if (c == ',') { cells.add(cell.toString()); cell.setLength(0); }
            else cell.append(c);
        }
        cells.add(cell.toString());
        return cells;
    }
}
