package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Tiers;
import io.github.pirut.clamorworks.core.plan.Turn;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Plans: turning, and the text format, which has to survive anything a player pastes into it. */
final class PlanChecks {
    static void turns() {
        int sx = 5, sz = 3;
        for (int code = 0; code < 8; code++) {
            Turn t = Turn.of(code);
            Check.equal(code, t.code(), "code");
            Set<Integer> seen = new HashSet<>();
            for (int x = 0; x < sx; x++) {
                for (int z = 0; z < sz; z++) {
                    int u = t.x(x, z, sx, sz), w = t.z(x, z, sx, sz);
                    Check.that(u >= 0 && w >= 0 && u < t.width(sx, sz) && w < t.depth(sx, sz), "stays in its box");
                    Check.that(seen.add(u * 100 + w), "one cell each");
                    // Turning on by a quarter is the same as turning the result
                    Turn on = t.clockwise(), quarter = new Turn(1, false), flip = new Turn(0, true);
                    int tw = t.width(sx, sz), td = t.depth(sx, sz);
                    Check.equal(quarter.x(u, w, tw, td), on.x(x, z, sx, sz), "clockwise x");
                    Check.equal(quarter.z(u, w, tw, td), on.z(x, z, sx, sz), "clockwise z");
                    Turn fx = t.flipped(true), fz = t.flipped(false);
                    Check.equal(flip.x(u, w, tw, td), fx.x(x, z, sx, sz), "flipped along x");
                    Check.equal(w, fx.z(x, z, sx, sz), "and not along z");
                    Check.equal(u, fz.x(x, z, sx, sz), "flipped along z");
                    Check.equal(td - 1 - w, fz.z(x, z, sx, sz), "and not along x");
                }
            }
            Check.equal(t, t.clockwise().counterClockwise(), "there and back");
            Check.equal(t, t.flipped(true).flipped(true), "twice flipped");
            Check.equal(t, t.flipped(false).flipped(false), "twice flipped");
        }
        // North is -z; a quarter clockwise it is east
        Turn q = new Turn(1, false);
        Check.that(q.x(1, 0, 3, 3) == 2 && q.z(1, 0, 3, 3) == 1, "north goes east");
    }

    private static PlanShape some(Random r, int size) {
        String[] states = {"minecraft:stone", "clamorworks:stone_belt[facing=east,slope=flat]", "minecraft:oak_stairs[facing=west,half=top,shape=straight,waterlogged=false]",
                "minecraft:chest[facing=north,type=single,waterlogged=false]", "clamorworks:iron_fabricator[facing=south]"};
        PlanShape.Maker m = new PlanShape.Maker();
        int side = 1 + r.nextInt(size), ox = r.nextInt(4000) - 2000, oy = r.nextInt(300) - 64, oz = r.nextInt(4000) - 2000;
        int n = 1 + r.nextInt(side * side * 2);
        for (int i = 0; i < n; i++) {
            int s = r.nextInt(states.length);
            m.put(ox + r.nextInt(side), oy + r.nextInt(Math.max(1, side / 2)), oz + r.nextInt(side), states[s], s == 4 && r.nextBoolean() ? "{recipe:\"cog\",n:" + r.nextInt(99) + "}" : null);
        }
        return m.make();
    }

    static void text() {
        Random r = new Random(11);
        for (int i = 0; i < 300; i++) {
            List<PlanText.Named> plans = new ArrayList<>();
            for (int k = r.nextInt(3); k >= 0; k--) plans.add(new PlanText.Named("Línea " + k, "clamorworks:cog", some(r, 20)));
            String text = PlanText.write(plans);
            Check.that(text.startsWith(PlanText.MARK), "says what it is");
            Check.equal(plans, good(text), "there and back");
            Check.equal(plans, good("Look at this: \n" + text.replaceAll("(.{60})", "$1\n ")), "with line breaks");
            // Same build, same text: that is how the game tells that it has a plan already
            Check.equal(text, PlanText.write(good(text)), "always the same");
        }
        PlanShape.Maker m = new PlanShape.Maker();
        for (int x = 0; x < 100; x++) for (int z = 0; z < 100; z++) m.put(x, 0, z, x % 2 == 0 ? "minecraft:stone" : "clamorworks:stone_belt[facing=east]", null);
        String wide = PlanText.write(List.of(new PlanText.Named("Floor", "minecraft:stone", m.make())));
        Check.that(wide.length() < 400, "ten thousand blocks in " + wide.length() + " letters");
        PlanShape order = good(wide).get(0).shape();
        for (int i = 1; i < order.size(); i++) Check.that(order.y(i) >= order.y(i - 1), "from the bottom up");
        int[] n = order.counts();
        Check.equal(5000, n[0], "half stone");
    }

    private static List<PlanText.Named> good(String text) {
        try {
            return PlanText.read(text);
        } catch (PlanText.Bad e) {
            throw new AssertionError("should be readable: " + e.getMessage(), e);
        }
    }

