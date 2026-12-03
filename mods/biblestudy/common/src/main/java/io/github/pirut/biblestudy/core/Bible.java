package io.github.pirut.biblestudy.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One translation's text, in memory. Books keep the order of the source file. */
public final class Bible {
    public record Verse(int number, String text) {}

    public record Chapter(int number, List<Verse> verses) {
        public Verse verse(int n) {
            for (Verse v : verses) if (v.number == n) return v;
            return null;
        }
    }

    public record Book(String key, List<Chapter> chapters) {
        public String name() {
            return Books.display(key);
        }

        public Chapter chapter(int n) {
            for (Chapter c : chapters) if (c.number == n) return c;
            return null;
        }
    }

    public record Hit(Ref ref, String text) {}

    private final String id;
    private final List<Book> books;
    private final Map<String, Book> byKey = new LinkedHashMap<>();

    public Bible(String id, List<Book> books) {
        this.id = id;
        this.books = List.copyOf(books);
        for (Book b : books) byKey.put(b.key, b);
    }

    public String id() {
        return id;
    }

    public List<Book> books() {
        return books;
    }

    public Book book(String key) {
        return byKey.get(key);
    }

    public Chapter chapter(Ref ref) {
        Book b = byKey.get(ref.book());
        return b == null ? null : b.chapter(ref.chapter());
    }

    public String text(Ref ref) {
        Chapter c = chapter(ref);
        if (c == null) return null;
        Verse v = c.verse(ref.verse());
        return v == null ? null : v.text;
    }

    /** The verses of a passage, joined with spaces. Null if the translation lacks it. */
    public String text(Passage p) {
        Chapter c = chapter(Ref.chapter(p.book(), p.chapter()));
        if (c == null) return null;
        StringBuilder sb = new StringBuilder();
        for (Verse v : c.verses) {
            if (!p.contains(v.number)) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(v.text);
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    public Ref first() {
        Book b = books.get(0);
        return Ref.chapter(b.key, b.chapters.get(0).number);
    }

    /** The chapter after this one, crossing into the next book. Null at the end. */
    public Ref next(Ref ref) {
        return step(ref, 1);
    }

    public Ref previous(Ref ref) {
        return step(ref, -1);
    }

    private Ref step(Ref ref, int dir) {
        int bi = books.indexOf(byKey.get(ref.book()));
        if (bi < 0) return null;
        List<Chapter> chs = books.get(bi).chapters;
        int ci = chs.indexOf(books.get(bi).chapter(ref.chapter()));
        ci += dir;
        while (ci < 0 || ci >= chs.size()) {
            bi += dir;
            if (bi < 0 || bi >= books.size()) return null;
            chs = books.get(bi).chapters;
            ci = dir > 0 ? 0 : chs.size() - 1;
        }
        return Ref.chapter(books.get(bi).key, chs.get(ci).number);
    }

    /**
     * Verses containing every word of the query (case and accents ignored), in Bible order. A query that names a
     * reference ("John 3:16", "ps 23") is answered by that reference first.
     */
    public List<Hit> search(String query, int limit) {
        List<Hit> hits = new ArrayList<>();
        Ref direct = parseReference(query);
        if (direct != null) {
            Chapter c = chapter(direct);
            if (c != null) {
                if (direct.verse() > 0) {
                    Verse v = c.verse(direct.verse());
                    if (v != null) hits.add(new Hit(direct, v.text));
                } else if (!c.verses.isEmpty()) {
                    hits.add(new Hit(direct, c.verses.get(0).text));
                }
            }
        }
        String[] words = Text.fold(query).trim().split("\\s+");
        if (words.length == 0 || words[0].isEmpty()) return hits;
        for (Book b : books) {
            for (Chapter c : b.chapters) {
                for (Verse v : c.verses) {
                    String t = Text.fold(v.text);
                    boolean all = true;
                    for (String w : words) {
                        if (!t.contains(w)) {
                            all = false;
                            break;
                        }
                    }
                    if (all) {
                        hits.add(new Hit(new Ref(b.key, c.number, v.number), v.text));
                        if (hits.size() >= limit) return hits;
                    }
                }
            }
        }
        return hits;
    }

    /** "John 3:16", "1 john 4", "Ps 23" to a reference, or null. */
    public static Ref parseReference(String query) {
        String q = query.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s*(\\d+)(?::(\\d+))?$").matcher(q);
        if (!m.matches()) return null;
        String book = Books.find(m.group(1));
        if (book == null) return null;
        int chapter = Integer.parseInt(m.group(2));
        int verse = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        return new Ref(book, chapter, verse);
    }

    public int verseCount() {
        int n = 0;
        for (Book b : books) for (Chapter c : b.chapters) n += c.verses.size();
        return n;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "Bible[%s, %d books]", id, books.size());
    }
}
