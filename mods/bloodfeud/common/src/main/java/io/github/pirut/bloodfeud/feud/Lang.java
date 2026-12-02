package io.github.pirut.bloodfeud.feud;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The mod's words in one language (TRANSLATING.md). Tables of {@code key=text} lines in
 * {@code /bloodfeud/lang/<code>.lang} (UTF-8, {@code #} comments), every key falling back to English. A text's blanks
 * are {@code {0}}, {@code {1}}, ...; a blank can ask for its word with a preposition and the article it takes, the way
 * Portuguese joins them: {@code {0|de}} is "do Clã da Ravina Musgosa", {@code {0|a}} "ao", {@code {0|em}} "no",
 * {@code {0|por}} "pelo", {@code {0|com}} "com o"; {@code {0|cap}} starts it with a capital. In English the
 * preposition is left to the text, and a word that takes an article gets "the".
 */
public final class Lang {
    public static final String ENGLISH = "en_us", PORTUGUESE = "pt_pt";
    private static final Pattern BLANK = Pattern.compile("\\{(\\d+)((?:\\|[a-z]+)*)}");
    private static final Map<String, Lang> LOADED = new ConcurrentHashMap<>();

    public final String code;
    private final Map<String, String> texts;
    private final Lang fallback;

    private Lang(String code, Map<String, String> texts, Lang fallback) {
        this.code = code;
        this.texts = texts;
        this.fallback = fallback;
    }

    /** The language for a game language code ("pt_pt", "pt_br", "en_gb"...): Portuguese for any Portuguese, else English. */
    public static Lang of(String gameCode) {
        String code = gameCode != null && gameCode.toLowerCase(Locale.ROOT).startsWith("pt") ? PORTUGUESE : ENGLISH;
        return LOADED.computeIfAbsent(code, c -> new Lang(c, read(c), c.equals(ENGLISH) ? null : english()));
    }

    public static Lang english() {
        return of(ENGLISH);
    }

    public boolean portuguese() {
        return code.equals(PORTUGUESE);
    }

    /**
     * The table's files, read in this order: the engine's words, then the game's, the commands', the Ledger book's and
     * the Ledger screen's (one file each, so each part can be translated on its own).
     */
    static final String[] PARTS = {"", ".game", ".commands", ".ledger", ".screen"};

    static Map<String, String> read(String code) {
        Map<String, String> out = new HashMap<>();
        for (String part : PARTS) readInto(out, code + part);
        return out;
    }

    private static void readInto(Map<String, String> out, String file) {
        String code = file;
        try (InputStream in = Lang.class.getResourceAsStream("/bloodfeud/lang/" + file + ".lang")) {
            if (in == null) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                out.put(line.substring(0, eq).strip(), line.substring(eq + 1).strip().replace("\\n", "\n"));
            }
        } catch (IOException e) {
            throw new IllegalStateException("can't read the " + code + " language table", e);
        }
    }

    /** The text for a key, or null when neither this language nor English has it. */
    public String raw(String key) {
        String t = texts.get(key);
        return t != null ? t : fallback != null ? fallback.raw(key) : null;
    }

    public boolean has(String key) {
        return texts.containsKey(key);
    }

    /** A key's text with its blanks filled; the key itself when no language has it (so a missing one shows). */
    public String t(String key, Object... args) {
        String template = raw(key);
        return template == null ? key : fill(template, args);
    }

    public String fill(String template, Object... args) {
        Matcher m = BLANK.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int i = Integer.parseInt(m.group(1));
            String word = i < args.length ? word(args[i], m.group(2)) : m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(word));
        }
        m.appendTail(out);
        return out.toString();
    }

    private String word(Object arg, String flags) {
        String prep = null;
        boolean cap = false;
        for (String f : flags.split("\\|")) {
            if (f.isEmpty()) continue;
            if (f.equals("cap")) cap = true;
            else prep = f;
        }
        String w = arg instanceof Noun n ? n.with(this, prep) : String.valueOf(arg);
        return cap ? Feud.cap(w) : w;
    }

    /**
     * A noun phrase: what it is called in a language, and how it joins a preposition. Pack titles take an article
     * ("o Clã ...", "the ... Pack"), a Brute's name doesn't.
     */
    public interface Noun {
        /** Without an article: "Clã da Ravina Musgosa", "Mossy Ravine Pack", "Grak, o Cruel". */
        String bare(Lang lang);

        /** 'm' or 'f'. */
        default char gender(Lang lang) {
            return 'm';
        }

        default boolean plural(Lang lang) {
            return false;
        }

        default boolean article(Lang lang) {
            return false;
        }

        /** With the article and, in Portuguese, the preposition joined to it. */
        default String with(Lang lang, String prep) {
            String bare = bare(lang);
            if (!lang.portuguese()) return article(lang) ? "the " + bare : bare;
            if (!article(lang)) return prep == null ? bare : prep + " " + bare;
            return join(prep, gender(lang), plural(lang)) + " " + bare;
        }
    }

    /** "o", "da", "aos", "pelas"...: a Portuguese preposition joined to the definite article. */
    public static String join(String prep, char gender, boolean plural) {
        String a = (gender == 'f' ? "a" : "o") + (plural ? "s" : "");
        if (prep == null) return a;
        return switch (prep) {
            case "de" -> "d" + a;
            case "em" -> "n" + a;
            case "por" -> "pel" + a;
            case "a" -> a.startsWith("a") ? "à" + a.substring(1) : "a" + a;
            case "um" -> (gender == 'f' ? "uma" : "um") + (plural ? "s" : ""); // the indefinite article
            default -> prep + " " + a;
        };
    }

    /** A plain word with its grammar, for texts that need one ("a pedra", "o minério"). */
    public record Word(String text, char g, boolean pl, boolean art) implements Noun {
        /** A name: no article. */
        public static Word of(String text, char g) {
            return new Word(text, g, false, false);
        }

        public String bare(Lang lang) {
            return text;
        }

        public char gender(Lang lang) {
            return g;
        }

        public boolean plural(Lang lang) {
            return pl;
        }

        public boolean article(Lang lang) {
            return art;
        }
    }

    // ---------------------------------------------------------------- generated names

    /**
     * A place name from {@link PlaceNames} ("Mossy Ravine") in this language. In Portuguese the noun comes first and
     * the adjective agrees with it: {@code place.noun.Ravine=f Ravina}, {@code place.adj.Mossy=Musgoso Musgosa
     * Musgosos Musgosas}; an adjective written with a leading {@code *} doesn't change ("Bone" is "de Ossos").
     */
    public Place place(String english) {
        if (!portuguese() || english == null) return new Place(english == null ? "" : english, 'f', false);
        int sp = english.indexOf(' ');
        if (sp < 0) return new Place(english, 'f', false);
        String adj = english.substring(0, sp), noun = english.substring(sp + 1);
        String n = raw("place.noun." + noun), a = raw("place.adj." + adj);
        if (n == null || a == null || n.length() < 3) return new Place(english, 'f', false);
        // "f Ravina", "mp Ossos": gender, then p for a plural noun
        int cut = n.indexOf(' ');
        String g = n.substring(0, cut);
        char gender = g.charAt(0);
        boolean plural = g.length() > 1 && g.charAt(1) == 'p';
        String nounWord = n.substring(cut + 1);
        String adjWord;
        if (a.startsWith("*")) adjWord = a.substring(1);
        else {
            String[] forms = a.split(" ");
            int i = (gender == 'f' ? 1 : 0) + (plural ? 2 : 0);
            adjWord = forms[Math.min(i, forms.length - 1)];
        }
        return new Place(nounWord + " " + adjWord, gender, plural);
    }

    /** A place's name and its grammar; it takes an article in Portuguese ("da Ravina Musgosa"), none in English. */
    public record Place(String name, char g, boolean pl) implements Noun {
        public String bare(Lang lang) {
            return name;
        }

        public char gender(Lang lang) {
            return g;
        }

        public boolean plural(Lang lang) {
            return pl;
        }

        public boolean article(Lang lang) {
            return lang.portuguese();
        }
    }

    /** What a pack of a family calls itself ("Pack", "Nest", "Coven"; "Clã", "Ninho", "Sabá") and its grammar. */
    public Word packWord(Family family) {
        String key = switch (family) {
            case SPIDERS -> "pack.word.spiders";
            case WITCHES -> "pack.word.witches";
            default -> "pack.word";
        };
        String w = raw(key);
        if (w == null) w = "m Pack";
        int cut = w.indexOf(' ');
        return new Word(w.substring(cut + 1), w.charAt(0), false, true);
    }

    /** "the Mossy Ravine Pack", "o Clã da Ravina Musgosa" (as a noun: the article comes with the preposition). */
    public Noun packTitle(String place, Family family) {
        Lang lang = this;
        Word word = packWord(family);
        return new Noun() {
            public String bare(Lang l) {
                if (!l.portuguese()) return place + " " + word.text();
                return word.text() + " " + l.place(place).with(l, "de");
            }

            public char gender(Lang l) {
                return lang.packWord(family).g();
            }

            public boolean article(Lang l) {
                return true;
            }
        };
    }

    // ---------------------------------------------------------------- Brutes' names

    private volatile Map<String, String> epithets;

    /**
     * A Brute's epithet in this language. Epithets are kept in English (they are picked from the English book and
     * saved so); the Portuguese book has the same epithet pools, line for line, as {@code masculine|feminine} or one
     * form, so an epithet is found by its place. A made-up one ("Gravel-Tooth") is put together from its halves the
     * Portuguese way ({@code epithet.made}: "Dente-de-Cascalho"). One this language doesn't know stays as it is.
     */
    public String epithet(String english, boolean feminine) {
        if (english == null || english.isEmpty() || !portuguese()) return english;
        Map<String, String> map = epithetMap();
        String pt = map.get(english);
        if (pt == null) {
            int dash = english.indexOf('-');
            if (dash > 0 && english.indexOf('-', dash + 1) < 0) {
                String first = map.get("first:" + english.substring(0, dash)), second = map.get("second:" + english.substring(dash + 1));
                if (first != null && second != null) return t("epithet.made", second, first);
            }
            for (Scar sc : Scar.values()) if (sc.epithet.equals(english) && raw("scar.epithet." + sc.key()) != null) pt = raw("scar.epithet." + sc.key());
            if (pt == null) return english;
        }
        int bar = pt.indexOf('|');
        return bar < 0 ? pt : feminine ? pt.substring(bar + 1) : pt.substring(0, bar);
    }

    private Map<String, String> epithetMap() {
        Map<String, String> m = epithets;
        if (m != null) return m;
        m = new HashMap<>();
        Talk en = Talk.book(), here = Talk.book(this);
        for (Map.Entry<String, java.util.List<String>> e : en.pools().entrySet()) {
            String section = e.getKey();
            if (!section.startsWith("epithets.")) continue;
            java.util.List<String> from = e.getValue(), to = here.pool(section);
            String prefix = section.equals("epithets.first") ? "first:" : section.equals("epithets.second") ? "second:" : "";
            for (int i = 0; i < Math.min(from.size(), to.size()); i++) m.putIfAbsent(prefix + from.get(i), to.get(i));
        }
        epithets = m;
        return m;
    }

    /** "Grak the Cruel", "Grak, o Cruel", "Grak Mão-Podre": a Brute's name and epithet, the witches' in the feminine. */
    public String bruteName(String name, String englishEpithet, Family family) {
        if (englishEpithet == null || englishEpithet.isEmpty()) return name;
        String e = epithet(englishEpithet, family == Family.WITCHES);
        if (!portuguese()) return name + " " + e;
        boolean article = e.startsWith("o ") || e.startsWith("a ") || e.startsWith("os ") || e.startsWith("as ");
        return name + (article ? ", " : " ") + e;
    }

    public Noun brute(Brute b) {
        return Word.of(bruteName(b.name, b.epithet, b.family), b.family == Family.WITCHES ? 'f' : 'm');
    }

    // ---------------------------------------------------------------- why packs do things

    /**
     * A strategic decision's reason in this language. The strategist writes it in English from a fixed set of
     * pieces ("goes for " + a factor, "wants " + one, "trades for " + one, or a whole phrase); each piece has a key:
     * {@code why.raid}, {@code why.pact}, {@code why.trade}, and {@code factor.<english>}. One it doesn't know stays
     * in English.
     */
    public String why(String english) {
        if (english == null || !portuguese()) return english;
        for (String[] form : new String[][]{{"goes for ", "why.raid"}, {"wants ", "why.pact"}, {"trades for ", "why.trade"}}) {
            if (english.startsWith(form[0])) return t(form[1], factor(english.substring(form[0].length())));
        }
        return factor(english);
    }

    private String factor(String english) {
        String f = raw("factor." + english);
        if (f != null) return f;
        if (english.endsWith(" it lacks")) {
            String r = english.substring(0, english.length() - " it lacks".length());
            for (io.github.pirut.bloodfeud.feud.strategy.Resource res : io.github.pirut.bloodfeud.feud.strategy.Resource.values()) {
                if (res.title.equals(r)) return t("factor.lacks", new Msg.Term("res." + res.key()));
            }
        }
        return english;
    }

    // ---------------------------------------------------------------- the names everyone uses

    /** "the Mossy Ravine Pack", "o Clã da Ravina Musgosa": with its article, lower case (cap it at a sentence start). */
    public String title(Pack p) {
        return packTitle(p.place, p.family).with(this, null);
    }

    public Noun clan(Pack p) {
        return Msg.Clan.of(p);
    }

    /** A Brute's name and epithet: "Grak the Cruel", "Grak, o Cruel". */
    public String name(Brute b) {
        return bruteName(b.name, b.epithet, b.family);
    }

    /** "Mossy Ravine", "Ravina Musgosa" (no article). */
    public String placeName(String english) {
        return place(english).name();
    }

    public String rank(Rank r) {
        return t("rank." + r.name().toLowerCase(Locale.ROOT));
    }

    /** "Camp", "Acampamento": the settlement level as a title. */
    public String tier(SettlementTier t) {
        return t("tier.title." + t.key);
    }

    /** "Ruined Camp", "Acampamento em Ruínas". */
    public String tierTitle(SettlementTier t, boolean ruined) {
        return ruined && t != SettlementTier.NONE ? t("tier.ruined", tier(t)) : tier(t);
    }

    public String trait(Trait t) {
        return t("trait." + t.key());
    }

    public String traitText(Trait t) {
        return t("trait." + t.key() + ".text");
    }

    /** "the Rotten", "os Podres". */
    public String family(Family f) {
        return new Msg.Term("family." + f.key()).with(this, null);
    }

    /** "stone", "pedra". */
    public String resource(io.github.pirut.bloodfeud.feud.strategy.Resource r) {
        return new Msg.Term("res." + r.key()).bare(this);
    }

    /** A number with one decimal, the language's way: "0.9" in English, "0,9" in Portuguese. */
    public String num(double v) {
        String s = String.format(Locale.ROOT, "%.1f", v);
        return portuguese() ? s.replace('.', ',') : s;
    }
}
