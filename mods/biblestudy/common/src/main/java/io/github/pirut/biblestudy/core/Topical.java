package io.github.pirut.biblestudy.core;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A topical Bible (Nave's, Torrey's): topics, each a list of points with the verses that teach them. Read from the
 * entries.jsonl of j86schroeder/topical-bible-search, whose references use the books' short forms ("Joh 10:7, 9;
 * 14:6").
 */
public final class Topical {
    public record Link(String label, Ref ref, int toVerse) {}

    public record Entry(String text, List<Link> refs) {}

    public record Topic(String id, String name, List<String> seeAlso, List<Entry> entries) {}

    private final List<Topic> topics;
    private final Map<String, Topic> byName = new LinkedHashMap<>();

    public Topical(List<Topic> topics) {
        this.topics = List.copyOf(topics);
        for (Topic t : topics) byName.putIfAbsent(t.name.toLowerCase(Locale.ROOT), t);
    }

    public List<Topic> topics() {
        return topics;
    }

    public Topic get(String id) {
        for (Topic t : topics) if (t.id.equals(id)) return t;
        return null;
    }

    /** A "see also" name to its topic, or null. */
    public Topic named(String name) {
        return byName.get(name.toLowerCase(Locale.ROOT));
    }

    /** Topics whose names contain every word typed, in list order. */
    public List<Topic> find(String query) {
        String[] words = Text.fold(query).trim().split("\\s+");
        List<Topic> out = new ArrayList<>();
        for (Topic t : topics) {
            String n = Text.fold(t.name);
            boolean all = true;
            for (String w : words) if (!n.contains(w)) all = false;
            if (all) out.add(t);
        }
        return out;
    }

    // ---- references ---------------------------------------------------------------------------------------

    private static final Map<String, String> ABBR = new LinkedHashMap<>();

    static {
        String[] pairs = {
                "Ge", "Genesis", "Ex", "Exodus", "Le", "Leviticus", "Nu", "Numbers", "Num", "Numbers", "De", "Deuteronomy",
                "Jos", "Joshua", "Jud", "Judges", "Jdj", "Judges", "Ru", "Ruth", "1Sa", "I Samuel", "2Sa", "II Samuel",
                "1Ki", "I Kings", "2Ki", "II Kings", "1Ch", "I Chronicles", "2Ch", "II Chronicles", "Ezr", "Ezra",
                "Ne", "Nehemiah", "Neh", "Nehemiah", "Es", "Esther", "Job", "Job", "Ps", "Psalms", "Pr", "Proverbs",
                "Ec", "Ecclesiastes", "So", "Song of Solomon", "Song", "Song of Solomon", "Isa", "Isaiah", "Jer", "Jeremiah",
                "La", "Lamentations", "Eze", "Ezekiel", "Da", "Daniel", "Ho", "Hosea", "Hos", "Hosea", "Joe", "Joel",
                "Am", "Amos", "Ob", "Obadiah", "Jon", "Jonah", "Mic", "Micah", "Na", "Nahum", "Hab", "Habakkuk",
                "Zep", "Zephaniah", "Hag", "Haggai", "Zec", "Zechariah", "Mal", "Malachi", "Mt", "Matthew", "Mr", "Mark",
                "Lu", "Luke", "Joh", "John", "Ac", "Acts", "Ro", "Romans", "1Co", "I Corinthians", "2Co", "II Corinthians",
                "Ga", "Galatians", "Eph", "Ephesians", "Php", "Philippians", "Col", "Colossians", "1Th", "I Thessalonians",
                "2Th", "II Thessalonians", "1Ti", "I Timothy", "2Ti", "II Timothy", "Tit", "Titus", "Phm", "Philemon",
                "Heb", "Hebrews", "Jas", "James", "1Pe", "I Peter", "2Pe", "II Peter", "1Jo", "I John", "2Jo", "II John",
                "3Jo", "III John", "Jude", "Jude", "Re", "Revelation of John"};
        for (int i = 0; i < pairs.length; i += 2) ABBR.put(pairs[i], pairs[i + 1]);
    }

