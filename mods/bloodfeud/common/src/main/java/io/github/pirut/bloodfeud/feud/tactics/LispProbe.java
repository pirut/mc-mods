package io.github.pirut.bloodfeud.feud.tactics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Feasibility test C0.1 (DECISIONS.md D-29, D-35): loads the Kawa runtime and the classes compiled ahead of time from
 * the mod's Scheme sources, inside the mod, and checks the real doctrine against the Java reference.
 */
public final class LispProbe {
    private LispProbe() {
    }

    /** What the probe class says, how long loading it took, and whether it came from compiled classes in the mod. */
    public static String run() {
        long t0 = System.nanoTime();
        @SuppressWarnings("unchecked")
        Supplier<Object> probe = LispRuntime.call(() -> LispRuntime.make("bloodfeud.tactics.KawaProbe", Supplier.class));
        long loaded = System.nanoTime();
        String report = String.valueOf(LispRuntime.call(probe::get));
        long done = System.nanoTime();
        boolean aot = LispProbe.class.getClassLoader().getResource("bloodfeud/tactics/KawaProbe.class") != null;
        return report + String.format(Locale.ROOT, " aot=%s loadMs=%.1f callMs=%.3f", aot, (loaded - t0) / 1e6, (done - loaded) / 1e6);
    }

    /**
     * The real doctrine, from the jar: the symbolic commander gives the same plans and orders as the Java reference on a
     * small battle, and how long loading it took.
     */
    public static String doctrine() {
        long t0 = System.nanoTime();
        Commander symbolic = SymbolicCommander.load();
        long loaded = System.nanoTime();
        Commander reference = new DoctrineCommander();
        List<Field.Band> bands = new ArrayList<>();
        int id = 0;
        for (int b = 0; b < 6; b++) {
            List<Field.Unit> units = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                units.add(new Field.Unit(id++, Field.Role.values()[i % 4], b * 30 + i, b * -20 + i * 2, i % 5 == 0 ? 0.2 : 0.9));
            }
            bands.add(new Field.Band(b, b * 30, b * -20, b == 5 ? 0.2 : 0.8, units));
        }
        Field field = new Field(1, true, new Field.Enemy(40, 15, 0.9, Field.Weapon.BOW, true, false), bands);
        List<Field.BandPlan> plans = LispRuntime.call(() -> symbolic.plan(field, 7));
        boolean same = plans.equals(reference.plan(field, 7));
        int orders = 0;
        for (Field.BandPlan plan : reference.plan(field, 7)) {
            List<Field.Order> got = LispRuntime.call(() -> symbolic.lead(field, plan, 7));
            same &= got.equals(reference.lead(field, plan, 7));
            orders += got.size();
        }
        return String.format(Locale.ROOT, "doctrine same=%s plans=%d orders=%d loadMs=%.1f", same, plans.size(), orders,
                (loaded - t0) / 1e6);
    }
}
