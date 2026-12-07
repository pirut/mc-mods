package io.github.pirut.chunks3.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * What the Credits page of Chunks3's settings shows: the software and ideas Chunks3 is built on, everyone
 * who reported a Chunks3 issue on GitHub, and everyone whose Chunks3 code was merged. Read from
 * {@code assets/chunks3/credits/credits.json}, which {@code mods/chunks3/tools/update_credits.py}
 * makes from mods/chunks3/CREDITS.md and the GitHub issue tracker (a Chunks3 release refreshes it
 * before it builds). Earth Platform's Credits page reads the same format.
 */
public record Chunks3Credits(List<Source> data, List<Source> software, List<String> issueReporters, List<String> contributors) {
    public static final String PATH = "credits/credits.json";

    /** One thanked source: a CREDITS.md heading and its thank-you line. */
    public record Source(String name, String thanks) {}

    public static final Chunks3Credits EMPTY = new Chunks3Credits(List.of(), List.of(), List.of(), List.of());

    public static Chunks3Credits read(Reader reader) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        return new Chunks3Credits(sources(root, "data"), sources(root, "software"), names(root, "issueReporters"), names(root, "contributors"));
    }

    private static List<Source> sources(JsonObject root, String key) {
        List<Source> out = new ArrayList<>();
        if (root.get(key) instanceof JsonArray array) {
            for (JsonElement element : array) {
                if (!(element instanceof JsonObject entry) || !entry.has("name")) continue;
                out.add(new Source(entry.get("name").getAsString(), entry.has("thanks") ? entry.get("thanks").getAsString() : ""));
            }
        }
        return List.copyOf(out);
    }

    private static List<String> names(JsonObject root, String key) {
        List<String> out = new ArrayList<>();
        if (root.get(key) instanceof JsonArray array) {
            for (JsonElement element : array) {
                if (element.isJsonPrimitive() && !element.getAsString().isBlank()) out.add(element.getAsString());
            }
        }
        return List.copyOf(out);
    }
}
