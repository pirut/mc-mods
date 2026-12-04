package io.github.pirut.biblestudy.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bible study books by real authors, all in the public domain, downloaded on request like the translations. Each
 * comes from a fixed commit of a public repository that holds the text, so it never changes under the player.
 */
public final class StudyPacks {
    public enum Kind { DEVOTIONAL, TOPICAL }

    public record Pack(String id, Kind kind, String name, String author, String description, String url, long size) {}

    public static final List<Pack> ALL = List.of(
            new Pack("spurgeon-morning-evening", Kind.DEVOTIONAL, "Morning and Evening", "Charles H. Spurgeon, 1865",
                    "A short reading for every morning and evening of the year, each on one verse.",
                    "https://raw.githubusercontent.com/CollierTR/morning-and-evening-json/36260a131cfbc5c9e9cab0a483c8649e972be71b/morning-and-evening.json",
                    1_569_676),
            new Pack("torrey", Kind.TOPICAL, "The New Topical Text Book", "R. A. Torrey, 1897",
                    "618 topics, from Access to God to Zeal, each laid out as points with the verses that teach them.",
                    "https://raw.githubusercontent.com/j86schroeder/topical-bible-search/7eac7ebd6ce28030090cf7279aed90068e6114f5/dist/torrey/entries.jsonl",
                    7_397_467),
            new Pack("nave", Kind.TOPICAL, "Nave's Topical Bible", "Orville J. Nave, 1896",
                    "5,320 topics: people, places, doctrines and duties, with every verse on each.",
                    "https://raw.githubusercontent.com/j86schroeder/topical-bible-search/7eac7ebd6ce28030090cf7279aed90068e6114f5/dist/nave/entries.jsonl",
                    8_818_868));

    public static Pack get(String id) {
        for (Pack p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    private final Path dir;
    private final Map<String, Library.Status> downloads = new ConcurrentHashMap<>();
    private final Map<String, Object> loaded = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Bible Study pack downloads");
        t.setDaemon(true);
        return t;
    });

    public StudyPacks(Path dir) {
        this.dir = dir;
    }

    private Path file(String id) {
        return dir.resolve(id + ".study.gz");
    }

    public boolean installed(String id) {
        return Files.isRegularFile(file(id));
    }

    public Library.Status status(String id) {
        Library.Status s = downloads.get(id);
        if (s != null && s.state() != Library.State.INSTALLED) return s;
        return installed(id) ? new Library.Status(Library.State.INSTALLED, 1, null) : Library.Status.NONE;
    }

    public void download(String id) {
        Pack p = get(id);
        if (p == null || installed(id)) return;
        Library.Status s = downloads.get(id);
        if (s != null && s.state() == Library.State.DOWNLOADING) return;
        downloads.put(id, new Library.Status(Library.State.DOWNLOADING, 0, null));
        worker.submit(() -> {
            try {
                fetch(p);
                downloads.put(id, new Library.Status(Library.State.INSTALLED, 1, null));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                downloads.put(id, new Library.Status(Library.State.FAILED, 0, msg));
            }
        });
    }

    private void fetch(Pack p) throws IOException, InterruptedException {
        Files.createDirectories(dir);
        Path raw = Files.createTempFile(dir, p.id(), ".part");
        try {
            Http.download(p.url(), raw, p.size(), f -> downloads.put(p.id(), new Library.Status(Library.State.DOWNLOADING, f * 0.9, null)));
            Path part = dir.resolve(p.id() + ".study.gz.part");
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(raw), StandardCharsets.UTF_8);
                 OutputStream out = Files.newOutputStream(part)) {
                if (p.kind() == Kind.DEVOTIONAL) {
                    Devotional d = Devotional.readSource(r);
                    d.write(out);
                    loaded.put(p.id(), d);
                } else {
                    Topical t = Topical.readSource(r);
                    t.write(out);
                    loaded.put(p.id(), t);
                }
            }
            Files.move(part, file(p.id()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(raw);
        }
    }

    public void delete(String id) throws IOException {
        Files.deleteIfExists(file(id));
        downloads.remove(id);
        loaded.remove(id);
    }

    /** The pack in memory, loading it from disk the first time. Null if it isn't installed or won't open. */
    public Object get(Pack p) {
        Object o = loaded.get(p.id());
        if (o != null) return o;
        if (!installed(p.id())) return null;
        try (InputStream in = Files.newInputStream(file(p.id()))) {
            o = p.kind() == Kind.DEVOTIONAL ? Devotional.read(in) : Topical.read(in);
        } catch (IOException e) {
            downloads.put(p.id(), new Library.Status(Library.State.FAILED, 0, e.getMessage()));
            return null;
        }
        loaded.put(p.id(), o);
        return o;
    }

    public Devotional devotional(String id) {
        Pack p = get(id);
        return p != null && p.kind() == Kind.DEVOTIONAL ? (Devotional) get(p) : null;
    }

    public Topical topical(String id) {
        Pack p = get(id);
        return p != null && p.kind() == Kind.TOPICAL ? (Topical) get(p) : null;
    }
}
