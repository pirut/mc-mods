package io.github.pirut.survey;

import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Tells the site named by {@code findUrl} that a player logged a point: a POST of
 * {@code {"format": 1, "player": "<name>", "code": "<their code>"}}, sent in the background and never retried. The
 * code is the player's own, so the site can check it without trusting the game.
 */
public final class FindReport {
    private static HttpClient client;

    private FindReport() {
    }

    public static void send(String player, String code) {
        String url = Survey.config().findUrl;
        if (url.isEmpty() || code == null) return;
        JsonObject body = new JsonObject();
        body.addProperty("format", 1);
        body.addProperty("player", player);
        body.addProperty("code", code);
        try {
            if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "Survey-mod").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
                if (error != null) Survey.LOG.info("Couldn't report a find: {}", error.toString());
                else if (response.statusCode() >= 300) Survey.LOG.info("The find report answered {}", response.statusCode());
            });
        } catch (IllegalArgumentException e) {
            Survey.LOG.warn("findUrl is not a valid link");
        }
    }
}
