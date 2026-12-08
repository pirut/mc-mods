package io.github.pirut.survey;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Fetches the public list file named in the config, if any, when a world starts and then every few minutes. It sends
 * a plain GET with no cookies and nothing about the player or world. The file is
 * {@code {"format": 1, "discrepancies": [<points>]}}; anything else is ignored and the last good list is kept.
 */
public final class RemoteList {
    private static final int MAX_BYTES = 1 << 20;
    private static HttpClient client;
    private static long nextTick;
    private static boolean busy;

    private RemoteList() {
    }

    public static void reset() {
        nextTick = 0;
    }

    public static void tick(MinecraftServer server) {
        URI uri = Survey.config().remoteUri();
        if (uri == null || busy || server.getTickCount() < nextTick) return;
        nextTick = server.getTickCount() + Survey.config().remoteListMinutes * 60L * 20L;
        busy = true;
        if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Survey-mod").header("Accept", "application/json").GET().build();
        client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).whenComplete((response, error) -> {
            List<JsonElement> entries = null;
            if (error != null) {
                Survey.LOG.info("Couldn't fetch the remote list: {}", error.toString());
            } else if (response.statusCode() != 200) {
                Survey.LOG.info("The remote list answered {}", response.statusCode());
            } else if (response.body().length > MAX_BYTES) {
                Survey.LOG.warn("The remote list is over {} bytes; ignored", MAX_BYTES);
            } else {
                entries = parse(new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
            }
            List<JsonElement> found = entries;
            server.execute(() -> {
                busy = false;
                if (found != null) {
                    Discrepancies.loadRemote(found);
                    Placer.reset();
                }
            });
        });
    }

    /** The points in a list file, or null if it is not a format 1 list. */
    static List<JsonElement> parse(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            if (!o.has("format") || o.get("format").getAsInt() != 1) {
                Survey.LOG.warn("The remote list is not format 1; ignored");
                return null;
            }
            List<JsonElement> out = new ArrayList<>();
            if (o.has("discrepancies")) o.getAsJsonArray("discrepancies").forEach(out::add);
            return out;
        } catch (RuntimeException e) {
            Survey.LOG.warn("The remote list is not valid JSON: {}", e.getMessage());
            return null;
        }
    }
}
