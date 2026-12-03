package io.github.pirut.biblestudy.core;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Cleans verse text from the source files, and folds text for search. */
public final class Text {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    // Spaces the Chinese and Japanese files put between words, which those languages don't use.
    private static final Pattern CJK_GAP = Pattern.compile("(?<=[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\u3000-\\u303F\\uFF00-\\uFFEF])\\s+(?=[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\u3000-\\u303F\\uFF00-\\uFFEF])");

    /** Tidies one verse: paragraph marks out, dashes the game's font draws, single spaces. */
    public static String clean(String s) {
        if (s == null) return "";
        s = s.replace('¶', ' ').replace('–', '-').replace(' ', ' ').replace(' ', ' ');
        s = SPACES.matcher(s).replaceAll(" ").trim();
        s = CJK_GAP.matcher(s).replaceAll("");
        return s;
    }

    /** Lower case without accents, for search. */
    public static String fold(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        return MARKS.matcher(n).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private Text() {}
}
