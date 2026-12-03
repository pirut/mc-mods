package io.github.pirut.biblestudy.core;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Reads the downloaded source format (scrollmapper's JSON: {translation, books: [{name, chapters: [{chapter,
 * verses: [{verse, text}]}]}]}) and reads and writes the small gzip file the mod keeps on disk.
 *
 * The saved format is UTF-8 lines: "#bible 1", then "B\tbook key" before each book and "V\tchapter\tverse\ttext" for
 * each verse.
 */
public final class BibleFiles {
    private static final String MAGIC = "#bible 1";

    /** Parses a source JSON file. Empty verses, chapters and books are left out. */
    public static Bible readSourceJson(String id, Reader in) throws IOException {
        List<Bible.Book> books = new ArrayList<>();
        try (JsonReader r = new JsonReader(in)) {
            r.beginObject();
            while (r.hasNext()) {
                if (!r.nextName().equals("books")) {
                    r.skipValue();
                    continue;
                }
                r.beginArray();
                while (r.hasNext()) {
                    Bible.Book b = readBook(r);
                    if (b != null) books.add(b);
                }
                r.endArray();
            }
            r.endObject();
        }
        if (books.isEmpty()) throw new IOException("no books in " + id);
        return new Bible(id, books);
    }

    private static Bible.Book readBook(JsonReader r) throws IOException {
        String name = null;
        List<Bible.Chapter> chapters = new ArrayList<>();
        r.beginObject();
        while (r.hasNext()) {
            switch (r.nextName()) {
                case "name" -> name = r.nextString().trim();
                case "chapters" -> {
                    r.beginArray();
                    while (r.hasNext()) {
                        Bible.Chapter c = readChapter(r);
                        if (c != null) chapters.add(c);
                    }
                    r.endArray();
                }
                default -> r.skipValue();
            }
        }
        r.endObject();
        return name == null || chapters.isEmpty() ? null : new Bible.Book(name, chapters);
    }

    private static Bible.Chapter readChapter(JsonReader r) throws IOException {
        int number = 0;
        List<Bible.Verse> verses = new ArrayList<>();
        r.beginObject();
        while (r.hasNext()) {
            switch (r.nextName()) {
                case "chapter" -> number = r.nextInt();
                case "verses" -> {
                    r.beginArray();
                    while (r.hasNext()) {
                        int v = 0;
                        String text = "";
                        r.beginObject();
                        while (r.hasNext()) {
                            switch (r.nextName()) {
                                case "verse" -> v = r.nextInt();
                                case "text" -> {
                                    if (r.peek() == JsonToken.NULL) r.nextNull();
                                    else text = Text.clean(r.nextString());
                                }
                                default -> r.skipValue();
                            }
                        }
                        r.endObject();
                        if (v > 0 && !text.isEmpty()) verses.add(new Bible.Verse(v, text));
                    }
                    r.endArray();
                }
                default -> r.skipValue();
            }
        }
        r.endObject();
        return number <= 0 || verses.isEmpty() ? null : new Bible.Chapter(number, verses);
    }

    public static void write(Bible bible, OutputStream out) throws IOException {
        try (Writer w = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(out), StandardCharsets.UTF_8))) {
            w.write(MAGIC);
            w.write('\n');
            for (Bible.Book b : bible.books()) {
                w.write("B\t");
                w.write(b.key());
                w.write('\n');
                for (Bible.Chapter c : b.chapters()) {
                    for (Bible.Verse v : c.verses()) {
                        w.write("V\t" + c.number() + "\t" + v.number() + "\t");
                        w.write(v.text().replace('\t', ' ').replace('\n', ' '));
                        w.write('\n');
                    }
                }
            }
        }
    }

    public static Bible read(String id, InputStream in) throws IOException {
        List<Bible.Book> books = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            if (!MAGIC.equals(r.readLine())) throw new IOException("not a Bible Study file: " + id);
            String book = null;
            List<Bible.Chapter> chapters = new ArrayList<>();
            List<Bible.Verse> verses = new ArrayList<>();
            int chapter = -1;
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("B\t")) {
                    if (book != null) {
                        if (chapter > 0) chapters.add(new Bible.Chapter(chapter, verses));
                        books.add(new Bible.Book(book, chapters));
                    }
                    book = line.substring(2);
                    chapters = new ArrayList<>();
                    verses = new ArrayList<>();
                    chapter = -1;
                } else if (line.startsWith("V\t") && book != null) {
                    String[] p = line.split("\t", 4);
                    int c = Integer.parseInt(p[1]);
                    if (c != chapter) {
                        if (chapter > 0) chapters.add(new Bible.Chapter(chapter, verses));
                        verses = new ArrayList<>();
                        chapter = c;
                    }
                    verses.add(new Bible.Verse(Integer.parseInt(p[2]), p.length > 3 ? p[3] : ""));
                }
            }
            if (book != null) {
                if (chapter > 0) chapters.add(new Bible.Chapter(chapter, verses));
                books.add(new Bible.Book(book, chapters));
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            throw new IOException("damaged Bible Study file: " + id, e);
        }
        if (books.isEmpty()) throw new IOException("no books in " + id);
        return new Bible(id, books);
    }

    private BibleFiles() {}
}
