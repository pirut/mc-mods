package io.github.pirut.biblestudy.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.DoubleConsumer;

/** Downloads a file with progress. Shared by the translations and the study packs. */
final class Http {
    private static final HttpClient CLIENT = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();

    /** Saves the URL to {@code to}; progress goes from 0 to 1 (guessed from {@code sizeGuess} without a length). */
    static void download(String url, Path to, long sizeGuess, DoubleConsumer progress) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5))
                .header("User-Agent", "BibleStudy-Minecraft-mod").GET().build();
        HttpResponse<InputStream> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) {
            res.body().close();
            throw new IOException("the server answered " + res.statusCode());
        }
        long total = res.headers().firstValueAsLong("Content-Length").orElse(-1);
        try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            long got = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                got += n;
                progress.accept(total > 0 ? (double) got / total : Math.min(0.95, (double) got / sizeGuess));
            }
        }
    }

    private Http() {}
}
