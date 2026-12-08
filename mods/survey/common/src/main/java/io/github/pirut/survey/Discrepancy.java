package io.github.pirut.survey;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * One point, read from {@code data/<namespace>/survey/discrepancy/<name>.json}. See the mod's README for the format.
 *
 * @param id          its number in the archive, such as {@code 001}; unique across every datapack
 * @param season      which season it belongs to (only recorded for now)
 * @param latitude    degrees, -90 to 90
 * @param longitude   degrees, -180 to 180
 * @param elevation   metres above sea level for its base, or empty to sit on the ground
 * @param kind        what it is
 * @param text        a sign's lines (up to four)
 * @param structure   a structure template, for {@link Kind#STRUCTURE}
 * @param steps       a site's build steps, for {@link Kind#SITE}
 * @param findRadius  how close, in blocks, a player must come to log it
 * @param findOffset  where, from its base, a player logs it (a site's heart may be far below its base)
 * @param anchor      another point's id: this one is built at that point's base (plus {@code anchorOffset}) once
 *                    that point is built, instead of at its own latitude and longitude
 * @param code        a fixed code for this point, used when no code key is loaded (see {@link Codes}), or null
 * @param conditions  when it shows itself and when it can be logged (see {@link Conditions})
 * @param sound       a sound it makes once it is in the world, or null (see {@link Sound})
 * @param compass     whether a Survey compass may lead players to it (see {@link Compass})
 */
public record Discrepancy(String id, int season, double latitude, double longitude, OptionalDouble elevation, Kind kind,
                          List<String> text, @Nullable ResourceLocation structure, List<Site.Step> steps, int findRadius,
                          @Nullable String code, @Nullable String anchor, BlockPos anchorOffset, BlockPos findOffset,
                          Conditions conditions, @Nullable Sound sound, boolean compass) {

    public enum Kind {
        /** A sign, a structure template, a site built in steps, or nothing at all but a {@link Sound}. */
        SIGN, STRUCTURE, SITE, SOUND;

        static Kind parse(String s) {
            return switch (s) {
                case "sign" -> SIGN;
                case "structure" -> STRUCTURE;
                case "site" -> SITE;
                case "sound" -> SOUND;
                case "terrain", "far" -> throw new IllegalArgumentException("kind \"" + s + "\" is not supported yet");
                default -> throw new IllegalArgumentException("unknown kind \"" + s + "\"");
            };
        }
    }

    public static final int DEFAULT_FIND_RADIUS = 6;

    /** Reads one entry, or throws {@link IllegalArgumentException} saying what is wrong with it. */
    public static Discrepancy parse(JsonElement element) {
        if (!element.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        JsonObject o = element.getAsJsonObject();
        String id = string(o, "id");
        if (!id.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("id must be 1-32 letters, digits, - or _");
        int season = o.has("season") ? o.get("season").getAsInt() : 0;
        String anchor = o.has("anchor") ? string(o, "anchor") : null;
        if (anchor != null && anchor.equals(id)) throw new IllegalArgumentException("a point cannot anchor to itself");
        BlockPos anchorOffset = BlockPos.ZERO;
        if (o.has("anchor_offset")) {
            JsonArray a = o.getAsJsonArray("anchor_offset");
            if (a.size() != 3) throw new IllegalArgumentException("anchor_offset must be [x, y, z]");
            anchorOffset = new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
            if (Math.abs(anchorOffset.getX()) > 1024 || Math.abs(anchorOffset.getY()) > 1024 || Math.abs(anchorOffset.getZ()) > 1024)
                throw new IllegalArgumentException("anchor_offset is too far");
        }
        BlockPos findOffset = BlockPos.ZERO;
        if (o.has("find_offset")) {
            JsonArray a = o.getAsJsonArray("find_offset");
            if (a.size() != 3) throw new IllegalArgumentException("find_offset must be [x, y, z]");
            findOffset = new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
            if (Math.abs(findOffset.getX()) > 1024 || Math.abs(findOffset.getY()) > 1024 || Math.abs(findOffset.getZ()) > 1024)
                throw new IllegalArgumentException("find_offset is too far");
        }
        // An anchored point may leave out lat and lon (the archive can show its anchor's).
        double lat = anchor != null && !o.has("lat") ? 0 : number(o, "lat"), lon = anchor != null && !o.has("lon") ? 0 : number(o, "lon");
        if (lat < -90 || lat > 90) throw new IllegalArgumentException("lat must be -90 to 90");
        if (lon < -180 || lon > 180) throw new IllegalArgumentException("lon must be -180 to 180");
        OptionalDouble elevation = o.has("elevation_m") ? OptionalDouble.of(number(o, "elevation_m")) : OptionalDouble.empty();
        Kind kind = Kind.parse(string(o, "kind"));
        JsonObject payload = o.has("payload") && o.get("payload").isJsonObject() ? o.getAsJsonObject("payload") : new JsonObject();
        List<String> text = new ArrayList<>();
        ResourceLocation structure = null;
        List<Site.Step> steps = List.of();
        switch (kind) {
            case SIGN -> {
                if (!payload.has("text") || !payload.get("text").isJsonArray()) throw new IllegalArgumentException("a sign needs payload.text, a list of lines");
                JsonArray lines = payload.getAsJsonArray("text");
                if (lines.isEmpty() || lines.size() > 4) throw new IllegalArgumentException("payload.text needs 1 to 4 lines");
                for (JsonElement line : lines) text.add(line.getAsString());
            }
            case STRUCTURE -> {
                structure = ResourceLocation.tryParse(string(payload, "structure"));
                if (structure == null) throw new IllegalArgumentException("payload.structure is not a valid id");
            }
            case SITE -> steps = Site.parse(payload);
            case SOUND -> {
            }
        }
        int radius = o.has("find_radius") ? o.get("find_radius").getAsInt() : DEFAULT_FIND_RADIUS;
        if (radius < 1 || radius > 64) throw new IllegalArgumentException("find_radius must be 1 to 64");
        String code = o.has("code") ? string(o, "code") : null;
        Conditions conditions = o.has("conditions") ? Conditions.parse(o.getAsJsonObject("conditions")) : Conditions.NONE;
        Sound sound = null;
        if (o.has("sound")) {
            if (!o.get("sound").isJsonObject()) throw new IllegalArgumentException("sound must be an object");
            sound = Sound.parse(o.getAsJsonObject("sound"));
        }
        if (kind == Kind.SOUND && sound == null) throw new IllegalArgumentException("a sound point needs \"sound\"");
        return new Discrepancy(id, season, lat, lon, elevation, kind, List.copyOf(text), structure, steps, radius, code, anchor, anchorOffset, findOffset,
                conditions, sound, !o.has("compass") || o.get("compass").getAsBoolean());
    }

    private static String string(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) throw new IllegalArgumentException("missing \"" + key + "\"");
        return o.get(key).getAsString();
    }

    private static double number(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive() || !o.get(key).getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("missing number \"" + key + "\"");
        double d = o.get(key).getAsDouble();
        if (!Double.isFinite(d)) throw new IllegalArgumentException("\"" + key + "\" is not a finite number");
        return d;
    }
}
