package io.github.pirut.biblestudy.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The books of the Bible: their keys (the English names the translation files use), display names, and the chapter
 * counts of the 66-book canon that the reading plans are built from. Books outside this list (the deuterocanon in
 * Catholic Bibles) still read fine; they sort after the 66 and show their key as their name.
 */
public final class Books {
    /** Key, display name, chapters. */
    private static final Object[][] CANON = {
            {"Genesis", "Genesis", 50}, {"Exodus", "Exodus", 40}, {"Leviticus", "Leviticus", 27}, {"Numbers", "Numbers", 36},
            {"Deuteronomy", "Deuteronomy", 34}, {"Joshua", "Joshua", 24}, {"Judges", "Judges", 21}, {"Ruth", "Ruth", 4},
            {"I Samuel", "1 Samuel", 31}, {"II Samuel", "2 Samuel", 24}, {"I Kings", "1 Kings", 22}, {"II Kings", "2 Kings", 25},
            {"I Chronicles", "1 Chronicles", 29}, {"II Chronicles", "2 Chronicles", 36}, {"Ezra", "Ezra", 10},
            {"Nehemiah", "Nehemiah", 13}, {"Esther", "Esther", 10}, {"Job", "Job", 42}, {"Psalms", "Psalms", 150},
            {"Proverbs", "Proverbs", 31}, {"Ecclesiastes", "Ecclesiastes", 12}, {"Song of Solomon", "Song of Solomon", 8},
            {"Isaiah", "Isaiah", 66}, {"Jeremiah", "Jeremiah", 52}, {"Lamentations", "Lamentations", 5},
            {"Ezekiel", "Ezekiel", 48}, {"Daniel", "Daniel", 12}, {"Hosea", "Hosea", 14}, {"Joel", "Joel", 3}, {"Amos", "Amos", 9},
            {"Obadiah", "Obadiah", 1}, {"Jonah", "Jonah", 4}, {"Micah", "Micah", 7}, {"Nahum", "Nahum", 3},
            {"Habakkuk", "Habakkuk", 3}, {"Zephaniah", "Zephaniah", 3}, {"Haggai", "Haggai", 2}, {"Zechariah", "Zechariah", 14},
            {"Malachi", "Malachi", 4},
            {"Matthew", "Matthew", 28}, {"Mark", "Mark", 16}, {"Luke", "Luke", 24}, {"John", "John", 21}, {"Acts", "Acts", 28},
            {"Romans", "Romans", 16}, {"I Corinthians", "1 Corinthians", 16}, {"II Corinthians", "2 Corinthians", 13},
            {"Galatians", "Galatians", 6}, {"Ephesians", "Ephesians", 6}, {"Philippians", "Philippians", 4},
            {"Colossians", "Colossians", 4}, {"I Thessalonians", "1 Thessalonians", 5}, {"II Thessalonians", "2 Thessalonians", 3},
            {"I Timothy", "1 Timothy", 6}, {"II Timothy", "2 Timothy", 4}, {"Titus", "Titus", 3}, {"Philemon", "Philemon", 1},
            {"Hebrews", "Hebrews", 13}, {"James", "James", 5}, {"I Peter", "1 Peter", 5}, {"II Peter", "2 Peter", 3},
            {"I John", "1 John", 5}, {"II John", "2 John", 1}, {"III John", "3 John", 1}, {"Jude", "Jude", 1},
            {"Revelation of John", "Revelation", 22},
    };
    /** Display names for books outside the 66. */
    private static final Map<String, String> EXTRA = Map.of(
            "I Maccabees", "1 Maccabees", "II Maccabees", "2 Maccabees", "I Esdras", "1 Esdras", "II Esdras", "2 Esdras",
            "Prayer of Manasses", "Prayer of Manasseh");

    /** Short forms that aren't the start of the book's name. */
    private static final Map<String, String> ALIASES = Map.of(
            "jn", "John", "mt", "Matthew", "mk", "Mark", "lk", "Luke", "jas", "James", "jdg", "Judges",
            "1jn", "I John", "2jn", "II John", "3jn", "III John", "song", "Song of Solomon");

    public static final int OLD_TESTAMENT = 39;
    private static final Map<String, Integer> ORDER = new HashMap<>();
    public static final List<String> KEYS;

    static {
        String[] keys = new String[CANON.length];
        for (int i = 0; i < CANON.length; i++) {
            keys[i] = (String) CANON[i][0];
            ORDER.put(keys[i], i);
        }
        KEYS = List.of(keys);
    }

    public static String display(String key) {
        Integer i = ORDER.get(key);
        if (i != null) return (String) CANON[i][1];
        return EXTRA.getOrDefault(key, key);
    }

    /** Canon position, or a large number for books outside the 66. */
    public static int order(String key) {
        return ORDER.getOrDefault(key, 1000);
    }

    public static boolean inCanon(String key) {
        return ORDER.containsKey(key);
    }

    /** Chapters in a canon book, or 0. */
    public static int chapters(String key) {
        Integer i = ORDER.get(key);
        return i == null ? 0 : (Integer) CANON[i][2];
    }

    public static boolean newTestament(String key) {
        Integer i = ORDER.get(key);
        return i != null && i >= OLD_TESTAMENT;
    }

    /** Finds a book key from a name the player types ("1 john", "rev", "Psalm"). Null when nothing fits. */
    public static String find(String typed) {
        String t = norm(typed);
        if (t.isEmpty()) return null;
        String alias = ALIASES.get(t);
        if (alias != null) return alias;
        for (Object[] b : CANON) if (norm((String) b[1]).equals(t) || norm((String) b[0]).equals(t)) return (String) b[0];
        for (Object[] b : CANON) if (norm((String) b[1]).startsWith(t)) return (String) b[0];
        return null;
    }

    private static String norm(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replace(" ", "").replace(".", "");
    }

    private Books() {}
}