    /**
     * One reference group: a book's short form, then chapters split by ';', each "C", "C:V", "C:V-V", "C:V,V" or
     * "C:V-C:V". Unreadable pieces are skipped.
     */
    public static List<Link> parseGroup(String group) {
        List<Link> out = new ArrayList<>();
        String g = group.trim();
        int sp = g.indexOf(' ');
        if (sp <= 0) return out;
        String book = ABBR.get(g.substring(0, sp));
        if (book == null) return out;
        for (String seg : g.substring(sp + 1).split(";")) {
            seg = seg.trim().replaceAll("[.\\s]+$", "");
            if (seg.isEmpty()) continue;
            try {
                int colon = seg.indexOf(':');
                if (colon < 0 && Books.chapters(book) == 1) {
                    // One-chapter books are cited by verse: "Jude 3".
                    String[] r = seg.split("-");
                    int from = Integer.parseInt(r[0].trim());
                    int to = r.length > 1 ? Integer.parseInt(r[1].trim()) : from;
                    out.add(new Link(Books.display(book) + " " + seg.replace(" ", ""), new Ref(book, 1, from), to));
                    continue;
                }
                if (colon < 0) {
                    // Whole chapters: "23" or "1-3".
                    String[] r = seg.split("-");
                    int c = Integer.parseInt(r[0].trim());
                    out.add(new Link(Books.display(book) + " " + seg.replace(" ", ""), Ref.chapter(book, c), 0));
                    continue;
                }
                int chapter = Integer.parseInt(seg.substring(0, colon).trim());
                String verses = seg.substring(colon + 1);
                // "1-2:3" runs into the next chapter: one link from its start.
                if (verses.contains(":")) {
                    int v = Integer.parseInt(verses.split("-")[0].trim());
                    out.add(new Link(Books.display(book) + " " + chapter + ":" + verses.replace(" ", ""), new Ref(book, chapter, v), 0));
                    continue;
                }
                for (String part : verses.split(",")) {
                    part = part.trim();
                    if (part.isEmpty()) continue;
                    String[] r = part.split("-");
                    int from = Integer.parseInt(r[0].trim());
                    int to = r.length > 1 ? Integer.parseInt(r[1].trim()) : from;
                    out.add(new Link(Books.display(book) + " " + chapter + ":" + (to != from ? from + "-" + to : from),
                            new Ref(book, chapter, from), to));
                }
            } catch (NumberFormatException e) {
                // A stray piece of the source text; leave it out.
            }
        }
        return out;
    }

    /** The point's words without its references: "Is by Christ — Joh 10:7" gives "Is by Christ". */
    static String heading(String raw, List<String> groups) {
        String t = raw;
        int dash = t.indexOf(" — ");
        if (dash >= 0) t = t.substring(0, dash);
        else if (!groups.isEmpty()) {
            int at = t.indexOf(groups.get(0));
            if (at >= 0) t = t.substring(0, at);
        }
        // Nave marks sub-points with a leading dot (".A shepherd").
        t = t.trim().replaceAll("[,;:.\\s]+$", "").replaceAll("^[.\\s]+", "");
        return t;
    }

    /** Nave's names are in capitals ("PRIEST, HIGH"); give them ordinary capitals. */
    static String name(String raw) {
        if (!raw.equals(raw.toUpperCase(Locale.ROOT))) return raw;
        StringBuilder sb = new StringBuilder();
        boolean start = true;
        for (char c : raw.toLowerCase(Locale.ROOT).toCharArray()) {
            sb.append(start && Character.isLetter(c) ? Character.toUpperCase(c) : c);
            start = !Character.isLetter(c) && c != '\'';
        }
        return sb.toString();
    }

