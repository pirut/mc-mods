package io.github.pirut.biblestudy.core;

/** A run of verses in one chapter, such as John 3:1-21. {@code from == 0} means the whole chapter. */
public record Passage(String book, int chapter, int from, int to) {
    public static Passage chapter(String book, int chapter) {
        return new Passage(book, chapter, 0, 0);
    }

    public static Passage of(String book, int chapter, int from, int to) {
        return new Passage(book, chapter, from, to);
    }

    public boolean wholeChapter() {
        return from == 0;
    }

    public boolean contains(int verse) {
        return wholeChapter() || (verse >= from && verse <= to);
    }

    public Ref start() {
        return new Ref(book, chapter, from);
    }

    public String display() {
        String name = Books.display(book) + " " + chapter;
        if (wholeChapter()) return name;
        return from == to ? name + ":" + from : name + ":" + from + "-" + to;
    }

    /** "John 3:1-21" form with the book's key, read back by {@link #parse}. */
    public String key() {
        if (wholeChapter()) return book + " " + chapter;
        return book + " " + chapter + ":" + from + (to != from ? "-" + to : "");
    }

    public static Passage parse(String key) {
        int space = key.lastIndexOf(' ');
        String book = key.substring(0, space);
        String rest = key.substring(space + 1);
        int colon = rest.indexOf(':');
        if (colon < 0) return chapter(book, Integer.parseInt(rest));
        int chapter = Integer.parseInt(rest.substring(0, colon));
        String verses = rest.substring(colon + 1);
        int dash = verses.indexOf('-');
        int from = Integer.parseInt(dash < 0 ? verses : verses.substring(0, dash));
        int to = dash < 0 ? from : Integer.parseInt(verses.substring(dash + 1));
        return of(book, chapter, from, to);
    }
}
