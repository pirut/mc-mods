package io.github.pirut.survey;

import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;

/**
 * When a point shows itself. {@code after} (a date or instant, UTC) holds the whole point back until then: it is not
 * built or found before. {@code time} ({@code day} or {@code night}) and {@code weather} ({@code clear}, {@code rain}
 * or {@code thunder}) only gate the find: the point is there, but it is logged only then.
 */
public record Conditions(@Nullable Instant after, @Nullable String time, @Nullable String weather) {
    public static final Conditions NONE = new Conditions(null, null, null);
    private static final Set<String> KEYS = Set.of("after", "time", "weather");

    static Conditions parse(JsonObject o) {
        for (String key : o.keySet()) if (!KEYS.contains(key)) throw new IllegalArgumentException("unknown condition " + key);
        Instant after = null;
        if (o.has("after")) {
            String s = o.get("after").getAsString().trim();
            try {
                after = s.length() == 10 ? LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant() : Instant.parse(s);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("after must be a date like 2026-12-18 or an instant like 2026-12-18T17:00:00Z");
            }
        }
        String time = o.has("time") ? o.get("time").getAsString().toLowerCase(Locale.ROOT) : null;
        if (time != null && !time.equals("day") && !time.equals("night")) throw new IllegalArgumentException("time must be day or night");
        String weather = o.has("weather") ? o.get("weather").getAsString().toLowerCase(Locale.ROOT) : null;
        if (weather != null && !Set.of("clear", "rain", "thunder").contains(weather))
            throw new IllegalArgumentException("weather must be clear, rain or thunder");
        return new Conditions(after, time, weather);
    }

    /** Whether the point exists yet. */
    public boolean released(Instant now) {
        return after == null || !now.isBefore(after);
    }

    /** Whether the point can be logged right now in this level. */
    public boolean findable(ServerLevel level) {
        if (time != null && (time.equals("night") != level.isNight())) return false;
        if (weather != null) {
            boolean thunder = level.isThundering(), rain = level.isRaining();
            boolean ok = switch (weather) {
                case "thunder" -> thunder;
                case "rain" -> rain;
                default -> !rain && !thunder;
            };
            if (!ok) return false;
        }
        return true;
    }
}