    // ---- files ------------------------------------------------------------------------------------------------

    /** Reads the source entries.jsonl: one entry per line, grouped by topicId in order. */
    public static Topical readSource(Reader in) throws IOException {
        Map<String, Topic> topics = new LinkedHashMap<>();
        BufferedReader r = new BufferedReader(in);
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank()) continue;
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            String id = o.get("topicId").getAsString();
            String raw = o.get("rawText").getAsString();
            List<String> groups = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("refGroups")) groups.add(e.getAsString());
            List<Link> links = new ArrayList<>();
            for (String g : groups) links.addAll(parseGroup(g));
            Topic t = topics.get(id);
            if (t == null) {
                t = new Topic(id, name(o.get("sourceTopic").getAsString()), new ArrayList<>(), new ArrayList<>());
                topics.put(id, t);
            }
            if (o.has("seeAlso")) for (JsonElement e : o.getAsJsonArray("seeAlso")) {
                String s = name(e.getAsString());
                if (!t.seeAlso.contains(s)) t.seeAlso.add(s);
            }
            String heading = heading(raw, groups);
            if (links.isEmpty() && heading.isEmpty()) continue;
            t.entries.add(new Entry(heading, links));
        }
        List<Topic> list = new ArrayList<>();
        for (Topic t : topics.values()) if (!t.entries.isEmpty()) list.add(t);
        if (list.isEmpty()) throw new IOException("no topics in the download");
        return new Topical(list);
    }

    // The saved form: compact JSON, gzipped. [[id, name, [seeAlso], [[text, [[label, refKey, to]...]]...]]...]
    public void write(OutputStream out) throws IOException {
        JsonArray all = new JsonArray();
        for (Topic t : topics) {
            JsonArray ta = new JsonArray();
            ta.add(t.id);
            ta.add(t.name);
            JsonArray see = new JsonArray();
            t.seeAlso.forEach(see::add);
            ta.add(see);
            JsonArray es = new JsonArray();
            for (Entry e : t.entries) {
                JsonArray ea = new JsonArray();
                ea.add(e.text);
                JsonArray ls = new JsonArray();
                for (Link l : e.refs) {
                    JsonArray la = new JsonArray();
                    la.add(l.label);
                    la.add(l.ref.key());
                    la.add(l.toVerse);
                    ls.add(la);
                }
                ea.add(ls);
                es.add(ea);
            }
            ta.add(es);
            all.add(ta);
        }
        try (Writer w = new OutputStreamWriter(new GZIPOutputStream(out), StandardCharsets.UTF_8)) {
            new Gson().toJson(all, w);
        }
    }

    public static Topical read(InputStream in) throws IOException {
        List<Topic> list = new ArrayList<>();
        try (Reader r = new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8)) {
            for (JsonElement te : JsonParser.parseReader(r).getAsJsonArray()) {
                JsonArray ta = te.getAsJsonArray();
                List<String> see = new ArrayList<>();
                for (JsonElement s : ta.get(2).getAsJsonArray()) see.add(s.getAsString());
                List<Entry> es = new ArrayList<>();
                for (JsonElement ee : ta.get(3).getAsJsonArray()) {
                    JsonArray ea = ee.getAsJsonArray();
                    List<Link> ls = new ArrayList<>();
                    for (JsonElement le : ea.get(1).getAsJsonArray()) {
                        JsonArray la = le.getAsJsonArray();
                        Ref ref = Ref.parse(la.get(1).getAsString());
                        if (ref != null) ls.add(new Link(la.get(0).getAsString(), ref, la.get(2).getAsInt()));
                    }
                    es.add(new Entry(ea.get(0).getAsString(), ls));
                }
                list.add(new Topic(ta.get(0).getAsString(), ta.get(1).getAsString(), see, es));
            }
        } catch (RuntimeException e) {
            throw new IOException("damaged study pack", e);
        }
        return new Topical(list);
    }
}
