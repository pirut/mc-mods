package io.github.pirut.clamorworks.core.plan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** How a player's own plans are put in order, found again, and named on disk. */
public final class Shelf {
    /** One plan on it. {@code when}: milliseconds when it was put in or changed. */
    public record Book(String file, String name, String icon, int blocks, int sx, int sy, int sz, long when) {}

    public enum Order {
        NAME(Comparator.comparing((Book b) -> b.name.toLowerCase(Locale.ROOT)).thenComparing(Book::file)),
        NEWEST(Comparator.comparingLong((Book b) -> -b.when).thenComparing(Book::file)),
        BIGGEST(Comparator.comparingInt((Book b) -> -b.blocks).thenComparing(Book::file));

        private final Comparator<Book> by;

        Order(Comparator<Book> by) {
            this.by = by;
        }

        public Order next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Those with every word of {@code find} in their name, in order. */
    public static List<Book> sorted(Iterable<Book> all, Order order, String find) {
        String[] words = find.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<Book> out = new ArrayList<>();
        for (Book b : all) {
            String name = b.name.toLowerCase(Locale.ROOT);
            boolean fits = true;
            for (String w : words) fits &= name.contains(w);
            if (fits) out.add(b);
        }
        out.sort(order.by);
        return out;
    }

    private static final int LONGEST = 48;
    /** Names that mean a device to Windows, whatever comes after the point. */
    private static final Set<String> DEVICES = Set.of("con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4",
            "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    /** A file name for a plan, without its ending, that every system takes and that isn't {@code taken} yet. */
    public static String file(String name, Predicate<String> taken) {
        StringBuilder b = new StringBuilder();
        for (char c : name.strip().toCharArray()) {
            if (b.length() >= LONGEST) break;
            boolean plain = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_' || c == ' ';
            // Letters of other languages are all right on today's disks, signs and points are not
            b.append(plain || c > 127 && Character.isLetterOrDigit(c) ? c : '_');
        }
        String clean = b.toString().strip();
        if (clean.isEmpty() || clean.chars().allMatch(c -> c == '_')) clean = "plan";
        if (DEVICES.contains(clean.toLowerCase(Locale.ROOT))) clean = "_" + clean;
        String out = clean;
        for (int i = 2; taken.test(out); i++) out = clean + " " + i;
        return out;
    }

    private Shelf() {}
}
