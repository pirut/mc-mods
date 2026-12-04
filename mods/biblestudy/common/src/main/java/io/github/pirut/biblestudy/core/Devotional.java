package io.github.pirut.biblestudy.core;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A daily devotional with a morning and an evening reading for each day of the year: C. H. Spurgeon's Morning and
 * Evening (1865), from CollierTR/morning-and-evening-json.
 */
public final class Devotional {
    /** One reading: its key verse (quoted text and where it's from) and its paragraphs. */
    public record Reading(String verse, String source, List<String> paragraphs) {
        /** The key verse's reference, or null if it can't be read. */
        public Ref ref() {
            return Bible.parseReference(source);
        }
    }

    public record Day(Reading morning, Reading evening) {}

    /** "MM-DD" to the day's readings. */
    private final Map<String, Day> days;

    public Devotional(Map<String, Day> days) {
        this.days = new TreeMap<>(days);
    }

    public static String key(LocalDate date) {
        return String.format("%02d-%02d", date.getMonthValue(), date.getDayOfMonth());
    }

    public Day day(LocalDate date) {
        Day d = days.get(key(date));
        // Feb 29 has readings in this book; if a source lacked them, fall back to the 28th.
        if (d == null && date.getMonthValue() == 2 && date.getDayOfMonth() == 29) d = days.get("02-28");
        return d;
    }

    public int size() {
        return days.size();
    }

    /** Reads the source: {"1": {"1": {"morning": {"keyverse", "body"}, "evening": {...}}}}. */
    public static Devotional readSource(Reader in) throws IOException {
        Map<String, Day> days = new TreeMap<>();
        try {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            for (Map.Entry<String, JsonElement> m : root.entrySet()) {
                int month = Integer.parseInt(m.getKey());
                for (Map.Entry<String, JsonElement> d : m.getValue().getAsJsonObject().entrySet()) {
                    int day = Integer.parseInt(d.getKey());
                    JsonObject o = d.getValue().getAsJsonObject();
                    Reading morning = reading(o.getAsJsonObject("morning"));
                    Reading evening = reading(o.getAsJsonObject("evening"));
                    if (morning != null || evening != null)
                        days.put(String.format("%02d-%02d", month, day), new Day(morning, evening));
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("the download isn't the devotional it should be", e);
        }
        if (days.isEmpty()) throw new IOException("no readings in the download");
        return new Devotional(days);
    }

    private static Reading reading(JsonObject o) {
        if (o == null) return null;
        String keyverse = o.get("keyverse").getAsString();
        // "\"Text.\" — Joshua 5:12": the quote, then the reference after the last dash.
        int dash = keyverse.lastIndexOf('—');
        String verse = clean(dash > 0 ? keyverse.substring(0, dash) : keyverse);
        String source = dash > 0 ? clean(keyverse.substring(dash + 1)) : "";
        // The body repeats the date and the key verse on its first two lines; the paragraphs follow.
        String[] lines = o.get("body").getAsString().replace("\r", "").split("\n");
        List<String> paragraphs = new ArrayList<>();
        StringBuilder p = new StringBuilder();
        for (int i = 2; i < lines.length; i++) {
            String l = lines[i].strip();
            if (l.isEmpty()) {
                if (!p.isEmpty()) paragraphs.add(p.toString());
                p.setLength(0);
            } else {
                if (!p.isEmpty()) p.append(' ');
                p.append(clean(l));
            }
        }
        if (!p.isEmpty()) paragraphs.add(p.toString());
        return new Reading(verse, source, paragraphs);
    }

    private static String clean(String s) {
        return s.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    private static final java.lang.reflect.Type TYPE = new TypeToken<TreeMap<String, Day>>() {}.getType();

    public void write(OutputStream out) throws IOException {
        try (Writer w = new OutputStreamWriter(new GZIPOutputStream(out), StandardCharsets.UTF_8)) {
            new Gson().toJson(days, TYPE, w);
        }
    }

    public static Devotional read(InputStream in) throws IOException {
        try (Reader r = new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8)) {
            Map<String, Day> days = new Gson().fromJson(r, TYPE);
            if (days == null || days.isEmpty()) throw new IOException("empty study pack");
            return new Devotional(days);
        } catch (RuntimeException e) {
            throw new IOException("damaged study pack", e);
        }
    }
}
