package io.github.pirut.chunks3.playtest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One launch's report (report-main.json, report-zoomcubes.json): one entry per check with its status and evidence, and
 * the timed phases. Rewritten after every change, so a crash still leaves the checks done so far. The CI supervisor
 * merges the launches into playtest-report.json.
 */
final class Report {
    static final String PASS = "pass", FAIL = "fail", INCONCLUSIVE = "inconclusive", NEEDS_EYES = "needs-eyes",
            NOT_AUTOMATED = "not-automated";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create();

    private final Path file;
    private final JsonObject root = new JsonObject();
    private final JsonObject meta = new JsonObject();
    private final Map<String, Check> checks = new LinkedHashMap<>();
    private final JsonArray stations = new JsonArray();
    private final JsonArray samples = new JsonArray();
    private final JsonArray phases = new JsonArray();

    Report(Path out, String launch) {
        this.file = out.resolve("report-" + launch + ".json");
        root.addProperty("launch", launch);
        root.addProperty("started", Instant.now().toString());
        root.add("meta", meta);
    }

    synchronized void meta(String key, Object value) {
        meta.add(key, json(value));
        save();
    }

    synchronized Check check(String id, String title) {
        return checks.computeIfAbsent(id, k -> new Check(id, title));
    }

    synchronized void station(JsonObject station) {
        stations.add(station);
        save();
    }

    synchronized void sample(JsonObject sample) {
        samples.add(sample);
    }

    synchronized void phase(JsonObject phase) {
        phases.add(phase);
        save();
    }

    synchronized void save() {
        JsonArray list = new JsonArray();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Check c : checks.values()) {
            list.add(c.json);
            counts.merge(c.json.get("status").getAsString(), 1, Integer::sum);
        }
        root.add("summary", json(counts));
        root.add("checks", list);
        root.add("stations", stations);
        root.add("samples", samples);
        root.add("phases", phases);
        root.addProperty("updated", Instant.now().toString());
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            PlaytestMod.LOG.warn("Could not write the play-test report", e);
        }
    }

    static JsonElement json(Object value) {
        if (value == null) return com.google.gson.JsonNull.INSTANCE;
        if (value instanceof JsonElement e) return e;
        if (value instanceof Boolean b) return new JsonPrimitive(b);
        if (value instanceof Number n) return new JsonPrimitive(n);
        if (value instanceof Map<?, ?> m) {
            JsonObject o = new JsonObject();
            m.forEach((k, v) -> o.add(String.valueOf(k), json(v)));
            return o;
        }
        if (value instanceof Iterable<?> it) {
            JsonArray a = new JsonArray();
            it.forEach(v -> a.add(json(v)));
            return a;
        }
        if (value instanceof double[] d) {
            JsonArray a = new JsonArray();
            for (double v : d) a.add(Math.round(v * 10000.0) / 10000.0);
            return a;
        }
        if (value instanceof float[] f) {
            JsonArray a = new JsonArray();
            for (float v : f) a.add(Math.round(v * 10000.0) / 10000.0);
            return a;
        }
        if (value instanceof int[] ints) {
            JsonArray a = new JsonArray();
            for (int v : ints) a.add(v);
            return a;
        }
        return new JsonPrimitive(String.valueOf(value));
    }

    final class Check {
        final JsonObject json = new JsonObject();
        private final JsonObject evidence = new JsonObject();
        private final JsonArray shots = new JsonArray();

        Check(String id, String title) {
            json.addProperty("id", id);
            json.addProperty("title", title);
            json.addProperty("status", INCONCLUSIVE);
            json.addProperty("summary", "not reached");
            json.add("evidence", evidence);
            json.add("screenshots", shots);
        }

        Check put(String key, Object value) {
            synchronized (Report.this) {
                evidence.add(key, json(value));
                save();
            }
            return this;
        }

        Check shot(String name) {
            synchronized (Report.this) {
                shots.add(name);
                save();
            }
            return this;
        }

        Check status(String status, String summary) {
            synchronized (Report.this) {
                json.addProperty("status", status);
                json.addProperty("summary", summary);
                save();
            }
            PlaytestMod.LOG.info("[playtest] {} {}: {} ({})", json.get("id").getAsString(), json.get("title").getAsString(), status, summary);
            return this;
        }

        Check result(boolean ok, String summary) {
            return status(ok ? PASS : FAIL, summary);
        }

        String status() {
            synchronized (Report.this) {
                return json.get("status").getAsString();
            }
        }
    }
}
