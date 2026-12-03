package io.github.pirut.biblestudy.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The translations on this computer: downloads them on request, keeps each as a small gzip file in its folder, and
 * loads one into memory at a time. Everything slow happens on a background thread; screens poll {@link #status}.
 */
public final class Library {
    public enum State { NOT_INSTALLED, DOWNLOADING, INSTALLED, FAILED }

    public record Status(State state, double progress, String error) {
        static final Status NONE = new Status(State.NOT_INSTALLED, 0, null);
    }

    private final Path dir;
    private final Catalog catalog;
    private final Map<String, Status> downloads = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Bible Study downloads");
        t.setDaemon(true);
        return t;
    });
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();
    private volatile Bible loaded;

    public Library(Path dir, Catalog catalog) {
        this.dir = dir;
        this.catalog = catalog;
    }

    public Catalog catalog() {
        return catalog;
    }

    private Path file(String id) {
        return dir.resolve(id + ".bible.gz");
    }

    public boolean installed(String id) {
        return Files.isRegularFile(file(id));
    }

    public Status status(String id) {
        Status s = downloads.get(id);
        if (s != null && s.state != State.INSTALLED) return s;
        return installed(id) ? new Status(State.INSTALLED, 1, null) : Status.NONE;
    }

    /** Starts a download unless one is running or the translation is here already. */
    public void download(String id) {
        Catalog.Translation t = catalog.get(id);
        if (t == null || installed(id)) return;
        Status s = downloads.get(id);
        if (s != null && s.state == State.DOWNLOADING) return;
        downloads.put(id, new Status(State.DOWNLOADING, 0, null));
        worker.submit(() -> {
            try {
                fetch(t);
                downloads.put(id, new Status(State.INSTALLED, 1, null));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                downloads.put(id, new Status(State.FAILED, 0, msg));
            }
        });
    }

    private void fetch(Catalog.Translation t) throws IOException, InterruptedException {
        Files.createDirectories(dir);
        Path raw = Files.createTempFile(dir, t.id(), ".json.part");
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(t.url())).timeout(Duration.ofMinutes(5))
                    .header("User-Agent", "BibleStudy-Minecraft-mod").GET().build();
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                res.body().close();
                throw new IOException("the server answered " + res.statusCode());
            }
            long total = res.headers().firstValueAsLong("Content-Length").orElse(-1);
            try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(raw)) {
                byte[] buf = new byte[64 * 1024];
                long got = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    // The files are about 8 MB; without a length, guess so the bar still moves.
                    double p = total > 0 ? (double) got / total : Math.min(0.95, got / 9_000_000.0);
                    downloads.put(t.id(), new Status(State.DOWNLOADING, p * 0.9, null));
                }
            }
            Bible bible;
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(raw), StandardCharsets.UTF_8)) {
                bible = BibleFiles.readSourceJson(t.id(), r);
            }
            Path part = dir.resolve(t.id() + ".bible.gz.part");
            try (OutputStream out = Files.newOutputStream(part)) {
                BibleFiles.write(bible, out);
            }
            Files.move(part, file(t.id()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(raw);
        }
    }

    public void delete(String id) throws IOException {
        Files.deleteIfExists(file(id));
        downloads.remove(id);
        if (loaded != null && loaded.id().equals(id)) loaded = null;
    }

    /** The translation in memory, loading it from disk if it's another one. Null if it isn't installed. */
    public Bible get(String id) {
        Bible b = loaded;
        if (b != null && b.id().equals(id)) return b;
        if (!installed(id)) return null;
        try (InputStream in = Files.newInputStream(file(id))) {
            b = BibleFiles.read(id, in);
        } catch (IOException e) {
            downloads.put(id, new Status(State.FAILED, 0, e.getMessage()));
            return null;
        }
        loaded = b;
        return b;
    }

    /** Loads a translation on the background thread, so opening a screen never waits on the disk. */
    public CompletableFuture<Bible> load(String id) {
        Bible b = loaded;
        if (b != null && b.id().equals(id)) return CompletableFuture.completedFuture(b);
        return CompletableFuture.supplyAsync(() -> get(id), worker);
    }

    /** The first installed translation in catalog order, or null. */
    public String anyInstalled() {
        for (Catalog.Translation t : catalog.all()) if (installed(t.id())) return t.id();
        return null;
    }
}
