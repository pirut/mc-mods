package io.github.pirut.survey;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every point the game knows, by id: the loaded datapacks' points, plus any from the remote list. A datapack point
 * wins over a remote one with the same id. Ids are unique ignoring case.
 */
public final class Discrepancies {
    /** Datapack files are read from {@code data/<namespace>/survey/...}: points under {@code discrepancy/}. */
    public static final String FOLDER = "survey";
    public static final String POINTS = "discrepancy/";
    public static final String CODE_KEY = "code_key";
    public static final String BOOKS = "book/";

    private static volatile Map<ResourceLocation, Book> books = Map.of();

    private static volatile Map<String, Discrepancy> local = Map.of();
    private static volatile Map<String, Discrepancy> remote = Map.of();
    private static volatile Map<String, Discrepancy> all = Map.of();

    private Discrepancies() {
    }

    public static Collection<Discrepancy> all() {
        return all.values();
    }

    /** The points from datapacks (not the remote list). */
    public static Collection<Discrepancy> local() {
        return local.values();
    }

    /** Whether this very point came from a datapack (and no remote entry stands in for it). */
    public static boolean isLocal(Discrepancy d) {
        return local.get(d.id()) == d;
    }

    public static Discrepancy get(String id) {
        return all.get(id);
    }

    /** A datapack book ({@code data/<ns>/survey/book/<name>.json} is {@code <ns>:<name>}), or null. */
    public static Book book(ResourceLocation id) {
        return id == null ? null : books.get(id);
    }

    /** Reads everything a datapack reload found under {@code survey/}. A bad file is skipped and logged, never fatal. */
    public static void loadDatapacks(Map<ResourceLocation, JsonElement> files) {
        Map<String, JsonElement> points = new TreeMap<>();
        Map<ResourceLocation, Book> readBooks = new HashMap<>();
        String key = null;
        for (Map.Entry<ResourceLocation, JsonElement> e : files.entrySet()) {
            String path = e.getKey().getPath();
            if (path.startsWith(POINTS)) {
                points.put(e.getKey().toString(), e.getValue());
            } else if (path.startsWith(BOOKS)) {
                try {
                    readBooks.put(ResourceLocation.fromNamespaceAndPath(e.getKey().getNamespace(), path.substring(BOOKS.length())), Book.parse(e.getValue()));
                } catch (RuntimeException ex) {
                    Survey.LOG.error("Skipped book {}: {}", e.getKey(), ex.getMessage());
                }
            } else if (path.equals(CODE_KEY)) {
                try {
                    String k = e.getValue().getAsJsonObject().get("key").getAsString();
                    if (k.length() < Codes.MIN_KEY_LENGTH) Survey.LOG.error("{}: the key must be at least {} characters", e.getKey(), Codes.MIN_KEY_LENGTH);
                    else key = k;
                } catch (RuntimeException ex) {
                    Survey.LOG.error("{}: expected {{\"key\": \"...\"}}", e.getKey());
                }
            }
        }
        Codes.setKey(key);
        books = Map.copyOf(readBooks);
        local = read(points, "datapack");
        merge();
    }

    /** Replaces the remote list's points (an empty list clears them). */
    public static void loadRemote(List<JsonElement> entries) {
        Map<String, JsonElement> points = new TreeMap<>();
        for (int i = 0; i < entries.size(); i++) points.put("remote entry " + i, entries.get(i));
        remote = read(points, "remote list");
        merge();
    }

    static Map<String, Discrepancy> read(Map<String, JsonElement> files, String what) {
        Map<String, Discrepancy> read = new TreeMap<>();
        Map<String, String> from = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : files.entrySet()) {
            try {
                Discrepancy d = Discrepancy.parse(e.getValue());
                String folded = d.id().toLowerCase(Locale.ROOT);
                if (from.containsKey(folded)) {
                    Survey.LOG.error("{} ({}) has the same id as {}; skipped", e.getKey(), d.id(), from.get(folded));
                    continue;
                }
                from.put(folded, e.getKey());
                read.put(d.id(), d);
            } catch (RuntimeException ex) {
                Survey.LOG.error("Skipped {}: {}", e.getKey(), ex.getMessage());
            }
        }
        Survey.LOG.info("Loaded {} point{} from the {}", read.size(), read.size() == 1 ? "" : "s", what);
        return read;
    }

    private static void merge() {
        Map<String, Discrepancy> merged = new TreeMap<>(local);
        Map<String, String> folded = new HashMap<>();
        local.keySet().forEach(id -> folded.put(id.toLowerCase(Locale.ROOT), id));
        remote.forEach((id, d) -> {
            if (folded.putIfAbsent(id.toLowerCase(Locale.ROOT), id) == null) merged.put(id, d);
        });
        all = Collections.unmodifiableMap(merged);
    }
}
