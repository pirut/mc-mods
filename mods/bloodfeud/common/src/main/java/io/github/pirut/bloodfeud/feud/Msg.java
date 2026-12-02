package io.github.pirut.bloodfeud.feud;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Something the engine tells, kept as what happened rather than in one language (TRANSLATING.md): a key into the
 * language tables and its words. A pack's chronicle saves it {@link #encode encoded}, so each player reads it in their
 * own language; a chronicle line saved before (plain English) is shown as it was. The words are kept as they were when
 * it happened (a Brute's name and epithet then, a pack's place and family), so a later rename doesn't rewrite history.
 */
public final class Msg {
    private static final char START = '\u0001', SEP = '\u0002', PART = '\u0003';
    /** The key that joins its words, each a message, with spaces: several sentences told as one. */
    public static final String JOIN = "@join";

    public final String key;
    private final Object[] args;

    private Msg(String key, Object[] args) {
        this.key = key;
        this.args = args;
    }

    /** A message; its words are Strings, numbers, Messages, or the nouns below. */
    public static Msg of(String key, Object... args) {
        return new Msg(key, args);
    }

    /** Sentences told as one. */
    public static Msg join(Msg... parts) {
        return new Msg(JOIN, parts);
    }

    public String render(Lang lang) {
        if (key.equals(JOIN)) {
            StringBuilder out = new StringBuilder();
            for (Object a : args) {
                if (out.length() > 0) out.append(' ');
                out.append(((Msg) a).render(lang));
            }
            return out.toString();
        }
        Object[] words = new Object[args.length];
        for (int i = 0; i < args.length; i++) words[i] = args[i] instanceof Msg m ? m.render(lang) : args[i];
        return lang.t(key, words);
    }

    public String english() {
        return render(Lang.english());
    }

    @Override
    public String toString() {
        return english();
    }

    /** A saved line in a language: a message, or an old line of plain English, shown as it is. */
    public static String render(String stored, Lang lang) {
        if (stored == null || stored.isEmpty() || stored.charAt(0) != START) return stored;
        try {
            return decode(stored).render(lang);
        } catch (RuntimeException e) {
            return stored.substring(1); // a line this version can't read: better something than nothing
        }
    }

    // ---------------------------------------------------------------- the words

    /** A Brute as it was named then. */
    public record BruteName(String name, String epithet, Family family) implements Lang.Noun {
        public static BruteName of(Brute b) {
            return new BruteName(b.name, b.epithet == null ? "" : b.epithet, b.family);
        }

        public String bare(Lang lang) {
            return lang.bruteName(name, epithet, family);
        }

        public char gender(Lang lang) {
            return family == Family.WITCHES ? 'f' : 'm';
        }
    }

    /** A pack, by its place and family: "the Mossy Ravine Pack", "o Clã da Ravina Musgosa". */
    public record Clan(String place, Family family) implements Lang.Noun {
        public static Clan of(Pack p) {
            return new Clan(p.place, p.family);
        }

        public String bare(Lang lang) {
            return lang.packTitle(place, family).bare(lang);
        }

        public char gender(Lang lang) {
            return lang.packWord(family).g();
        }

        public boolean article(Lang lang) {
            return true;
        }
    }

    /** A place's name: "Mossy Ravine", "a Ravina Musgosa". */
    public record Place(String english) implements Lang.Noun {
        public String bare(Lang lang) {
            return lang.place(english).name();
        }

        public char gender(Lang lang) {
            return lang.place(english).g();
        }

        public boolean plural(Lang lang) {
            return lang.place(english).pl();
        }

        public boolean article(Lang lang) {
            return lang.portuguese();
        }
    }

    /** Why a pack did what it did, as the strategist said it in English ("goes for revenge"): see {@link Lang#why}. */
    public record Why(String english) implements Lang.Noun {
        public String bare(Lang lang) {
            return lang.why(english);
        }
    }

    /**
     * A word from the language tables with its grammar: {@code term.<key>=<flags> <text>}, flags m or f, then p for a
     * plural and a for one that takes an article ("fa pedra", "ma Rotten" for "the Rotten" in English).
     */
    public record Term(String key) implements Lang.Noun {
        private String[] parts(Lang lang) {
            String v = lang.raw("term." + key);
            if (v == null) return new String[]{"m", key};
            int cut = v.indexOf(' ');
            return cut < 0 ? new String[]{"m", v} : new String[]{v.substring(0, cut), v.substring(cut + 1)};
        }

        public String bare(Lang lang) {
            return parts(lang)[1];
        }

        public char gender(Lang lang) {
            return parts(lang)[0].charAt(0);
        }

        public boolean plural(Lang lang) {
            return parts(lang)[0].indexOf('p') > 0;
        }

        public boolean article(Lang lang) {
            return parts(lang)[0].indexOf('a') > 0;
        }
    }

    // ---------------------------------------------------------------- saving

    public String encode() {
        StringBuilder out = new StringBuilder().append(START).append(key);
        for (Object a : args) out.append(SEP).append(encodeArg(a));
        return out.toString();
    }

    private static String encodeArg(Object a) {
        if (a instanceof BruteName b) return "b:" + b.name + PART + b.epithet + PART + b.family.key();
        if (a instanceof Clan c) return "c:" + c.place + PART + c.family.key();
        if (a instanceof Place p) return "l:" + p.english;
        if (a instanceof Term t) return "t:" + t.key;
        if (a instanceof Why w) return "w:" + w.english;
        if (a instanceof Msg m) return "m:" + Base64.getUrlEncoder().encodeToString(m.encode().getBytes(StandardCharsets.UTF_8));
        if (a instanceof Integer || a instanceof Long) return "n:" + a;
        return "s:" + a;
    }

    public static Msg decode(String stored) {
        String[] parts = stored.substring(1).split(String.valueOf(SEP), -1);
        List<Object> args = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) args.add(decodeArg(parts[i]));
        return new Msg(parts[0], args.toArray());
    }

    private static Object decodeArg(String s) {
        String body = s.substring(2);
        String[] f = body.split(String.valueOf(PART), -1);
        return switch (s.charAt(0)) {
            case 'b' -> new BruteName(f[0], f[1], family(f[2]));
            case 'c' -> new Clan(f[0], family(f[1]));
            case 'l' -> new Place(body);
            case 't' -> new Term(body);
            case 'w' -> new Why(body);
            case 'm' -> decode(new String(Base64.getUrlDecoder().decode(body), StandardCharsets.UTF_8));
            case 'n' -> Long.parseLong(body);
            default -> body;
        };
    }

    private static Family family(String key) {
        Family f = Family.byKey(key);
        return f == null ? Family.ROTTEN : f;
    }
}
