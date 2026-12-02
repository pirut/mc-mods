package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TRANSLATING.md: no player ever reads a bare key. Every English key has a Portuguese text with no blank the English
 * doesn't fill, and every key built from the game's own names (ranks, levels, traits, families, resources...) exists.
 */
class LangCoverageTest {
    private static final Pattern BLANK = Pattern.compile("\\{(\\d+)");

    private static Map<String, String> table(String code) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : Lang.PARTS) {
            try (InputStream in = Lang.class.getResourceAsStream("/bloodfeud/lang/" + code + part + ".lang")) {
                if (in == null) continue;
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.isBlank() || line.strip().startsWith("#") || !line.contains("=")) continue;
                    out.put(line.substring(0, line.indexOf('=')).strip(), line.substring(line.indexOf('=') + 1).strip());
                }
            }
        }
        return out;
    }

    private static TreeSet<Integer> blanks(String text) {
        TreeSet<Integer> out = new TreeSet<>();
        Matcher m = BLANK.matcher(text);
        while (m.find()) out.add(Integer.parseInt(m.group(1)));
        return out;
    }

    @Test
    void everyEnglishKeyHasPortuguese() throws Exception {
        Map<String, String> en = table("en_us"), pt = table("pt_pt");
        List<String> missing = new ArrayList<>(), extraBlanks = new ArrayList<>();
        for (Map.Entry<String, String> e : en.entrySet()) {
            String p = pt.get(e.getKey());
            if (p == null) {
                missing.add(e.getKey());
                continue;
            }
            TreeSet<Integer> pb = blanks(p);
            pb.removeAll(blanks(e.getValue()));
            if (!pb.isEmpty()) extraBlanks.add(e.getKey() + " " + pb);
        }
        assertTrue(missing.isEmpty(), "no Portuguese for " + missing);
        assertTrue(extraBlanks.isEmpty(), "Portuguese blanks the English doesn't fill: " + extraBlanks);
    }

    @Test
    void everyNameTheGameBuildsHasAKey() {
        for (Lang lang : new Lang[]{Lang.english(), Lang.of("pt_pt")}) {
            List<String> keys = new ArrayList<>();
            for (Rank r : Rank.values()) keys.add("rank." + r.name().toLowerCase(java.util.Locale.ROOT));
            for (SettlementTier t : SettlementTier.values()) keys.add("tier.title." + t.key);
            for (SettlementTier t : SettlementTier.values()) if (t != SettlementTier.NONE) keys.add("term.tier." + t.key);
            for (Trait t : Trait.values()) {
                keys.add("trait." + t.key());
                keys.add("trait." + t.key() + ".text");
            }
            for (Scar s : Scar.values()) {
                keys.add("scar.epithet." + s.key());
                keys.add("scar.left." + s.key());
                keys.add("scar.name." + s.key());
            }
            for (Family f : Family.values()) {
                keys.add("term.family." + f.key());
                keys.add("term.kin." + f.key());
            }
            for (Resource r : Resource.values()) keys.add("term.res." + r.key());
            for (String s : new String[]{"pact", "hostile", "wary", "friendly", "neutral"}) keys.add("state." + s);
            for (String s : new String[]{"bold", "wary", "greedy", "honourable", "ambitious"}) keys.add("mood." + s);
            for (String s : new String[]{"raid", "pact", "submit", "trade", "idle"}) {
                keys.add("plan.word." + s);
                keys.add("report.plan." + s);
            }
            List<String> missing = new ArrayList<>();
            for (String k : keys) if (lang.raw(k) == null) missing.add(k);
            assertTrue(missing.isEmpty(), lang.code + " lacks " + missing);
        }
    }
}
