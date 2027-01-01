package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Ration;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.core.logic.Sum;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.core.logic.Tie;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Signal cables, calculators, comparers. */
final class LogicChecks {
    private static final int BLUE = SignalGraph.BLUE, YELLOW = SignalGraph.YELLOW, IN = SignalGraph.IN, OUT = SignalGraph.OUT;
    private static final String A = "letter:a", B = "letter:b", C = "letter:c", IRON = "minecraft:iron_ingot", COAL = "minecraft:coal";

    private static Signals sig(Object... pairs) {
        In.Pad p = new In.Pad();
        for (int i = 0; i < pairs.length; i += 2) p.add((String) pairs[i], ((Number) pairs[i + 1]).longValue());
        return p.done();
    }

    private static Condition when(Term a, Op op, Term b) {
        return new Condition(a, op, b);
    }

    private static Constant says(Object... pairs) {
        List<Constant.Line> l = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) l.add(new Constant.Line((String) pairs[i], (Integer) pairs[i + 1]));
        return new Constant(true, l);
    }

    // ------------------------------------------------------------------ small parts

    static void names() {
        for (String s : List.of(IRON, "letter:a", "letter:9", "color:pink", "fluid:water", "name:Coal needed", Sig.FULL)) Check.that(Sig.valid(s), s);
        for (String s : List.of("", "x", "letter:aa", "letter:A", "color:beige", "stat:nonsense", "name:", "name: x", "name:" + "x".repeat(25), "name:a\tb",
                "Minecraft:iron", "minecraft iron", "fluid:Water", "name:\u00a7cred")) Check.that(!Sig.valid(s), "not a signal: " + s);
        Check.that(Sig.key(A) == Sig.key("letter:" + "a") && Sig.name(Sig.key(A)).equals(A) && Sig.find("name:never heard of") == -1, "keys");
        for (int i = 0; i < 1000; i++) Check.equal("name:n" + i, Sig.name(Sig.key("name:n" + i)), "many names");
        Signals s = sig(A, 3, B, -2, A, 4, C, 5, C, -5);
        Check.that(s.size() == 2 && s.get(A) == 7 && s.get(B) == -2 && s.get(C) == 0 && s.equals(sig(B, -2, A, 7)), "adding up: " + s);
        Check.equal(Signals.MOST, sig(A, 1L << 40).get(A), "an end to numbers");
    }

    /** Block entities whose settings go along in plans and with the copy key; see world/Builder. */
    private static final Set<String> KEEP = Set.of("MachineBlockEntity", "ArmBlockEntity", "BeltBlockEntity", "StationPostBlockEntity", "LongGunBlockEntity",
            "PostBlockEntity", "GateBlockEntity");
    /** Those with nothing a player could set, but for a condition on a signal cable, which SignalWorld keeps for every block alike. */
    private static final Map<String, String> NOTHING_TO_SET = Map.ofEntries(Map.entry("TankBlockEntity", "holds fluid"),
            Map.entry("PipeBlockEntity", "holds fluid"), Map.entry("PipeDiveBlockEntity", "holds fluid"), Map.entry("HeatPipeBlockEntity", "holds heat"),
            Map.entry("TowerBlockEntity", "holds drones"), Map.entry("FlameTurretBlockEntity", "holds oil"), Map.entry("ListeningPostBlockEntity", "only listens"),
            Map.entry("BoltTurretBlockEntity", "holds clips"), Map.entry("LensTurretBlockEntity", "holds power"), Map.entry("GeodeBlockEntity", "not ours to set"),
            Map.entry("HowlerBlockEntity", "holds noise"), Map.entry("MotherSeamBlockEntity", "not ours to set"), Map.entry("RelayBlockEntity", "tied to its twin by hand, and there can only be one of those"));

    /** So that a new block can't be forgotten: whoever adds one has to say here whether it keeps settings. Needs the sources. */
    static void settings() {
        Path root = null;
        for (String s : List.of("../common/src/main/java", "src/main/java", "main/java", "common/src/main/java", "mods/clamorworks/common/src/main/java")) {
            Path p = Path.of(s, "io/github/pirut/clamorworks");
            // Each loader has a few classes of its own under the same name: only the common ones have machines
            if (root == null && Files.isDirectory(p.resolve("machine"))) root = p;
        }
        if (root == null) {
            System.out.println("      no sources here: nothing compared");
            return;
        }
        Pattern kind = Pattern.compile("(abstract )?class (\\w+BlockEntity)\\b[^{]*?\\bextends \\w*BlockEntity\\b([^{]*)\\{");
        Set<String> found = new HashSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String name = f.getFileName().toString(), src = Files.readString(f);
                if (name.endsWith("Work.java") && !name.equals("Work.java") && src.contains("void turn(int")) {
                    Check.that(src.contains("void copySettings(") && src.contains("void pasteSettings("), name + " has something to turn, but doesn't keep it for plans");
                }
                Matcher m = kind.matcher(src);
                while (m.find()) {
                    String c = m.group(2);
                    if (m.group(1) != null) continue;
                    found.add(c);
                    boolean keeps = m.group(3).contains("Builder") && src.contains("void copySettings(") && src.contains("void pasteSettings(");
                    Check.that(KEEP.contains(c) || NOTHING_TO_SET.containsKey(c), c + " is new: does a player set anything on it? Implement world/Builder, and name it in LogicChecks");
                    Check.equal(KEEP.contains(c), keeps, c + " keeps its settings");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (String c : KEEP) Check.that(found.contains(c), c + " is gone: take it off the list");
        for (String c : NOTHING_TO_SET.keySet()) Check.that(found.contains(c), c + " is gone: take it off the list");
        System.out.printf("      %d kinds of block, %d keep settings%n", found.size(), KEEP.size());
    }

    /** Two messages of one name stop the game from starting, and no compiler sees it. Needs the sources. */
    static void channels() {
        Path root = null;
        for (String s : List.of("../common/src/main/java", "src/main/java", "main/java", "common/src/main/java", "mods/clamorworks/common/src/main/java")) {
            Path p = Path.of(s, "io/github/pirut/clamorworks");
            if (root == null && Files.isDirectory(p.resolve("machine"))) root = p;
        }
        if (root == null) return;
        Pattern name = Pattern.compile("(\\w+)\\s*=\\s*Clamorworks\\.id\\(\"([^\"]+)\"\\)"), use = Pattern.compile("Net\\.to(?:Server|Client)\\(\\s*([^,]+?),");
        Map<String, String> names = new java.util.HashMap<>(), taken = new java.util.HashMap<>();
        List<String[]> uses = new java.util.ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String file = f.getFileName().toString().replace(".java", ""), src = Files.readString(f);
                for (Matcher m = name.matcher(src); m.find(); ) names.put(file + "." + m.group(1), m.group(2));
                for (Matcher m = use.matcher(src); m.find(); ) uses.add(new String[] {file, m.group(1).trim()});
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (String[] u : uses) {
            String id = u[1].startsWith("Clamorworks.id(\"") ? u[1].substring(16, u[1].length() - 2) : names.get(u[1].contains(".") ? u[1] : u[0] + "." + u[1]);
            Check.that(id != null, u[0] + " opens a channel whose name can't be read here: " + u[1]);
            String before = taken.putIfAbsent(id, u[0]);
            Check.that(before == null, "channel \"" + id + "\" is taken twice: " + before + " and " + u[0]);
        }
        Check.that(taken.size() > 50, "channels found: " + taken.size());
    }

    /**
     * Positions are saved and sent by world/Spot, which alone keeps heights above 2047 and below -2047 apart. A tag's entry that is a position
     * anywhere must not be written or read as a bare number anywhere else. Needs the sources.
     */
    static void positions() {
        Path root = null;
        for (String s : List.of("../common/src/main/java", "src/main/java", "main/java", "common/src/main/java", "mods/clamorworks/common/src/main/java")) {
            Path p = Path.of(s, "io/github/pirut/clamorworks");
            if (root == null && Files.isDirectory(p.resolve("machine"))) root = p;
        }
        if (root == null) return;
        Map<String, String> sources = new java.util.TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java") && !p.endsWith("world/Spot.java")).toList()) sources.put(root.relativize(f).toString(), Files.readString(f));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Pattern spot = Pattern.compile("\\bSpot\\.(?:put|get)\\([^;\"]*?\"(\\w+)\""), bare = Pattern.compile("\\b(?:put|get)Long\\(\"(\\w+)\""),
                raw = Pattern.compile("\\bputLong\\([^;]*?(?:asLong\\(\\)|Spots?\\.key\\()|\\bBlockPos\\.of\\([^;)]*\\bgetLong\\(");
        Set<String> names = new HashSet<>();
        for (String src : sources.values()) for (Matcher m = spot.matcher(src); m.find(); ) names.add(m.group(1));
        Check.that(names.size() > 5 && names.contains("pos") && names.contains("at"), "entries that are positions: " + names);
        sources.forEach((file, src) -> {
            for (Matcher m = bare.matcher(src); m.find(); ) Check.that(!names.contains(m.group(1)), file + " has \"" + m.group(1) + "\" as a bare number, which is a position elsewhere: use Spot.put and Spot.get");
            Matcher m = raw.matcher(src);
            boolean found = m.find();
            Check.that(!found, file + " saves or sends a position as a bare number: use Spot.put and Spot.get" + (found ? ": " + m.group() : ""));
        });
    }

    /** What a request tag asks for when a recipe is put on it. */
    static void rations() {
        Check.equal(3, Ration.rounds(2000, 0.5), "a slow recipe: a few rounds");
        Check.equal(30, Ration.rounds(20, 1), "half a minute's worth");
        Check.equal(64, Ration.rounds(1, 4), "never without end");
        Check.equal(64, Ration.rounds(0, 9), "a recipe in no time");
        Check.equal(3, Ration.rounds(20, 0), "a machine that stands still");
        Check.equal(90, Ration.amount(3, 30, 64), "three of it, thirty times");
        Check.equal(256, Ration.amount(10, 64, 64), "four stacks at most");
        Check.equal(4, Ration.amount(2, 30, 1), "what doesn't stack");
        Check.equal(9, Ration.amount(9, 3, 1), "but always enough for one round");
        Random r = new Random(5);
        for (int i = 0; i < 20000; i++) {
            int count = 1 + r.nextInt(64), rounds = Ration.rounds(1 + r.nextInt(3000), r.nextDouble() * 8), stack = r.nextBoolean() ? 64 : 1 + r.nextInt(64), n = Ration.amount(count, rounds, stack);
            Check.that(n >= count && n <= Math.max(count, 4 * stack) && n <= (long) count * rounds, count + " x " + rounds + " of " + stack + " gives " + n);
        }
    }

    /** Who hangs on the same cable: for the key that ties a block where another one is tied. */
    static void together() {
        SignalGraph g = new SignalGraph();
        SignalGraph.Node[] n = new SignalGraph.Node[6];
        for (int i = 0; i < n.length; i++) n[i] = g.put(i, i == 3 ? Calculator.NEW : says());
        g.link(BLUE, 0, IN, 1, IN);
        g.link(BLUE, 1, IN, 2, IN);
        g.link(BLUE, 2, IN, 3, OUT);
        g.link(YELLOW, 2, IN, 4, IN);
        Check.that(g.together(n[0], IN, n[2], IN, BLUE) && g.together(n[0], IN, n[3], OUT, BLUE), "along the blue one");
        Check.that(!g.together(n[0], IN, n[3], IN, BLUE) && !g.together(n[0], IN, n[2], IN, YELLOW) && !g.together(n[5], IN, n[5], IN, BLUE), "other side, other colour, none");
        Set<String> seen = new HashSet<>();
        g.along(n[1], IN, BLUE, (id, side) -> seen.add(id + "/" + side));
        Check.equal(Set.of("0/0", "1/0", "2/0", "3/1"), seen, "everybody on it");
        g.unlink(BLUE, 1, IN, 2, IN);
        Check.that(!g.together(n[0], IN, n[2], IN, BLUE) && g.together(n[2], IN, n[3], OUT, BLUE), "cut in two");
        seen.clear();
        g.along(n[5], IN, BLUE, (id, side) -> seen.add(id + "/" + side));
        Check.that(seen.isEmpty(), "nobody without a cable");
    }

    /** A block that waits for "met" must never be told so by an old answer, or by none. */
    static void sure() {
        SignalGraph g = new SignalGraph();
        Tie tie = new Tie(new Tie.Settings(false, when(Term.of(A), Op.AT_LEAST, Term.of(5)), List.of(), false));
        SignalGraph.Node n = g.put(1, tie);
        g.put(2, says(A, 7));
        g.link(BLUE, 1, IN, 2, IN);
        Check.that(!tie.sure(), "just loaded: nobody has looked");
        g.tick();
        g.tick();
        Check.that(tie.sure() && tie.met(), "met from the start, and known to be");
        tie.set(tie.set().with(when(Term.of(A), Op.AT_LEAST, Term.of(9))));
        g.wake(n);
        Check.that(!tie.sure(), "a new condition: the old answer doesn't count");
        g.tick();
        Check.that(tie.sure() && !tie.met(), "looked again");
        tie.set(new Tie.Settings(true, when(Term.of(A), Op.AT_LEAST, Term.of(9)), List.of(), false));
        Check.that(tie.sure(), "the same condition, something else set");
        g.unlink(BLUE, 1, IN, 2, IN);
        Check.equal(0, n.cables(), "cut");
    }

    static void terms() {
        In in = In.of(sig(A, 5, B, -3, IRON, 12));
        Check.that(when(Term.of(A), Op.SAME, Term.of(5)).test(in) && !when(Term.of(C), Op.MORE, Term.of(0)).test(in), "plain");
        Check.that(when(Term.EACH, Op.MORE, Term.of(10)).test(in) && !when(Term.ALL, Op.MORE, Term.of(10)).test(in), "any and all");
        Check.that(when(Term.ALL, Op.AT_LEAST, Term.of(-3)).test(in) && !when(Term.ALL, Op.LESS, Term.of(99)).test(In.of(Signals.NONE)), "all of nothing is no");
        Check.that(when(Term.SUM, Op.SAME, Term.of(14)).test(in) && when(Term.KINDS_OF, Op.SAME, Term.of(3)).test(in), "sum and kinds");
        Check.that(when(Term.MOST, Op.SAME, Term.of(12)).test(in) && when(Term.LEAST, Op.SAME, Term.of(-3)).test(in), "most and least");
        // Measured by iron, but not iron by itself
        Check.that(!when(Term.EACH, Op.AT_LEAST, Term.of(IRON)).test(in) && when(Term.EACH, Op.LESS, Term.of(IRON)).test(in), "not by itself");
        for (Term t : List.of(Term.of(-7), Term.of("name:a = b"), Term.EACH, Term.ALL, Term.SUM, Term.KINDS_OF, Term.MOST, Term.LEAST)) Check.equal(t, Term.parse(t.text()), "text of " + t);
        for (String s : List.of("", "=", "=x", "*number", "*signal", "*what", "letter:", "=99999999999999999999")) Check.that(Term.parse(s) == null, "no term: " + s);
        Check.equal(Term.of(Signals.MOST), Term.parse("=3000000000"), "cut off");
        Check.that(Condition.parse("letter:a\tLESS\t*each") == null && Condition.parse("letter:a\tLESS") == null && Condition.parse(null) == null, "no condition");

        int[][] sums = {{7, 3, 10, 4, 21, 2, 1, 3, 7, 3, 7, 4}, {-7, 3, -4, -10, -21, -2, 2, -7, 3, -7 & 3, -7 | 3, -7 ^ 3}, {5, 0, 5, 5, 0, 0, 0, 0, 5, 0, 5, 5}};
        for (int[] r : sums) for (Sum op : Sum.values()) Check.equal(r[2 + op.ordinal()], op.of(r[0], r[1]), r[0] + " " + op + " " + r[1]);
        Check.equal(Signals.MOST, Sum.TIMES.of(Signals.MOST, Signals.MOST), "no wrapping round");

        Calculator c = new Calculator(Term.EACH, Sum.TIMES, Term.of(A), null);
        Check.equal(c, Calculator.parse(c.text()), "calculator text");
        Check.equal(sig(B, -15, IRON, 60), c.think(in), "each times a");
        Check.equal(sig(C, 45), new Calculator(Term.EACH, Sum.TIMES, Term.of(A), C).think(in), "all together");
        Comparer.Settings s = new Comparer.Settings(when(Term.of(A), Op.LESS, Term.of(3)), when(Term.of(A), Op.MORE, Term.of(9)), Term.of("name:x y"), null, Term.of(B));
        Check.equal(s, Comparer.Settings.parse(s.text()), "comparer text");
        Check.equal(Comparer.Settings.NEW, Comparer.Settings.parse(Comparer.Settings.NEW.text()), "fresh comparer");
        Check.equal(Calculator.NEW, Calculator.parse(Calculator.NEW.text()), "fresh calculator");
        Constant k = says(A, 5, "name:stock = low", -2);
        Check.equal(k, Constant.parse(k.text()), "constant text");
        Check.equal(Constant.NEW, Constant.parse(Constant.NEW.text()), "fresh constant");
        for (Tie.Settings t : List.of(new Tie.Settings(true, null, List.of(), false), new Tie.Settings(false, when(Term.of(IRON), Op.LESS, Term.of(200)), List.of(A, IRON), true))) {
            Check.equal(t, Tie.Settings.parse(t.text()), "tie text");
        }
        Random rnd = new Random(3);
        String[] good = {c.text(), s.text(), k.text(), new Tie.Settings(true, when(Term.EACH, Op.MORE, Term.SUM), List.of(A), false).text()};
        for (int i = 0; i < 20000; i++) {
            StringBuilder b = new StringBuilder(good[rnd.nextInt(good.length)]);
            for (int j = rnd.nextInt(4); j >= 0 && b.length() > 0; j--) b.setCharAt(rnd.nextInt(b.length()), "\t=*:a0-".charAt(rnd.nextInt(7)));
            // Whatever comes in: nothing, or something that can be written down again
            Calculator c2 = Calculator.parse(b.toString());
            Comparer.Settings s2 = Comparer.Settings.parse(b.toString());
            Constant k2 = Constant.parse(b.toString());
            Tie.Settings t2 = Tie.Settings.parse(b.toString());
            Check.that((c2 == null || c2.equals(Calculator.parse(c2.text()))) && (s2 == null || s2.equals(Comparer.Settings.parse(s2.text())))
                    && (k2 == null || k2.equals(Constant.parse(k2.text()))) && (t2 == null || t2.equals(Tie.Settings.parse(t2.text()))), "garbage: " + b);
        }
    }

    // ------------------------------------------------------------------ what players build

    static void circuits() {
        // One tick per calculator
        SignalGraph g = new SignalGraph();
        g.put(1, says(A, 5));
        g.put(2, new Calculator(Term.of(A), Sum.TIMES, Term.of(3), B));
        g.put(3, new Calculator(Term.of(B), Sum.ADD, Term.of(1), C));
        g.link(BLUE, 1, IN, 2, IN);
        g.link(YELLOW, 2, OUT, 3, IN);
        g.tick();
        Check.equal(Signals.NONE, g.get(2).said(), "not yet");
        g.tick();
        g.tick();
        Check.equal(sig(B, 15), g.get(2).said(), "times 3");
        g.tick();
        Check.equal(sig(C, 16), g.get(3).said(), "and 1");
        for (int i = 0; i < 3; i++) g.tick();
        Check.that(g.asleep(), "then it sleeps");

        // A counter that goes round: counts itself up, 0 to 9
        g = new SignalGraph();
        g.put(1, new Calculator(Term.of(A), Sum.ADD, Term.of(1), B));
        g.put(2, new Calculator(Term.of(B), Sum.REST, Term.of(10), A));
        g.link(BLUE, 1, OUT, 2, IN);
        g.link(BLUE, 2, OUT, 1, IN);
        int last = 0, laps = 0;
        for (int i = 0; i < 400; i++) {
            g.tick();
            int now = g.get(2).said().get(A);
            if (now == last) continue;
            Check.equal((last + 1) % 10, now, "the next number");
            if (now == 0) laps++;
            last = now;
        }
        Check.that(laps >= 18 && !g.asleep(), "a clock keeps going: " + laps);

        // Memory: each + 0 into itself keeps what was put in
        g = new SignalGraph();
        SignalGraph.Node hand = g.put(1, new Hand());
        g.put(2, new Calculator(Term.EACH, Sum.ADD, Term.of(0), null));
        g.link(YELLOW, 2, OUT, 2, IN);
        g.link(YELLOW, 1, IN, 2, IN);
        for (int n = 1; n <= 5; n++) {
            hand(g, hand, sig(IRON, 2, COAL, n));
            g.tick();
            hand(g, hand, Signals.NONE);
            for (int i = 0; i < 3; i++) g.tick();
            Check.equal(sig(IRON, 2 * n, COAL, n * (n + 1) / 2), g.get(2).said(), "adds up pulses");
        }
        for (int i = 0; i < 3; i++) g.tick();
        Check.that(g.asleep(), "and sleeps while it remembers");

        // On below 10, off above 50
        g = new SignalGraph();
        hand = g.put(1, new Hand());
        Comparer c = new Comparer(new Comparer.Settings(when(Term.of(COAL), Op.LESS, Term.of(10)), when(Term.of(COAL), Op.MORE, Term.of(50)), Term.of(A), 1, Term.of(15)), false);
        g.put(2, c);
        g.link(BLUE, 1, IN, 2, IN);
        int[][] steps = {{30, 0}, {9, 1}, {30, 1}, {50, 1}, {51, 0}, {30, 0}, {10, 0}, {3, 1}};
        g.tick();
        Check.that(c.on() && c.strength() == 15, "nothing is less than 10");
        hand(g, hand, sig(COAL, 60));
        g.tick();
        for (int[] s : steps) {
            hand(g, hand, sig(COAL, s[0]));
            g.tick();
            Check.that(c.on() == (s[1] == 1), "coal " + s[0]);
        }
        g.tick();
        Check.equal(sig(A, 1), g.get(2).said(), "says so");

        // Both colours on one block count once for the block itself
        g = new SignalGraph();
        Tie tie = new Tie(new Tie.Settings(true, when(Term.of(IRON), Op.SAME, Term.of(7)), List.of(), false));
        SignalGraph.Node n = g.put(1, tie);
        tie.words(sig(IRON, 4));
        g.put(2, says(IRON, 3));
        g.link(BLUE, 1, IN, 2, IN);
        g.put(3, says(COAL, 1));
        g.link(YELLOW, 1, IN, 3, IN);
        for (int i = 0; i < 3; i++) g.tick();
        Check.that(tie.met() && g.heard(n, IN).equals(sig(IRON, 7, COAL, 1)), "4 and 3 is 7");
        Check.that(g.nets() == 2 && g.spread(n, IN, BLUE) == 2, "two cables");
        g.remove(2);
        for (int i = 0; i < 2; i++) g.tick();
        Check.that(!tie.met() && g.nets() == 1, "cut");
        tie.set(tie.set().with(null));
        g.wake(n);
        g.tick();
        Check.that(tie.met() && tie.deaf(), "without a condition all is well");
    }

    /** Says what the test wants. */
    private static final class Hand implements SignalGraph.Brain {
        Signals says = Signals.NONE;

        @Override
        public Signals think(In in) {
            return says;
        }
    }

    private static void hand(SignalGraph g, SignalGraph.Node n, Signals what) {
        ((Hand) n.brain()).says = what;
        g.say(n, what);
    }

    // ------------------------------------------------------------------ against a plain model

    private static final String[] SIGS = {A, B, C, IRON, COAL, "fluid:water"};

    /** The same rules written down as simply as possible: everything is worked out again every tick. */
    private static final class Model {
        record Cable(int color, long a, int sideA, long b, int sideB) {}

        static final class N {
            Object set;
            boolean on;
            Map<String, Long> said = new TreeMap<>(), next = new TreeMap<>();
        }

        final Map<Long, N> nodes = new TreeMap<>();
        final List<Cable> cables = new ArrayList<>();

        boolean split(long id) {
            return !(nodes.get(id).set instanceof Hand);
        }

        void tick() {
            for (N n : nodes.values()) n.said = n.next;
            for (Map.Entry<Long, N> e : nodes.entrySet()) {
                Map<String, Long> in = new TreeMap<>();
                boolean own = false;
                for (int color = 0; color < 2; color++) {
                    for (String end : reach(color, e.getKey(), IN)) {
                        long id = Long.parseLong(end.split("/")[0]);
                        int side = Integer.parseInt(end.split("/")[1]);
                        if (split(id) && side == IN) continue;
                        if (!split(id) && id == e.getKey()) {
                            if (own) continue;
                            own = true;
                        }
                        nodes.get(id).said.forEach((s, v) -> in.merge(s, v, Long::sum));
                    }
                }
                in.values().removeIf(v -> v == 0);
                e.getValue().next = think(e.getValue(), in);
            }
        }

        /** All ends on the same cable, none if there is none. */
        Set<String> reach(int color, long id, int side) {
            Set<String> seen = new HashSet<>();
            List<String> queue = new ArrayList<>(List.of(id + "/" + side));
            while (!queue.isEmpty()) {
                String at = queue.remove(0);
                if (!seen.add(at)) continue;
                for (Cable c : cables) {
                    if (c.color != color) continue;
                    String a = c.a + "/" + c.sideA, b = c.b + "/" + c.sideB;
                    if (a.equals(at)) queue.add(b);
                    if (b.equals(at)) queue.add(a);
                }
            }
            return seen.size() == 1 ? Set.of() : seen;
        }

        static long value(Term t, Map<String, Long> in) {
            return clamp(switch (t.kind()) {
                case NUMBER -> t.number();
                case SIGNAL -> in.getOrDefault(t.signal(), 0L);
                case SUM -> in.values().stream().mapToLong(v -> v).sum();
                case KINDS -> in.size();
                case MOST -> in.values().stream().mapToLong(v -> v).max().orElse(0);
                case LEAST -> in.values().stream().mapToLong(v -> v).min().orElse(0);
                case EACH, ALL -> 0;
            });
        }

        static boolean met(Condition c, Map<String, Long> in) {
            int b = (int) value(c.b(), in);
            if (!c.a().is(Term.Kind.EACH) && !c.a().is(Term.Kind.ALL)) return c.op().test((int) value(c.a(), in), b);
            List<Boolean> r = new ArrayList<>();
            in.forEach((s, v) -> {
                if (!s.equals(c.b().signal())) r.add(c.op().test((int) clamp(v), b));
            });
            return c.a().is(Term.Kind.EACH) ? r.contains(true) : !r.isEmpty() && !r.contains(false);
        }

        static long clamp(long n) {
            return Math.max(-Signals.MOST, Math.min(Signals.MOST, n));
        }

        Map<String, Long> think(N n, Map<String, Long> in) {
            Map<String, Long> out = new TreeMap<>();
            if (n.set instanceof Hand h) {
                h.says.forEach((s, v) -> out.put(s, (long) v));
            } else if (n.set instanceof Calculator c) {
                boolean ea = c.a().is(Term.Kind.EACH), eb = c.b().is(Term.Kind.EACH);
                if (!ea && !eb) {
                    if (c.out() != null) out.put(c.out(), (long) c.op().of((int) value(c.a(), in), (int) value(c.b(), in)));
                } else {
                    String skip = ea ? c.b().signal() : c.a().signal();
                    in.forEach((s, v) -> {
                        if (s.equals(skip)) return;
                        int x = (int) clamp(v), r = c.op().of(ea ? x : (int) value(c.a(), in), eb ? x : (int) value(c.b(), in));
                        out.merge(c.out() == null ? s : c.out(), (long) r, Long::sum);
                    });
                }
            } else if (n.set instanceof Comparer.Settings c) {
                if (c.off() == null) n.on = met(c.on(), in);
                else n.on = !met(c.off(), in) && (n.on || met(c.on(), in));
                if (n.on && c.say() != null) {
                    if (c.say().is(Term.Kind.SIGNAL)) {
                        out.put(c.say().signal(), c.as() != null ? c.as() : value(c.say(), in));
                    } else {
                        in.forEach((s, v) -> {
                            boolean pass = !c.on().a().is(Term.Kind.EACH) || c.off() != null
                                    || !s.equals(c.on().b().signal()) && c.on().op().test((int) clamp(v), (int) value(c.on().b(), in));
                            if (pass) out.put(s, c.as() != null ? c.as() : clamp(v));
                        });
                    }
                }
            }
            out.replaceAll((s, v) -> clamp(v));
            out.values().removeIf(v -> v == 0);
            return out;
        }
    }

    private static Term term(Random r, boolean left, boolean all) {
        return switch (r.nextInt(left ? 9 : 7)) {
            case 0, 1 -> Term.of(r.nextInt(12) == 0 ? 2_000_000_000 : r.nextInt(21) - 8);
            case 2, 3 -> Term.of(SIGS[r.nextInt(SIGS.length)]);
            case 4 -> Term.SUM;
            case 5 -> Term.KINDS_OF;
            case 6 -> r.nextBoolean() ? Term.MOST : Term.LEAST;
            default -> all && r.nextInt(3) == 0 ? Term.ALL : Term.EACH;
        };
    }

    private static Condition condition(Random r) {
        return new Condition(term(r, true, true), Op.values()[r.nextInt(6)], term(r, false, false));
    }

    private static Object settings(Random r, int kind) {
        return switch (kind) {
            case 0 -> new Hand();
            case 1 -> new Calculator(term(r, true, false), Sum.values()[r.nextInt(Sum.values().length)], term(r, r.nextInt(4) == 0, false),
                    r.nextInt(3) == 0 ? null : SIGS[r.nextInt(SIGS.length)]);
            default -> new Comparer.Settings(condition(r), r.nextInt(3) == 0 ? condition(r) : null,
                    r.nextInt(6) == 0 ? null : r.nextBoolean() ? Term.EACH : Term.of(SIGS[r.nextInt(SIGS.length)]), r.nextBoolean() ? null : r.nextInt(9) - 2, Term.of(15));
        };
    }

    private static SignalGraph.Brain brain(Object set, boolean on) {
        return set instanceof Comparer.Settings c ? new Comparer(c, on) : (SignalGraph.Brain) set;
    }

    static void fuzz() {
        for (int seed = 0; seed < 400; seed++) {
            Random r = new Random(seed);
            SignalGraph g = new SignalGraph();
            Model m = new Model();
            int count = 3 + r.nextInt(14), busy = 0;
            for (int tick = 0; tick < 120; tick++) {
                for (int e = r.nextInt(tick < 5 ? 12 : 3); e > 0; e--) {
                    long a = r.nextInt(count), b = r.nextInt(count);
                    int what = r.nextInt(tick < 5 ? 8 : 14);
                    if (what < 2) {
                        // Same kind again: the cables stay, a comparer starts afresh
                        Model.N old = m.nodes.get(a);
                        int kind = r.nextInt(3);
                        Object set = settings(r, kind);
                        boolean split = kind != 0;
                        if (old != null && split == m.split(a)) {
                            old.set = set;
                            old.on = false;
                        } else {
                            m.cables.removeIf(c -> c.a == a || c.b == a);
                            Model.N n = new Model.N();
                            n.set = set;
                            m.nodes.put(a, n);
                        }
                        g.put(a, brain(set, false));
                    } else if (what < 7) {
                        int color = r.nextInt(2), sa = r.nextInt(2), sb = r.nextInt(2);
                        if (!m.nodes.containsKey(a) || !m.nodes.containsKey(b)) continue;
                        if (!m.split(a)) sa = IN;
                        if (!m.split(b)) sb = IN;
                        Model.Cable c = new Model.Cable(color, a, sa, b, sb), d = new Model.Cable(color, b, sb, a, sa);
                        boolean there = m.cables.contains(c) || m.cables.contains(d), same = a == b && sa == sb;
                        Check.equal(there, g.linked(color, a, sa, b, sb), "linked");
                        if (r.nextInt(3) == 0) {
                            Check.equal(there, g.unlink(color, b, sb, a, sa), "cut");
                            m.cables.remove(c);
                            m.cables.remove(d);
                        } else {
                            Check.equal(!there && !same, g.link(color, a, sa, b, sb), "tie");
                            if (!there && !same) m.cables.add(c);
                        }
                    } else if (what == 7 && r.nextInt(4) == 0) {
                        Check.equal(m.nodes.remove(a) != null, g.remove(a), "remove");
                        m.cables.removeIf(c -> c.a == a || c.b == a);
                    } else if (m.nodes.get(a) != null && m.nodes.get(a).set instanceof Hand h) {
                        h.says = r.nextInt(3) == 0 ? Signals.NONE : sig(SIGS[r.nextInt(SIGS.length)], r.nextInt(15) - 4, SIGS[r.nextInt(SIGS.length)], r.nextInt(9));
                        g.say(g.get(a), h.says);
                        m.nodes.get(a).next = m.think(m.nodes.get(a), Map.of());
                    }
                }
                if (tick % 40 == 39) g = rebuilt(g, m, r);
                // A brain that was just put in says what the old one was going to say for one more tick
                g.tick();
                m.tick();
                busy += g.thoughts();
                for (Map.Entry<Long, Model.N> e : m.nodes.entrySet()) {
                    SignalGraph.Node n = g.get(e.getKey());
                    same(e.getValue().said, n.said(), "seed " + seed + " tick " + tick + " node " + e.getKey() + " said");
                    same(e.getValue().next, n.next(), "seed " + seed + " tick " + tick + " node " + e.getKey() + " next, " + e.getValue().set);
                    if (n.brain() instanceof Comparer c) Check.equal(e.getValue().on, c.on(), "on");
                }
                Check.equal(m.nodes.size(), g.size(), "size");
            }
            Check.that(busy > 0, "something happened");
        }
    }

    /** As if saved and loaded, with everything put back in another order. */
    private static SignalGraph rebuilt(SignalGraph old, Model m, Random r) {
        SignalGraph g = new SignalGraph();
        List<Long> ids = new ArrayList<>(m.nodes.keySet());
        Collections.shuffle(ids, r);
        for (long id : ids) {
            Model.N n = m.nodes.get(id);
            g.put(id, brain(n.set, n.on));
        }
        List<Model.Cable> cables = new ArrayList<>(m.cables);
        Collections.shuffle(cables, r);
        for (Model.Cable c : cables) Check.that(g.link(c.color, c.b, c.sideB, c.a, c.sideA), "tie again");
        for (long id : ids) {
            g.restore(g.get(id), old.get(id).said());
            g.say(g.get(id), old.get(id).next());
        }
        return g;
    }

    private static void same(Map<String, Long> want, Signals got, String where) {
        Map<String, Long> have = new TreeMap<>();
        got.forEach((s, n) -> have.put(s, (long) n));
        Check.equal(want, have, where);
    }

    // ------------------------------------------------------------------ speed

    static void benchmark() {
        // 5,000 blocks: 1,000 sensors on twenty cables of fifty, each cable read by a hundred calculators and comparers; and 1,000 counters
        SignalGraph g = new SignalGraph();
        List<SignalGraph.Node> hands = new ArrayList<>();
        long id = 0;
        Random r = new Random(1);
        for (int net = 0; net < 20; net++) {
            long first = -1;
            for (int i = 0; i < 50; i++) {
                SignalGraph.Node n = g.put(++id, new Hand());
                hands.add(n);
                if (first >= 0) g.link(net & 1, first, IN, id, IN);
                first = id;
            }
            for (int i = 0; i < 100; i++) {
                g.put(++id, i % 2 == 0 ? new Calculator(Term.of("name:n" + r.nextInt(200)), Sum.ADD, Term.of(1), A)
                        : new Comparer(new Comparer.Settings(when(Term.of("name:n" + r.nextInt(200)), Op.LESS, Term.of(50)), null, Term.of(B), 1, Term.of(15)), false));
                g.link(net & 1, first, IN, id, IN);
            }
        }
        for (int i = 0; i < 1000; i++) {
            g.put(++id, new Calculator(Term.of(A), Sum.ADD, Term.of(1), B));
            g.put(++id, new Calculator(Term.of(B), Sum.REST, Term.of(20), A));
            g.link(BLUE, id, OUT, id - 1, IN);
            g.link(BLUE, id - 1, OUT, id, IN);
        }
        Check.equal(5000, g.size(), "nodes");
        long start = System.nanoTime();
        g.tick();
        double tie = (System.nanoTime() - start) / 1e6;
        double[] ms = new double[2];
        for (int round = 0; round < 2; round++) {
            int ticks = 800;
            long thoughts = 0;
            start = System.nanoTime();
            for (int t = 0; t < ticks; t++) {
                // A fifth of the sensors see something new each tick, 20 kinds of things each
                for (int i = t % 5; i < hands.size(); i += 5) {
                    In.Pad p = new In.Pad();
                    for (int k = 0; k < 20; k++) p.add("name:n" + (i * 7 + k) % 200, t % 90 + k);
                    hand(g, hands.get(i), p.done());
                }
                g.tick();
                thoughts += g.thoughts();
            }
            ms[0] = (System.nanoTime() - start) / 1e6 / ticks;
            ms[1] = (double) thoughts / ticks;
        }
        for (int i = 0; i < 1000; i++) g.remove(5000 - 2 * i);
        for (int i = 0; i < 5; i++) g.tick();
        Check.that(g.asleep(), "quiet once the clocks are gone");
        start = System.nanoTime();
        for (int i = 0; i < 1_000_000; i++) g.tick();
        System.out.printf("      logic: 5,000 nodes all busy %.3f ms a tick (%,.0f thoughts), tied together in %.1f ms, asleep %.1f ns a tick%n", ms[0], ms[1], tie,
                (System.nanoTime() - start) / 1e6);
        Check.that(ms[0] < 15, "5,000 nodes in " + ms[0] + " ms a tick");
    }

    private LogicChecks() {}
}
