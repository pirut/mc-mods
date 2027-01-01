package io.github.pirut.clamorworks.core.plan;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Plans as text to copy and paste: {@code CLAM1:} and then letters, digits, - and _ (packed bytes, with a checksum at their end). Line
 * breaks and blanks in it do no harm. Text from strangers is fine: whatever is in it, reading gives plans or a {@link Bad}.
 */
public final class PlanText {
    public static final String MARK = "CLAM1:";
    /** Longest text taken, and the most it may unpack to. */
    public static final int MAX_TEXT = 1_000_000;
    private static final int MAX_BYTES = 6_000_000, MAX_STRING = 32_000, MAX_PLANS = 64, MAX_PALETTE = 4_096;
    private static final int VERSION = 1;
    /** Tags in tags in a block's settings. What is really copied has a few; the game can't read a file back that has hundreds. */
    private static final int DEEPEST = 32;

    public static final int LONGEST_NAME = 40;

    /** A plan with the name and picture (an item id) it had. Both can be shown as they are, wherever the plan came from. */
    public record Named(String name, String icon, PlanShape shape) {
        public Named {
            name = PlanText.name(name);
            icon = PlanText.icon(icon);
        }
    }

    /** A plan's name, cut to length and without anything that isn't a letter, sign or blank. */
    public static String name(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(c -> c >= ' ' && c != 0x7F && c != 0xA7).limit(LONGEST_NAME).forEach(b::appendCodePoint);
        return b.toString().strip();
    }

    /** An item id as the game writes them, "minecraft:stone" or "stone"; nothing in place of what can't be one, which the game would stumble over. */
    public static String icon(String s) {
        int colon = s.indexOf(':');
        boolean good = s.length() < 120 && colon < s.length() - 1;
        for (int i = 0; i < s.length() && good; i++) {
            char c = s.charAt(i);
            good = c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '/' && i > colon || i == colon;
        }
        return good ? s : "";
    }

    /** This isn't a plan, or not a whole one. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1;

        Bad(String why) {
            super(why, null, false, false);
        }
    }

    // ------------------------------------------------------------------ out

    public static String write(List<Named> plans) {
        return MARK + Base64.getUrlEncoder().withoutPadding().encodeToString(pack(plans));
    }

    /** The packed bytes alone: what the game keeps on disk and sends. */
    public static byte[] pack(List<Named> plans) {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        number(raw, VERSION);
        number(raw, plans.size());
        for (Named p : plans) {
            string(raw, p.name);
            string(raw, p.icon);
            shape(raw, p.shape);
        }
        CRC32 sum = new CRC32();
        sum.update(raw.toByteArray());
        for (int i = 0; i < 4; i++) raw.write((int) (sum.getValue() >> 8 * i));
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION, true);
        try {
            d.setInput(raw.toByteArray());
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!d.finished()) out.write(buf, 0, d.deflate(buf));
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    private static void shape(ByteArrayOutputStream out, PlanShape s) {
        number(out, s.sx);
        number(out, s.sy);
        number(out, s.sz);
        number(out, s.palette.size());
        for (String p : s.palette) string(out, p);
        number(out, s.size());
        // Runs of the same state side by side: cells skipped before it, state, length
        int next = 0;
        for (int i = 0; i < s.size(); ) {
            int n = 1;
            while (i + n < s.size() && s.state(i + n) == s.state(i) && s.cell(i + n) == s.cell(i) + n) n++;
            number(out, s.cell(i) - next);
            number(out, s.state(i));
            number(out, n);
            next = s.cell(i) + n;
            i += n;
        }
        number(out, s.settings().size());
        for (Map.Entry<Integer, String> e : s.settings().entrySet()) {
            number(out, e.getKey());
            string(out, e.getValue());
        }
    }

    private static void number(ByteArrayOutputStream out, int n) {
        while ((n & ~0x7F) != 0) {
            out.write(n & 0x7F | 0x80);
            n >>>= 7;
        }
        out.write(n);
    }

