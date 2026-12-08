package io.bugcourier.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The report as JSON for a {@link Trackers#post post} tracker: the standard field report, format 1.
 *
 * <pre>
 * {"format":1, "type":"malfunction", "summary":"...", "details":"...", "source":"bugcourier",
 *  "player":"...", "mod":{"id","name","version"}, "environment":{...}, "labels":[...],
 *  "attachments":[{"name":"latest.log","text":"..."}]}
 * </pre>
 *
 * The endpoint answers {@code {"ok":true,"ref":"FR-000123"}} or {@code {"ok":false,"error":"..."}}.
 */
public final class SubmitBody {
    /** The report types the format knows; a label with one of these names sets the type. */
    public static final List<String> TYPES = List.of("observation", "malfunction", "website", "other");
    static final int SUMMARY_MAX = 200;
    static final int DETAILS_MAX = 20_000;
    /** Per file and in total. Logs keep their end, where the error usually is. */
    static final int ATTACHMENT_MAX = 200_000;
    static final int ATTACHMENTS_TOTAL = 400_000;
    private static final Pattern REF = Pattern.compile("\"ref\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern ERROR = Pattern.compile("\"error\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private SubmitBody() {
    }

    public static String json(Report report, List<String> labels, String libraryVersion) {
        StringBuilder b = new StringBuilder(8192).append('{');
        b.append("\"format\":1");
        String type = "malfunction";
        for (String l : labels) {
            String lower = l.toLowerCase(Locale.ROOT);
            if (TYPES.contains(lower)) type = lower;
        }
        field(b, "type", type);
        field(b, "summary", cut(IssueBody.title(report), SUMMARY_MAX));
        field(b, "details", cut(report.description(), DETAILS_MAX));
        field(b, "source", "bugcourier");
        if (report.player() != null && !report.player().isBlank()) field(b, "player", report.player());
        b.append(",\"mod\":{");
        b.append("\"id\":").append(quote(report.modId()));
        if (report.modName() != null) b.append(",\"name\":").append(quote(report.modName()));
        if (report.modVersion() != null) b.append(",\"version\":").append(quote(report.modVersion()));
        b.append('}');
        b.append(",\"environment\":{");
        boolean first = true;
        for (Map.Entry<String, String> e : report.environment().entrySet()) {
            if (!first) b.append(',');
            first = false;
            b.append(quote(e.getKey())).append(':').append(quote(e.getValue() == null ? "" : e.getValue()));
        }
        b.append('}');
        b.append(",\"labels\":[");
        for (int i = 0; i < labels.size(); i++) b.append(i > 0 ? "," : "").append(quote(labels.get(i)));
        b.append(']');
        b.append(",\"attachments\":[");
        int room = ATTACHMENTS_TOTAL;
        first = true;
        for (Attachment a : report.includedAttachments()) {
            if (room <= 0) break;
            String text = tail(a.text(), Math.min(ATTACHMENT_MAX, room));
            room -= text.length();
            if (!first) b.append(',');
            first = false;
            b.append("{\"name\":").append(quote(a.fileName())).append(",\"text\":").append(quote(text)).append('}');
        }
        b.append(']');
        b.append(",\"client\":").append(quote("Bug Courier " + libraryVersion));
        return b.append('}').toString();
    }

    /** The reference number in a successful answer. */
    public static Optional<String> ref(String response) {
        return find(REF, response);
    }

    /** The reason in a refused answer. */
    public static Optional<String> error(String response) {
        return find(ERROR, response);
    }

    private static Optional<String> find(Pattern p, String response) {
        if (response == null) return Optional.empty();
        Matcher m = p.matcher(response);
        return m.find() ? Optional.of(unquote(m.group(1))) : Optional.empty();
    }

    private static void field(StringBuilder b, String name, String value) {
        b.append(",\"").append(name).append("\":").append(quote(value));
    }

    static String quote(String s) {
        StringBuilder q = new StringBuilder(s.length() + 16).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> q.append("\\\"");
                case '\\' -> q.append("\\\\");
                case '\n' -> q.append("\\n");
                case '\r' -> q.append("\\r");
                case '\t' -> q.append("\\t");
                default -> {
                    if (c < 0x20) q.append(String.format("\\u%04x", (int) c));
                    else q.append(c);
                }
            }
        }
        return q.append('"').toString();
    }

    private static String unquote(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n' -> out.append('\n');
                    case 't' -> out.append('\t');
                    case 'r' -> out.append('\r');
                    case 'u' -> {
                        if (i + 4 < s.length()) {
                            out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                    }
                    default -> out.append(n);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String tail(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }
}
