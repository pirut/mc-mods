package io.github.pirut.clamorworks.core.settings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The settings files: what players have written in them stays as it is, but for the values themselves. */
public final class SettingsText {
    private static final Pattern LINE = Pattern.compile("^(\\s*)([A-Za-z0-9_]+)(\\s*[=:]\\s*)(.*)$");

    /**
     * The text of a file with these settings in it as they are now. Lines that are there keep their place, and everything else is left alone;
     * what is missing comes at the end, each with its comment.
     *
     * @param text the file as it is, or "" for a new one
     * @param top the first line of a new file
     */
    public static String with(String text, String top, Collection<Setting> settings) {
        List<String> lines = new ArrayList<>(text.isBlank() ? List.of("# " + top) : List.of(text.stripTrailing().split("\\R", -1)));
        Set<String> there = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = LINE.matcher(lines.get(i));
            if (!m.matches()) continue;
            for (Setting s : settings) {
                if (!s.id.equals(m.group(2))) continue;
                there.add(s.id);
                // One that means the same may stay as it was written
                if (!s.value().equals(s.read(m.group(4)))) lines.set(i, m.group(1) + s.id + m.group(3) + s.value());
            }
        }
        for (Setting s : settings) {
            if (there.contains(s.id)) continue;
            lines.add("");
            for (String c : s.comment()) lines.add("# " + c);
            lines.add(s.id + "=" + s.value());
        }
        return String.join("\n", lines) + "\n";
    }

    private SettingsText() {}
}
