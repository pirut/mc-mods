package io.github.pirut.survey;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Every point the loaded datapacks define, by id. Replaced as a whole on each (re)load. */
public final class Discrepancies {
    /** The datapack folder entries are read from: {@code data/<namespace>/survey/discrepancy/*.json}. */
    public static final String FOLDER = "survey/discrepancy";

    private static volatile Map<String, Discrepancy> all = Map.of();

    private Discrepancies() {
    }

    public static Collection<Discrepancy> all() {
        return all.values();
    }

    public static Discrepancy get(String id) {
        return all.get(id);
    }

    /** Reads the files a reload found. A bad entry is skipped and logged, never fatal. */
    public static void load(Map<ResourceLocation, JsonElement> files) {
        Map<String, Discrepancy> read = new TreeMap<>();
        Map<String, ResourceLocation> from = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, JsonElement> e : files.entrySet()) {
            try {
                Discrepancy d = Discrepancy.parse(e.getValue());
                if (from.containsKey(d.id())) {
                    Survey.LOG.error("Discrepancy {} in {} has the same id as {}; skipped", d.id(), e.getKey(), from.get(d.id()));
                    continue;
                }
                from.put(d.id(), e.getKey());
                read.put(d.id(), d);
            } catch (RuntimeException ex) {
                Survey.LOG.error("Skipped {}: {}", e.getKey(), ex.getMessage());
            }
        }
        all = Collections.unmodifiableMap(read);
        Survey.LOG.info("Loaded {} discrepanc{}", read.size(), read.size() == 1 ? "y" : "ies");
    }
}
