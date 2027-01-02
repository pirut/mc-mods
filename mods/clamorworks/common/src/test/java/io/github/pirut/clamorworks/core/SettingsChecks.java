package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.clamorworks.core.settings.SettingsText;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

/** The table of settings, what it makes of what players write and send, and the files. */
final class SettingsChecks {
    static void table() {
        Set<String> names = new HashSet<>();
        for (Side side : Side.values()) {
            for (Setting s : AllSettings.of(side)) {
                Check.that(s.id.matches("[a-z0-9_]+"), s.id + " is a plain id");
                Check.that(names.add(s.name), s.name + " is there once");
                Check.that(!s.line.endsWith(".") && s.line.length() > 20 && s.line.length() < 140, s.id + " has one plain line");
                Check.equal(s.normal, s.read(s.normal), s.id + " as it is normally");
                Check.equal(s.normal, s.value(), s.id + " starts as normal");
                Check.equal(s.normal, s.from(s.toNumber(s.normal)), s.id + " as a number and back");
                Check.that(s.read(null) == null && s.read("") == null && s.read("nonsense") == null && s.read("NaN") == null, s.id + " takes no nonsense");
                Check.that(s.read("9".repeat(5000)) == null, s.id + " takes nothing endless");
                Random r = new Random(s.id.hashCode());
                for (int i = 0; i < 300; i++) {
                    String t = s.from((r.nextDouble() * 3 - 1) * (s.most - s.least + 1));
                    Check.equal(t, s.read(t), s.id + " understands what it writes");
                    Check.that(s.toNumber(t) >= s.least && s.toNumber(t) <= s.most, s.id + " stays in its range: " + t);
                }
            }
        }
        Check.equal("5", AllSettings.SWARM.read("1e9"), "too much is the most");
        Check.equal("0", AllSettings.SWARM.read("-3"), "too little is the least");
        Check.equal("0.35", AllSettings.SWARM.read(" 0.3499999 "), "two digits");
        Check.equal("always", AllSettings.TRAIN_CHUNKS.read(" Always "), "a choice in any case");
    }

    static void presets() {
        Map<String, String> was = AllSettings.now(Side.WORLD);
        Check.that(AllSettings.preset("normal").fits(was), "a new world is normal");
        for (AllSettings.Preset p : AllSettings.PRESETS) {
            p.values().forEach((id, v) -> Check.equal(v, AllSettings.find(id).read(v), p.id() + " sets " + id));
            AllSettings.change(Side.WORLD, p.values());
            int fit = 0;
            for (AllSettings.Preset q : AllSettings.PRESETS) if (q.fits(AllSettings.now(Side.WORLD))) fit++;
            Check.equal(1, fit, "only " + p.id() + " fits after " + p.id());
        }
        // Somebody sends what isn't theirs, isn't there, or means nothing
        AllSettings.change(Side.WORLD, was);
        Map<String, String> bad = new HashMap<>(Map.of("tell_alarm", "false", "no_such_thing", "1", "swarm", "much", "skarn", "off"));
        List<Setting> changed = AllSettings.change(Side.WORLD, bad);
        Check.equal(List.of(AllSettings.SKARN), changed, "only what makes sense changes");
        Check.that(AllSettings.find("tell_alarm").on(), "a player's own setting isn't the server's business");
        Check.equal(List.of(), AllSettings.change(Side.WORLD, bad), "the same again changes nothing");
        int[] heard = {0};
        AllSettings.listen(() -> heard[0]++);
        AllSettings.change(Side.WORLD, was);
        AllSettings.change(Side.WORLD, was);
        Check.equal(1, heard[0], "listeners hear of a change once");
    }

    static void files() throws IOException {
        List<Setting> all = AllSettings.of(Side.WORLD);
        String fresh = SettingsText.with("", "Settings", all);
        Check.equal(AllSettings.now(Side.WORLD), props(fresh), "a new file says what is");
        Check.equal(fresh, SettingsText.with(fresh, "Settings", all), "writing it again changes nothing");
        String own = "# mine\r\nswarm : 1.00\nsomething=else\n\n  skarn=nonsense\n#swarm_cap=5\n";
        String kept = SettingsText.with(own, "Settings", all);
        Check.that(kept.startsWith("# mine\nswarm : 1.00\nsomething=else\n\n  skarn=true\n#swarm_cap=5\n"), "what is there keeps its place: " + kept);
        Map<String, String> read = props(kept);
        Check.equal("else", read.remove("something"), "others' lines stay");
        read.put("swarm", AllSettings.SWARM.read(read.get("swarm")));
        Check.equal(AllSettings.now(Side.WORLD), read, "and all the rest is added");
        AllSettings.change(Side.WORLD, Map.of("swarm", "2.5"));
        Check.that(SettingsText.with(own, "Settings", all).contains("\nswarm : 2.5\n"), "a new value goes where the old one was");
        AllSettings.change(Side.WORLD, Map.of("swarm", "1"));
    }

    private static Map<String, String> props(String text) throws IOException {
        Properties p = new Properties();
        p.load(new StringReader(text));
        Map<String, String> out = new HashMap<>();
        for (String k : p.stringPropertyNames()) out.put(k, p.getProperty(k));
        return out;
    }

    private SettingsChecks() {}
}
