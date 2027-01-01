package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.plan.Hoard;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Shelf;
import io.github.pirut.clamorworks.core.plan.TopView;
import io.github.pirut.clamorworks.core.plan.Turn;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Plans on the map, and the library of a player's own. */
final class MapChecks {
    /** The picture of a plan from above, against looking down every column, with machines that reach over the edge. */
    static void topView() {
        Random r = new Random(11);
        for (int round = 0; round < 400; round++) {
            PlanShape.Maker m = new PlanShape.Maker();
            int sx = 1 + r.nextInt(9), sy = 1 + r.nextInt(5), sz = 1 + r.nextInt(9);
            for (int i = 1 + r.nextInt(40); i > 0; i--) m.put(r.nextInt(sx), r.nextInt(sy), r.nextInt(sz), "s" + r.nextInt(6), null);
            PlanShape s = m.make();
            // s5 can't be seen, s4 is a machine of five by five and three high, s3 one of three by three and two high
            int[] radius = new int[s.palette.size()], tall = new int[radius.length];
            for (int i = 0; i < radius.length; i++) {
                String p = s.palette.get(i);
                radius[i] = p.equals("s5") ? -1 : p.equals("s4") ? 2 : p.equals("s3") ? 1 : 0;
                tall[i] = p.equals("s4") ? 3 : p.equals("s3") ? 2 : 1;
            }
            Turn t = Turn.of(r.nextInt(8));
            TopView v = TopView.of(s, t, i -> radius[i], i -> tall[i]);
            Map<Long, int[]> top = new HashMap<>();
            for (int i = 0; i < s.size(); i++) {
                int q = radius[s.state(i)], y = s.y(i) + tall[s.state(i)] - 1;
                for (int a = -q; a <= q; a++) {
                    for (int b = -q; b <= q; b++) {
                        long k = (long) (t.x(s.x(i), s.z(i), s.sx, s.sz) + a) << 32 | t.z(s.x(i), s.z(i), s.sx, s.sz) + b & 0xFFFFFFFFL;
                        int[] had = top.get(k);
                        if (had == null || had[0] < y) top.put(k, new int[] {y, s.state(i)});
                    }
                }
            }
            int seen = 0;
            for (int z = 0; z < v.depth; z++) {
                for (int x = 0; x < v.width; x++) {
                    int[] want = top.get((long) (x + v.x0) << 32 | z + v.z0 & 0xFFFFFFFFL);
                    Check.equal(want == null ? -1 : want[0], v.height(x, z), "height");
                    Check.equal(want == null ? -1 : want[1], v.state(x, z), "state");
                    if (want != null) seen++;
                }
            }
            Check.equal(top.size(), seen, "nothing is cut off");
            Check.that(v.x0 <= 0 && v.z0 <= 0 && v.x0 + v.width >= t.width(s.sx, s.sz) && v.z0 + v.depth >= t.depth(s.sx, s.sz), "holds the plan's own box");
        }
    }