    /** Settings that go so deep that the game could not read its own file again. */
    static void deepSettings() {
        for (String s : new String[] {"", "{}", "{own:{recipe:\"cog\"}}", "{front:['[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[','{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{']}",
                "{a:\"\\\"[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[\"}", "[".repeat(32) + "]".repeat(32), "{a:[" + "[],".repeat(500) + "]}"}) {
            Check.that(!PlanText.tooDeep(s), "fine: " + s.substring(0, Math.min(20, s.length())));
        }
        for (int deep : new int[] {33, 500, 15_000}) {
            String s = "{own:{x:" + "[".repeat(deep) + "]".repeat(deep) + "}}";
            Check.that(PlanText.tooDeep(s), deep + " deep");
            PlanShape.Maker m = new PlanShape.Maker();
            m.put(0, 0, 0, "minecraft:chest", s);
            Check.that(refused(PlanText.write(List.of(new PlanText.Named("", "", m.make())))), "refused when it is " + deep + " deep");
        }
        PlanShape.Maker m = new PlanShape.Maker();
        m.put(0, 0, 0, "minecraft:chest", "{own:{x:[[[1]]]}}");
        try {
            Check.equal("{own:{x:[[[1]]]}}", PlanText.read(PlanText.write(List.of(new PlanText.Named("", "", m.make())))).get(0).shape().settings(0), "and what is honest comes through");
        } catch (PlanText.Bad e) {
            throw new AssertionError(e);
        }
    }

    static void badText() {
        Random r = new Random(12);
        String text = PlanText.write(List.of(new PlanText.Named("A", "minecraft:stone", some(r, 30))));
        int bad = 0;
        for (int i = 0; i < 3000; i++) {
            StringBuilder b = new StringBuilder(text);
            switch (r.nextInt(3)) {
                case 0 -> b.setLength(r.nextInt(text.length()));
                case 1 -> b.setCharAt(r.nextInt(text.length()), (char) (33 + r.nextInt(90)));
                default -> b.insert(r.nextInt(text.length()), (char) (33 + r.nextInt(90)));
            }
            bad += refused(b.toString()) ? 1 : 0;
        }
        Check.that(bad > 2900, "changed text is found out: " + bad);
        for (String s : new String[] {null, "", "hello", PlanText.MARK, PlanText.MARK + "AAAA", PlanText.MARK + "!!!", "x".repeat(PlanText.MAX_TEXT + 1)}) Check.that(refused(s), "not a plan: " + (s == null ? "" : s.substring(0, Math.min(9, s.length()))));
        // A small text that unpacks to a mountain
        java.util.zip.Deflater d = new java.util.zip.Deflater(9, true);
        d.setInput(new byte[60_000_000]);
        d.finish();
        byte[] buf = new byte[200_000];
        int len = d.deflate(buf);
        d.end();
        Check.that(refused(PlanText.MARK + Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOf(buf, len))), "no mountains");
        // Right checksum, nonsense inside
        for (int i = 0; i < 3000; i++) {
            byte[] raw = new byte[r.nextInt(200)];
            r.nextBytes(raw);
            if (raw.length > 2 && r.nextBoolean()) {
                raw[0] = 1;
                raw[1] = 1;
                for (int k = 2; k < raw.length; k++) raw[k] &= 7;
            }
            java.util.zip.CRC32 sum = new java.util.zip.CRC32();
            sum.update(raw);
            byte[] all = java.util.Arrays.copyOf(raw, raw.length + 4);
            for (int k = 0; k < 4; k++) all[raw.length + k] = (byte) (sum.getValue() >> 8 * k);
            d = new java.util.zip.Deflater(9, true);
            d.setInput(all);
            d.finish();
            len = d.deflate(buf);
            d.end();
            refused(PlanText.MARK + Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOf(buf, len)));
        }
    }

    /** True if it was turned down in the proper way; anything else thrown is a failure. */
    private static boolean refused(String text) {
        try {
            for (PlanText.Named p : PlanText.read(text)) {
                for (int i = 0; i < p.shape().size(); i++) {
                    Check.that(p.shape().x(i) < p.shape().sx && p.shape().y(i) < p.shape().sy && p.shape().z(i) < p.shape().sz, "in its box");
                    p.shape().palette.get(p.shape().state(i));
                }
            }
            return false;
        } catch (PlanText.Bad e) {
            return true;
        }
    }

    static void limits() {
        PlanShape.Maker m = new PlanShape.Maker();
        Check.that(m.make() == null, "nothing is no plan");
        m.put(0, 0, 0, "minecraft:stone", null);
        m.put(PlanShape.MAX_SIDE, 0, 0, "minecraft:stone", null);
        Check.that(m.make() == null, "too wide");
        m = new PlanShape.Maker();
        m.put(-5, -60, -7, "minecraft:stone", "{a:1}");
        m.put(-5, -60, -7, "minecraft:dirt", null);
        PlanShape p = m.make();
        Check.that(p.size() == 1 && p.sx == 1 && p.palette.equals(List.of("minecraft:dirt")) && p.settings(0) == null, "the last one counts");
    }

    static void tiers() {
        Check.equal("clamorworks:iron_belt", Tiers.after("clamorworks:stone_belt", Tiers.Step.UP, s -> true), "one up");
        Check.equal("clamorworks:netherite_belt", Tiers.after("clamorworks:stone_belt", Tiers.Step.TOP, s -> true), "to the top");
        Check.equal("clamorworks:stone_belt", Tiers.after("clamorworks:iron_belt", Tiers.Step.DOWN, s -> true), "one down");
        Check.that(Tiers.after("clamorworks:netherite_belt", Tiers.Step.UP, s -> true) == null, "nothing above");
        Check.that(Tiers.after("minecraft:stone", Tiers.Step.UP, s -> true) == null, "stone is stone");
        Check.equal("clamorworks:quick_arm", Tiers.after("clamorworks:burner_arm", Tiers.Step.UP, s -> !s.endsWith("swing_arm")), "over what isn't there");
        Check.equal("minecraft:blast_furnace", Tiers.after("minecraft:furnace", Tiers.Step.UP, s -> true), "furnace");
    }

    private PlanChecks() {}
}
