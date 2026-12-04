package io.github.pirut.biblestudy.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Everything the player makes while reading: bookmarks, highlights, notes, plan and study progress, where they left
 * off and their reading streak. It lives in one JSON file on the player's computer, so it follows them into every
 * world and server, like a Bible app's account.
 */
public final class UserData {
    public enum Color {
        YELLOW(0x66FFE14D), GREEN(0x5579D86B), BLUE(0x5566B3FF), PINK(0x55FF7FBF), ORANGE(0x66FFA040);

        public final int argb;

        Color(int argb) {
            this.argb = argb;
        }
    }

    /** What is saved. Field names are the file's keys. */
    static final class Data {
        String translation;
        String last;
        List<String> bookmarks = new ArrayList<>();
        Map<String, Color> highlights = new LinkedHashMap<>();
        Map<String, String> notes = new LinkedHashMap<>();
        String activePlan;
        Map<String, TreeSet<Integer>> plans = new LinkedHashMap<>();
        /** Study book id to what's been read in it: devotional readings ("12-04 morning") or topic ids. */
        Map<String, TreeSet<String>> studied = new LinkedHashMap<>();
        /** "book#item" to the player's own notes on a reading or topic. */
        Map<String, String> studyNotes = new LinkedHashMap<>();
        String lastReadDay;
        int streak;
        int bestStreak;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private Data data = new Data();

    public UserData(Path file) {
        this.file = file;
    }

    public static UserData load(Path file) {
        UserData u = new UserData(file);
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Data d = GSON.fromJson(r, Data.class);
                if (d != null) u.data = d;
            } catch (Exception e) {
                // A damaged file is kept aside rather than overwritten, so nothing is lost for good.
                try {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                }
            }
        }
        u.fillDefaults();
        return u;
    }

    private void fillDefaults() {
        if (data.bookmarks == null) data.bookmarks = new ArrayList<>();
        if (data.highlights == null) data.highlights = new LinkedHashMap<>();
        data.highlights.values().removeIf(java.util.Objects::isNull);
        if (data.notes == null) data.notes = new LinkedHashMap<>();
        if (data.plans == null) data.plans = new LinkedHashMap<>();
        if (data.studied == null) data.studied = new LinkedHashMap<>();
        if (data.studyNotes == null) data.studyNotes = new LinkedHashMap<>();
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(data, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // Translation and place

    public String translation() {
        return data.translation;
    }

    public void setTranslation(String id) {
        data.translation = id;
        save();
    }

    public Ref lastRead() {
        return Ref.parse(data.last);
    }

    /** Records the chapter being read and counts today toward the streak. */
    public void read(Ref chapter, LocalDate today) {
        data.last = chapter.withoutVerse().key();
        String day = today.toString();
        if (!day.equals(data.lastReadDay)) {
            boolean yesterday = data.lastReadDay != null && today.minusDays(1).toString().equals(data.lastReadDay);
            data.streak = yesterday ? data.streak + 1 : 1;
            data.bestStreak = Math.max(data.bestStreak, data.streak);
            data.lastReadDay = day;
        }
        save();
    }

    /** Days in a row with reading, counting today or yesterday as still alive. */
    public int streak(LocalDate today) {
        if (data.lastReadDay == null) return 0;
        String d = data.lastReadDay;
        if (d.equals(today.toString()) || d.equals(today.minusDays(1).toString())) return data.streak;
        return 0;
    }

    public int bestStreak() {
        return data.bestStreak;
    }

    // Bookmarks

    public boolean bookmarked(Ref ref) {
        return data.bookmarks.contains(ref.key());
    }

    public void toggleBookmark(Ref ref) {
        if (!data.bookmarks.remove(ref.key())) data.bookmarks.add(0, ref.key());
        save();
    }

    public List<Ref> bookmarks() {
        List<Ref> out = new ArrayList<>();
        for (String k : data.bookmarks) {
            Ref r = Ref.parse(k);
            if (r != null) out.add(r);
        }
        return out;
    }

    // Highlights

    public Color highlight(Ref ref) {
        return data.highlights.get(ref.key());
    }

    public void setHighlight(Ref ref, Color color) {
        if (color == null) data.highlights.remove(ref.key());
        else data.highlights.put(ref.key(), color);
        save();
    }

    public Map<Ref, Color> highlights() {
        Map<Ref, Color> out = new LinkedHashMap<>();
        data.highlights.forEach((k, c) -> {
            Ref r = Ref.parse(k);
            if (r != null) out.put(r, c);
        });
        return out;
    }

    // Notes

    public String note(Ref ref) {
        return data.notes.get(ref.key());
    }

    public void setNote(Ref ref, String text) {
        if (text == null || text.isBlank()) data.notes.remove(ref.key());
        else data.notes.put(ref.key(), text.strip());
        save();
    }

    public Map<Ref, String> notes() {
        Map<Ref, String> out = new LinkedHashMap<>();
        data.notes.forEach((k, t) -> {
            Ref r = Ref.parse(k);
            if (r != null) out.put(r, t);
        });
        return out;
    }

    // Reading plans

    public String activePlan() {
        return data.activePlan;
    }

    public void setActivePlan(String id) {
        data.activePlan = id;
        save();
    }

    public boolean planDayDone(String plan, int day) {
        TreeSet<Integer> s = data.plans.get(plan);
        return s != null && s.contains(day);
    }

    public void setPlanDay(String plan, int day, boolean done) {
        TreeSet<Integer> s = data.plans.computeIfAbsent(plan, k -> new TreeSet<>());
        if (done) s.add(day);
        else s.remove(day);
        save();
    }

    public int planDaysDone(String plan) {
        TreeSet<Integer> s = data.plans.get(plan);
        return s == null ? 0 : s.size();
    }

    public void resetPlan(String plan) {
        data.plans.remove(plan);
        save();
    }

    // Study books

    public boolean studied(String book, String item) {
        TreeSet<String> s = data.studied.get(book);
        return s != null && s.contains(item);
    }

    public void setStudied(String book, String item, boolean done) {
        TreeSet<String> s = data.studied.computeIfAbsent(book, k -> new TreeSet<>());
        if (done) s.add(item);
        else s.remove(item);
        save();
    }

    public int studiedCount(String book) {
        TreeSet<String> s = data.studied.get(book);
        return s == null ? 0 : s.size();
    }

    public String studyNote(String book, String item) {
        return data.studyNotes.getOrDefault(book + "#" + item, "");
    }

    public void setStudyNote(String book, String item, String text) {
        String key = book + "#" + item;
        if (text == null || text.isBlank()) data.studyNotes.remove(key);
        else data.studyNotes.put(key, text.strip());
        save();
    }
}