    static void shelf() {
        Shelf.Book a = new Shelf.Book("a", "Copper Smelter", "", 300, 9, 4, 9, 50), b = new Shelf.Book("b", "belt corner", "", 12, 3, 1, 3, 90), c = new Shelf.Book("c", "Small smelter", "", 300, 5, 4, 5, 10);
        List<Shelf.Book> all = List.of(a, b, c);
        Check.equal(List.of(b, a, c), Shelf.sorted(all, Shelf.Order.NAME, ""), "by name, big and small letters alike");
        Check.equal(List.of(b, a, c), Shelf.sorted(all, Shelf.Order.NEWEST, "  "), "newest");
        Check.equal(List.of(a, c, b), Shelf.sorted(all, Shelf.Order.BIGGEST, ""), "biggest, then by file");
        Check.equal(List.of(c), Shelf.sorted(all, Shelf.Order.NAME, " SMELT  small"), "every word counts, in any order");
        Check.equal(List.of(), Shelf.sorted(all, Shelf.Order.NAME, "train"), "none");
        Shelf.Order o = Shelf.Order.NAME;
        for (int i = 0; i < 3; i++) o = o.next();
        Check.equal(Shelf.Order.NAME, o, "round and round");

        Check.equal("Copper Smelter", Shelf.file("Copper Smelter", s -> false), "a plain name");
        Check.equal("plan", Shelf.file("  ", s -> false), "no name");
        Check.equal("plan", Shelf.file("???", s -> false), "only signs");
        Check.equal("_CON", Shelf.file("CON", s -> false), "a device");
        Check.equal("Schmelzh\u00fctte", Shelf.file("Schmelzh\u00fctte", s -> false), "letters of other languages");
        Set<String> there = new HashSet<>(Set.of("x", "x 2"));
        Check.equal("x 3", Shelf.file("x", there::contains), "taken twice");
        Random r = new Random(3);
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            StringBuilder n = new StringBuilder();
            for (int k = r.nextInt(70); k > 0; k--) n.append((char) (r.nextInt(8) == 0 ? r.nextInt(0x3000) : "ab/\\:.*?\"<>| -_\n\0~".charAt(r.nextInt(18))));
            String f = Shelf.file(n.toString(), made::contains);
            made.add(f);
            Check.that(!f.isEmpty() && f.length() < 60 && f.equals(f.strip()) && f.chars().noneMatch(ch -> ch < 32 || "/\\:.*?\"<>|".indexOf(ch) >= 0), "fit for a disk: " + f);
        }
        Check.equal(made.size(), new HashSet<>(made).size(), "each its own");
    }

    private MapChecks() {}

    /** What a plan from a stranger is called and shown as: only what the game can show. */
    static void named() {
        PlanShape.Maker m = new PlanShape.Maker();
        m.put(0, 0, 0, "minecraft:stone", null);
        PlanShape shape = m.make();
        for (String good : List.of("", "stone", "minecraft:stone", "some_mod.x:deep/er-thing.2", ":stone")) Check.equal(good, PlanText.icon(good), "a picture");
        for (String bad : List.of("minecraft:Iron Ingot", "Stone", "a b", "a:b:c", "minecraft:", ":", "a/b:c", "\u00e4:b", "minecraft:\n", "x".repeat(120))) {
            Check.equal("", PlanText.icon(bad), "no picture: " + bad);
        }
        Check.equal("a b", PlanText.name(" a\n \u00a7b\u007f "), "a name");
        Check.equal(PlanText.LONGEST_NAME, PlanText.name("x".repeat(500)).length(), "a long name");
        try {
            // As somebody would write it who doesn't use our own writer: that is cleaned already
            byte[] raw = odd("minecraft:Iron Ingot", "two\nlines", PlanText.pack(List.of(new PlanText.Named("", "", shape))));
            PlanText.Named n = PlanText.unpack(raw).get(0);
            Check.that(n.icon().isEmpty() && n.name().equals("twolines") && n.shape().equals(shape), "read: " + n.icon() + ", " + n.name());
        } catch (PlanText.Bad | java.util.zip.DataFormatException e) {
            throw new AssertionError("that was a plan", e);
        }
    }

    /** A packed plan without name and picture, with these put in, and the sum at its end made right. */
    private static byte[] odd(String icon, String name, byte[] packed) throws java.util.zip.DataFormatException {
        java.util.zip.Inflater f = new java.util.zip.Inflater(true);
        f.setInput(packed);
        byte[] in = new byte[10_000];
        int n = f.inflate(in);
        f.end();
        java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
        raw.write(in, 0, 2);
        for (String s : List.of(name, icon)) {
            raw.write(s.length());
            raw.writeBytes(s.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
        raw.write(in, 4, n - 8);
        java.util.zip.CRC32 sum = new java.util.zip.CRC32();
        sum.update(raw.toByteArray());
        for (int i = 0; i < 4; i++) raw.write((int) (sum.getValue() >> 8 * i));
        java.util.zip.Deflater d = new java.util.zip.Deflater(9, true);
        d.setInput(raw.toByteArray());
        d.finish();
        byte[] out = new byte[10_000];
        n = d.deflate(out);
        d.end();
        return java.util.Arrays.copyOf(out, n);
    }

    /** The store of plans against a slow one: never more than it may hold, and nobody loses anything because somebody else brings more than they have. */
    static void hoard() {
        Random r = new Random(21);
        UUID[] who = {null, new UUID(0, 1), new UUID(0, 2), new UUID(0, 3), new UUID(0, 4)};
        for (int round = 0; round < 60; round++) {
            long most = 200_000 + r.nextInt(200_000), share = 60_000 + r.nextInt(100_000);
            // Number, bytes, owner; the one used last at the end
            List<Object[]> slow = new ArrayList<>();
            Set<Long> gone = new HashSet<>();
            Hoard h = new Hoard(most, share, gone::add);
            for (int i = 0; i < 600; i++) {
                long id = r.nextInt(300);
                Object[] old = find(slow, id);
                if (r.nextInt(3) == 0) {
                    Check.that(h.get(id) == (old == null ? null : old[1]), "the same plan");
                    if (old != null) again(slow, old);
                    continue;
                }
                byte[] bytes = new byte[r.nextInt(4) == 0 ? r.nextInt(50_000) : r.nextInt(6_000)];
                UUID by = who[r.nextInt(3) == 0 ? r.nextInt(who.length) : 1];
                gone.clear();
                Check.equal(old == null, h.put(id, bytes, by), "new");
                if (old != null) {
                    again(slow, old);
                    Check.that(gone.isEmpty() && h.get(id) == old[1], "what is there stays as it is");
                    continue;
                }
                long w = Math.max(Hoard.LEAST, bytes.length);
                Set<Long> lost = new HashSet<>();
                while (by != null && sum(slow, by) > 0 && sum(slow, by) + w > share) lost.add(first(slow, by));
                while (!slow.isEmpty() && slow.stream().mapToLong(MapChecks::weight).sum() + w > most) {
                    // Whoever goes short had the most, the newcomer's new one counted in
                    long had = 0;
                    for (UUID u : who) if (sum(slow, u) > 0) had = Math.max(had, sum(slow, u) + (Objects.equals(u, by) ? w : 0));
                    long top = had;
                    Object[] next = slow.stream().filter(o -> gone.contains((Long) o[0]) && !lost.contains((Long) o[0])
                            && sum(slow, (UUID) o[2]) + (Objects.equals(o[2], by) ? w : 0) == top).findFirst().orElse(null);
                    Check.that(next != null, "somebody lost a plan who doesn't have the most");
                    lost.add(first(slow, (UUID) next[2]));
                }
                Check.equal(lost, gone, "those that had to go");
                slow.add(new Object[] {id, bytes, by});
                Check.equal(slow.size(), h.size(), "how many");
                Check.equal(slow.stream().mapToLong(MapChecks::weight).sum(), h.weight(), "how much");
                Check.that(h.weight() <= most && (by == null || sum(slow, by) <= share), "within bounds");
            }
            List<Long> order = new ArrayList<>();
            h.each((id, bytes, by) -> order.add(id));
            Check.equal(slow.stream().map(o -> (Long) o[0]).toList(), order, "the oldest first, for the save");
        }
    }

    private static long weight(Object[] plan) {
        return Math.max(Hoard.LEAST, ((byte[]) plan[1]).length);
    }

    private static long sum(List<Object[]> slow, UUID by) {
        return slow.stream().filter(o -> Objects.equals(o[2], by)).mapToLong(MapChecks::weight).sum();
    }

    private static Object[] find(List<Object[]> slow, long id) {
        for (Object[] o : slow) if ((Long) o[0] == id) return o;
        return null;
    }

    private static void again(List<Object[]> slow, Object[] plan) {
        slow.remove(plan);
        slow.add(plan);
    }

    /** Takes out somebody's first. */
    private static long first(List<Object[]> slow, UUID by) {
        for (Object[] o : slow) {
            if (!Objects.equals(o[2], by)) continue;
            slow.remove(o);
            return (Long) o[0];
        }
        throw new AssertionError("they have none");
    }
}
