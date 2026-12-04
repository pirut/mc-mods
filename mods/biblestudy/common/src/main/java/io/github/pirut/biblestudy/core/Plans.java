package io.github.pirut.biblestudy.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Reading plans: a run of chapters split into days. Each plan is built from the 66-book chapter counts, so the days
 * are the same in every translation.
 */
public final class Plans {
    public record Plan(String id, String name, String description, List<List<Passage>> days) {
        public int length() {
            return days.size();
        }

        /** "Genesis 1-3" style summary of a day. */
        public String summary(int day) {
            List<Passage> ps = days.get(day);
            List<String> parts = new ArrayList<>();
            int i = 0;
            while (i < ps.size()) {
                Passage first = ps.get(i);
                if (!first.wholeChapter()) {
                    parts.add(first.display());
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 < ps.size() && ps.get(j + 1).wholeChapter() && ps.get(j + 1).book().equals(first.book())
                        && ps.get(j + 1).chapter() == ps.get(j).chapter() + 1) j++;
                String name = Books.display(first.book());
                parts.add(j == i ? name + " " + first.chapter() : name + " " + first.chapter() + "-" + ps.get(j).chapter());
                i = j + 1;
            }
            return String.join(", ", parts);
        }
    }

    public static final List<Plan> ALL = List.of(
            split("john21", "The Gospel of John", "Meet Jesus through John's Gospel, one chapter a day.", chapters("John"), 21),
            split("mark16", "Mark in 16 Days", "The shortest Gospel, a chapter a day.", chapters("Mark"), 16),
            split("proverbs31", "Proverbs in a Month", "A chapter of wisdom for each day of the month.", chapters("Proverbs"), 31),
            split("psalms30", "Psalms in 30 Days", "Pray through all 150 psalms, five a day.", chapters("Psalms"), 30),
            split("gospels40", "The Four Gospels in 40 Days", "Matthew, Mark, Luke and John: the life of Jesus.",
                    chapters("Matthew", "Mark", "Luke", "John"), 40),
            split("nt90", "New Testament in 90 Days", "All 260 chapters of the New Testament in three months.",
                    range(Books.OLD_TESTAMENT, Books.KEYS.size()), 90),
            split("bible365", "The Bible in a Year", "Genesis to Revelation, three or four chapters a day.",
                    range(0, Books.KEYS.size()), 365));

    public static Plan get(String id) {
        for (Plan p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    private static List<Passage> chapters(String... books) {
        List<Passage> out = new ArrayList<>();
        for (String b : books) for (int c = 1; c <= Books.chapters(b); c++) out.add(Passage.chapter(b, c));
        return out;
    }

    private static List<Passage> range(int fromBook, int toBook) {
        return chapters(Books.KEYS.subList(fromBook, toBook).toArray(String[]::new));
    }

    /** Splits the chapters into days as evenly as possible, earlier days taking the extra chapter. */
    static Plan split(String id, String name, String description, List<Passage> chapters, int days) {
        List<List<Passage>> out = new ArrayList<>();
        int n = chapters.size();
        int start = 0;
        for (int d = 0; d < days; d++) {
            int end = (int) Math.round((double) n * (d + 1) / days);
            out.add(List.copyOf(chapters.subList(start, end)));
            start = end;
        }
        return new Plan(id, name, description, List.copyOf(out));
    }

    private Plans() {}
}
