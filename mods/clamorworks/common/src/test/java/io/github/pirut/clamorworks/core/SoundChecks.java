package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.sound.Chorus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** That every sound has its files, its words and its place, and who of a factory is heard. How they sound is measured by tools/gen/check_sounds.py. */
final class SoundChecks {
    private static final long MOST = 4_000_000;

    // ------------------------------------------------------------------ files

    static void files() {
        try {
            look(root());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** src/main, wherever this is run from. */
    private static Path root() {
        for (String s : new String[] {"../common/src/main", "src/main", "main", "common/src/main", "mods/clamorworks/common/src/main"}) if (Files.isRegularFile(Path.of(s, "resources/assets/clamorworks/sounds.json"))) return Path.of(s);
        throw new AssertionError("no sounds.json: run this from mods/clamorworks/common");
    }

    private static void look(Path main) throws IOException {
        Path assets = main.resolve("resources/assets/clamorworks");
        String json = Files.readString(assets.resolve("sounds.json")), lang = Files.readString(assets.resolve("lang/en_us.json"));
        String java = Files.readString(main.resolve("java/io/github/pirut/clamorworks/world/Sounds.java"));
        // Our own generator writes it, one key to a line: no need for a parser
        Map<String, List<String>> events = new HashMap<>();
        List<String> now = null;
        for (String line : json.split("\n")) {
            Matcher event = Pattern.compile("^ \"([\\w.]+)\": \\{").matcher(line), name = Pattern.compile("\"name\": \"clamorworks:([\\w/]+)\"").matcher(line);
            if (event.find()) events.put(event.group(1), now = new ArrayList<>());
            if (name.find() && now != null) now.add(name.group(1));
        }
        Check.that(events.size() > 200, "events in sounds.json: " + events.size());
        Set<Path> used = new HashSet<>();
        for (Map.Entry<String, List<String>> e : events.entrySet()) {
            Check.that(!e.getValue().isEmpty(), e.getKey() + " has no files");
            Check.that(Pattern.compile("\"subtitles\\.clamorworks\\." + Pattern.quote(e.getKey()) + "\": \"[^\"]+\"").matcher(lang).find(), e.getKey() + " has no subtitle in en_us.json: run tools/gen/data.py");
            for (String f : e.getValue()) {
                Path p = assets.resolve("sounds/" + f + ".ogg");
                Check.that(Files.isRegularFile(p), e.getKey() + ": no file " + f + ".ogg. Run tools/gen/sounds.py");
                used.add(p);
                vorbis(f, Files.readAllBytes(p));
            }
        }
        long all = 0;
        try (Stream<Path> files = Files.walk(assets.resolve("sounds"))) {
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                Check.that(used.contains(p), "nobody plays " + assets.relativize(p));
                all += Files.size(p);
            }
        }
        Check.that(all < MOST, "all sounds together take " + all + " bytes");
        // What the code can ask for, and nothing else
        Set<String> asked = new HashSet<>();
        for (Matcher m = Pattern.compile("= (?:sound|loop)\\(\"([\\w.]+)\"").matcher(java); m.find(); ) asked.add(m.group(1));
        for (Matcher m = Pattern.compile("machine\\(\"(\\w+)\", \\d").matcher(java); m.find(); ) asked.add("machine." + m.group(1));
        for (Matcher m = Pattern.compile("voice\\(\"(\\w+)\", (\\d+)").matcher(java); m.find(); ) {
            for (String s : new String[] {"step", "idle", "strike", "land", "hurt", "death"}) if (!s.equals("step") || !m.group(2).equals("0")) asked.add("skarn." + m.group(1) + "." + s);
        }
        for (String id : asked) Check.that(events.containsKey(id), id + " is in Sounds.java, but not in sounds.json");
        for (String id : events.keySet()) Check.that(asked.contains(id), id + " is in sounds.json, but not in Sounds.java");
        for (MachineSpec s : MachineSpec.values()) if (s.din() > 0) Check.that(events.containsKey("machine." + s.id()), s.id() + " makes Din and no sound");
    }

    /** Only one channel can come from a place, and the game wants Ogg Vorbis. */
    private static void vorbis(String f, byte[] b) {
        Check.that(b.length > 60 && new String(b, 0, 4, StandardCharsets.US_ASCII).equals("OggS") && new String(b, 29, 6, StandardCharsets.US_ASCII).equals("vorbis"), f + " is not Ogg Vorbis");
        int rate = b[40] & 255 | (b[41] & 255) << 8 | (b[42] & 255) << 16;
        Check.that(b[39] == 1, f + " has " + b[39] + " channels, and would be heard from nowhere");
        Check.equal(44100, rate, f + ": rate");
    }

    // ------------------------------------------------------------------ who is heard

    private static void run(Chorus<String> c, int ticks, Runnable tell) {
        for (int i = 0; i < ticks; i++) {
            if (i % 8 == 0) tell.run();
            float[] was = new float[c.voices().size()];
            List<Chorus.Voice<String>> before = List.copyOf(c.voices());
            for (int k = 0; k < was.length; k++) was[k] = before.get(k).volume;
            c.tick(0, 0, 0);
            for (int k = 0; k < was.length; k++) Check.that(Math.abs(before.get(k).volume - was[k]) < 0.17, "a voice jumps from " + was[k] + " to " + before.get(k).volume);
            Check.that(c.voices().size() <= Chorus.MOST, "too many voices: " + c.voices().size());
        }
    }

    static void chorus() {
        // One machine: softly up, where it stands, softly gone
        Chorus<String> c = new Chorus<>();
        run(c, 60, () -> c.tell("drill", 1, 3, 0, 0, 1.1f, 1, 28));
        Check.equal(1, c.voices().size(), "one machine, one voice");
        Chorus.Voice<String> v = c.voices().get(0);
        float alone = v.volume;
        Check.near(Chorus.ALONE * Chorus.falls(3 / 28.0), alone, 0.01, "how loud one is");
        Check.near(3, v.x, 0.01, "where it is");
        Check.near(1.1, v.pitch, 0.01, "its pitch");
        run(c, 90, () -> {});
        Check.equal(0, c.voices().size(), "it was told of no more, and is gone");

        // A field of them: one voice, louder, never over 1
        Chorus<String> field = new Chorus<>();
        run(field, 60, () -> {
            for (int i = 0; i < 25; i++) field.tell("drill", i, 3 + i % 5 * 2, 0, i / 5 * 2 - 4, 1, 1, 28);
        });
        Check.equal(1, field.voices().size(), "a field is one voice");
        Check.that(field.voices().get(0).volume > alone * 1.3 && field.voices().get(0).volume <= 1, "a field is louder: " + field.voices().get(0).volume);

        // Fields on either side are heard on either side
        Chorus<String> two = new Chorus<>();
        run(two, 40, () -> {
            two.tell("drill", 1, 14, 0, 0, 1, 1, 28);
            two.tell("drill", 2, -14, 0, 0, 1, 1, 28);
        });
        Check.equal(2, two.voices().size(), "two sides");
        Check.that(two.voices().get(0).x * two.voices().get(1).x < 0, "one on each side");

        // Hundreds of kinds all over: at most so many, and the nearest are among them
        Chorus<String> many = new Chorus<>();
        Random r = new Random(7);
        double[] at = new double[300];
        for (int i = 0; i < at.length; i++) at[i] = 2 + r.nextDouble() * 22;
        run(many, 80, () -> {
            for (int i = 0; i < at.length; i++) many.tell("k" + i, i, at[i], 0, 0, 1, 1, 28);
        });
        Check.equal(Chorus.MOST, many.voices().size(), "a big factory");
        double far = many.voices().stream().mapToDouble(q -> q.x).max().orElseThrow();
        int nearer = 0;
        for (double d : at) if (d < far - 1) nearer++;
        Check.that(nearer <= Chorus.MOST + 8, "the nearest go first: " + nearer + " are nearer than the farthest heard");
        double power = many.voices().stream().mapToDouble(q -> q.volume * q.volume).sum();
        Check.that(power < 2.5, "all together it stays bearable: " + power);

        // Walking past moves a voice without a jump, and it stays the same voice
        Chorus<String> walk = new Chorus<>();
        for (int i = 0; i < 300; i++) {
            if (i % 8 == 0) for (int k = 0; k < 6; k++) walk.tell("belt", k, k * 2, 0, 0, 1, 1, 12);
            Chorus.Voice<String> was = walk.voices().isEmpty() ? null : walk.voices().get(0);
            double x = was == null ? 0 : was.x;
            walk.tick(i * 0.04, 0, 1);
            if (was != null) Check.that(walk.voices().get(0) == was && Math.abs(was.x - x) < 1.5, "the voice of a row of belts jumps");
        }
    }

    private SoundChecks() {}
}