    private static void string(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length > MAX_STRING) b = new byte[0];
        number(out, b.length);
        out.write(b, 0, b.length);
    }

    // ------------------------------------------------------------------ in

    public static List<Named> read(String text) throws Bad {
        if (text == null || text.length() > MAX_TEXT) throw new Bad("too long");
        StringBuilder b = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) > ' ') b.append(text.charAt(i));
        int at = b.indexOf(MARK);
        if (at < 0) throw new Bad("no plan in it");
        byte[] packed;
        try {
            packed = Base64.getUrlDecoder().decode(b.substring(at + MARK.length()));
        } catch (IllegalArgumentException e) {
            throw new Bad("garbled");
        }
        return unpack(packed);
    }

    public static List<Named> unpack(byte[] packed) throws Bad {
        In in = new In(inflate(packed));
        if (in.end < 6) throw new Bad("cut off");
        CRC32 sum = new CRC32();
        sum.update(in.b, 0, in.end - 4);
        long want = 0;
        for (int i = 0; i < 4; i++) want |= (in.b[in.end - 4 + i] & 0xFFL) << 8 * i;
        if (sum.getValue() != want) throw new Bad("garbled");
        in.end -= 4;
        if (in.number() != VERSION) throw new Bad("from a newer version");
        int n = in.number();
        if (n < 1 || n > MAX_PLANS) throw new Bad("empty");
        List<Named> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Named(in.string(), in.string(), shape(in)));
        return out;
    }

    private static PlanShape shape(In in) throws Bad {
        int sx = in.number(), sy = in.number(), sz = in.number(), states = in.number();
        if (states < 1 || states > MAX_PALETTE) throw new Bad("garbled");
        List<String> palette = new ArrayList<>();
        for (int i = 0; i < states; i++) palette.add(in.string());
        int size = in.number();
        if (size < 1 || size > PlanShape.MAX_CELLS) throw new Bad("too big");
        int[] at = new int[size], what = new int[size];
        long next = 0;
        for (int i = 0; i < size; ) {
            next += in.number();
            int state = in.number(), n = in.number();
            if (n < 1 || n > size - i || next + n > Integer.MAX_VALUE) throw new Bad("garbled");
            for (int k = 0; k < n; k++, i++) {
                at[i] = (int) next++;
                what[i] = state;
            }
        }
        int set = in.number();
        if (set > PlanShape.MAX_SETTINGS) throw new Bad("too big");
        Map<Integer, String> settings = new LinkedHashMap<>();
        for (int i = 0; i < set; i++) {
            int cell = in.number();
            String s = in.string();
            if (cell >= size || tooDeep(s)) throw new Bad("garbled");
            if (!s.isEmpty()) settings.put(cell, s);
        }
        PlanShape p = PlanShape.of(sx, sy, sz, palette, at, what, settings);
        if (p == null) throw new Bad("garbled");
        return p;
    }

    /** Whether a block's settings, written as text, hold lists and tags in each other more deeply than anything honest does. Look before parsing them. */
    public static boolean tooDeep(String settings) {
        int deep = 0;
        char quote = 0;
        for (int i = 0; i < settings.length(); i++) {
            char c = settings.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{' || c == '[') {
                if (++deep > DEEPEST) return true;
            } else if (c == '}' || c == ']') {
                deep--;
            }
        }
        return false;
    }

    private static byte[] inflate(byte[] packed) throws Bad {
        Inflater f = new Inflater(true);
        try {
            f.setInput(packed);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!f.finished()) {
                int n = f.inflate(buf);
                if (n == 0 && (f.needsInput() || f.needsDictionary())) throw new Bad("cut off");
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new Bad("too big");
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new Bad("garbled");
        } finally {
            f.end();
        }
    }

    private static final class In {
        final byte[] b;
        int at, end;

        In(byte[] b) {
            this.b = b;
            end = b.length;
        }

        int number() throws Bad {
            long n = 0;
            for (int shift = 0; shift < 35; shift += 7) {
                if (at >= end) throw new Bad("cut off");
                int c = b[at++];
                n |= (long) (c & 0x7F) << shift;
                if ((c & 0x80) == 0) {
                    if (n > Integer.MAX_VALUE) break;
                    return (int) n;
                }
            }
            throw new Bad("garbled");
        }

        String string() throws Bad {
            int n = number();
            if (n > MAX_STRING || n > end - at) throw new Bad("garbled");
            String s = new String(b, at, n, StandardCharsets.UTF_8);
            at += n;
            return s;
        }
    }

    private PlanText() {}
}
