package io.github.pirut.biblestudy.core;

/**
 * A place in the Bible: a book (by its English key, such as "Genesis" or "I Samuel"), a chapter and a verse. Verse 0
 * means the whole chapter. Keys are the same in every translation, so bookmarks and notes follow you between them.
 */
public record Ref(String book, int chapter, int verse) implements Comparable<Ref> {
    public static Ref chapter(String book, int chapter) {
        return new Ref(book, chapter, 0);
    }

    /** "Genesis 1:3", or "Genesis 1" for a whole chapter. Parsed back by {@link #parse}. */
    public String key() {
        return verse > 0 ? book + " " + chapter + ":" + verse : book + " " + chapter;
    }

    /** The reference as a reader would write it, with the book's display name. */
    public String display() {
        String name = Books.display(book);
        return verse > 0 ? name + " " + chapter + ":" + verse : name + " " + chapter;
    }

    public Ref withoutVerse() {
        return verse == 0 ? this : new Ref(book, chapter, 0);
    }

    /** Parses {@link #key()} output. Returns null for anything else. */
    public static Ref parse(String key) {
        if (key == null) return null;
        int space = key.lastIndexOf(' ');
        if (space <= 0) return null;
        String book = key.substring(0, space);
        String rest = key.substring(space + 1);
        try {
            int colon = rest.indexOf(':');
            if (colon < 0) return new Ref(book, Integer.parseInt(rest), 0);
            return new Ref(book, Integer.parseInt(rest.substring(0, colon)), Integer.parseInt(rest.substring(colon + 1)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public int compareTo(Ref o) {
        int c = Integer.compare(Books.order(book), Books.order(o.book));
        if (c == 0) c = book.compareTo(o.book);
        if (c == 0) c = Integer.compare(chapter, o.chapter);
        if (c == 0) c = Integer.compare(verse, o.verse);
        return c;
    }

    @Override
    public String toString() {
        return key();
    }
}
