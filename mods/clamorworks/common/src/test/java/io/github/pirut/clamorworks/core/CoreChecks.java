package io.github.pirut.clamorworks.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Runs every check without JUnit: java -cp ... io.github.pirut.clamorworks.core.CoreChecks */
public final class CoreChecks {
    static final Map<String, Runnable> ALL = new LinkedHashMap<>();

    static {
        ALL.put("belt throughput", BeltChecks::throughput);
        ALL.put("belt links", BeltChecks::links);
        ALL.put("belt interpolation", BeltChecks::interpolation);
        ALL.put("belt take and insert", BeltChecks::midBelt);
        ALL.put("belt side-loading", BeltChecks::sideLoad);
        ALL.put("belt dives", BeltChecks::dives);
        ALL.put("belt dividers", BeltChecks::dividers);
        ALL.put("belt loops", BeltChecks::loops);
        ALL.put("belt pinwheel", BeltChecks::pinwheel);
        ALL.put("belt fuzz", BeltChecks::fuzz);
        ALL.put("belt order and sleep", BeltChecks::orderAndSleep);
        ALL.put("belt path", BeltChecks::path);
        ALL.put("machines", DataChecks::machines);
        ALL.put("recipes", DataChecks::recipes);
        ALL.put("hand recipes", DataChecks::hand);
        ALL.put("tech tree", DataChecks::techs);
        ALL.put("costs", DataChecks::costs);
        ALL.put("research", DataChecks::research);
        ALL.put("power", NetChecks::power);
        ALL.put("fluids", NetChecks::fluids);
        ALL.put("din", NetChecks::din);
        ALL.put("waking", NetChecks::waking);
    }

    public static void main(String[] args) {
        int failed = 0;
        String only = args.length > 1 ? args[1] : "";
        for (Map.Entry<String, Runnable> e : ALL.entrySet()) {
            if (!e.getKey().contains(only)) continue;
            long before = Check.count, start = System.nanoTime();
            try {
                e.getValue().run();
                System.out.printf("ok    %-24s %,11d checks %6d ms%n", e.getKey(), Check.count - before, (System.nanoTime() - start) / 1_000_000);
            } catch (Throwable t) {
                failed++;
                System.out.println("FAIL  " + e.getKey());
                t.printStackTrace(System.out);
            }
        }
        System.out.printf("%d groups, %d failed, %,d checks%n", ALL.size(), failed, Check.count);
        if (args.length == 0 || !args[0].equals("quick")) BeltChecks.benchmark();
        if (failed > 0) System.exit(1);
    }

    private CoreChecks() {}
}
