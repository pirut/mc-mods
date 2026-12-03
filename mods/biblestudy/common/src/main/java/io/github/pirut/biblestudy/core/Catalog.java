package io.github.pirut.biblestudy.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The translations a player can download: the public-domain (or CC0) ones in scrollmapper/bible_databases, read from
 * a commit that never changes. The list ships in the jar as assets/biblestudy/translations.json; the texts don't.
 */
public final class Catalog {
    public record Translation(String id, String abbr, String name, String language, String lang, String license, String url) {}

    private final List<Translation> translations;

    public Catalog(List<Translation> translations) {
        this.translations = List.copyOf(translations);
    }

    public static Catalog load(InputStream in) throws IOException {
        JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        String commit = root.get("commit").getAsString();
        String url = root.get("url").getAsString().replace("{commit}", commit);
        List<Translation> list = new ArrayList<>();
        for (JsonElement e : root.getAsJsonArray("translations")) {
            JsonObject o = e.getAsJsonObject();
            String id = o.get("id").getAsString();
            list.add(new Translation(id, o.get("abbr").getAsString(), o.get("name").getAsString(), o.get("language").getAsString(),
                    o.get("lang").getAsString(), o.get("license").getAsString(), url.replace("{id}", id)));
        }
        return new Catalog(list);
    }

    public static Catalog builtIn() {
        try (InputStream in = Catalog.class.getResourceAsStream("/assets/biblestudy/translations.json")) {
            if (in == null) throw new IOException("translations.json is missing from the jar");
            return load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public List<Translation> all() {
        return translations;
    }

    public Translation get(String id) {
        for (Translation t : translations) if (t.id().equals(id)) return t;
        return null;
    }

    /** Languages in list order, with the game's language (a Minecraft code such as "es_mx") first. */
    public List<String> languages(String gameLanguage) {
        List<String> out = new ArrayList<>();
        String preferred = null;
        for (Translation t : translations) {
            if (gameLanguage != null && gameLanguage.startsWith(t.lang().split("-")[0])) preferred = t.language();
            if (!out.contains(t.language())) out.add(t.language());
        }
        if (preferred != null) {
            out.remove(preferred);
            out.add(0, preferred);
        }
        return out;
    }
}
