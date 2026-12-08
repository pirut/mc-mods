package io.bugcourier.client;

import io.bugcourier.BugCourier;
import io.bugcourier.core.SubmitBody;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Posts a report to a {@code post:} tracker off the render thread. */
final class Submitter {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private Submitter() {
    }

    /** Finishes with the reference number, or fails with a message for the player. */
    static CompletableFuture<String> submit(URI endpoint, String json) {
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("User-Agent", "BugCourier/" + Sender.libraryVersion())
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            String body = response.body();
            if (response.statusCode() / 100 == 2) {
                return SubmitBody.ref(body).orElse("");
            }
            String reason = SubmitBody.error(body).orElse("HTTP " + response.statusCode());
            BugCourier.LOG.warn("{} refused the report: {} {}", endpoint.getHost(), response.statusCode(), reason);
            throw new SubmitException(reason);
        });
    }

    static final class SubmitException extends RuntimeException {
        SubmitException(String message) {
            super(message, null, false, false);
        }
    }
}
