package io.github.pirut.bloodfeud.feud.tactics;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The Java reference of the C0 war room: {@code mods/bloodfeud/TACTICS.md} written out as plain code, the baseline the
 * symbolic commander ({@code bloodfeud.tactics.doctrine}, loaded by {@link SymbolicCommander}) is measured against.
 * Stateless and so thread-safe; the only randomness is the per-unit jitter, seeded from the seed and the unit's id.
 *
 * <p>Floating-point expressions are written in the same order as the doctrine (and as the symbolic implementation), so
 * the two agree to the last bit, not just within a tolerance.
 */
public final class DoctrineCommander implements Commander {
    /** The jitter's per-unit seed mixer (TACTICS.md, "Jitter"). */
    public static final long GOLDEN = 0x9E3779B97F4A7C15L;

    // Indexed by Role.ordinal(): SHIELD, MELEE, ARCHER, SCOUT.
    private static final String[] SIEGE = {"siege-shield", "siege-melee", "siege-archer", "siege-scout"};
    private static final String[] AMBUSH = {"ambush-shield", "ambush-melee", "ambush-archer", "ambush-scout"};
    private static final String[] HARASS = {"harass-shield", "harass-melee", "harass-archer", "harass-scout"};
    private static final String[] ASSAULT = {"assault-shield", "assault-melee", "assault-archer", "assault-scout"};

    public static double weaponFactor(Field.Weapon w) {
        return switch (w) {
            case MELEE -> 1.0;
            case BOW -> 1.2;
            case FIRE -> 1.4;
        };
    }

    public static double roleWeight(Field.Role r) {
        return switch (r) {
            case SHIELD -> 1.2;
            case MELEE -> 1.0;
            case ARCHER -> 0.9;
            case SCOUT -> 0.5;
        };
    }

    /** {@code 10 × health × weaponFactor × (sheltered ? 1.5 : 1) × (elevated ? 1.3 : 1)}. */
    public static double threat(Field.Enemy e) {
        return 10.0 * e.health() * weaponFactor(e.weapon()) * (e.sheltered() ? 1.5 : 1.0) * (e.elevated() ? 1.3 : 1.0);
    }

    /** {@code morale × Σ unit.health × roleWeight}, summed in unit order. */
    public static double strength(Field.Band b) {
        double sum = 0.0;
        for (Field.Unit u : b.units()) sum += u.health() * roleWeight(u.role());
        return b.morale() * sum;
    }

    @Override
    public List<Field.BandPlan> plan(Field field, long seed) {
        Field.Enemy e = field.enemy();
        List<Field.Band> bands = field.bands();
        double threat = threat(e);
        double total = 0.0;
        for (Field.Band b : bands) total += strength(b);
        boolean outmatched = total < 0.6 * threat;
        List<Field.BandPlan> out = new ArrayList<>(bands.size());
        for (Field.Band b : bands) {
            List<Field.Unit> units = b.units();
            int n = units.size(), archers = 0;
            for (Field.Unit u : units) if (u.role() == Field.Role.ARCHER) archers++;
            double share = n == 0 ? 0.0 : (double) archers / n;
            double dist = Math.hypot(b.x() - e.x(), b.z() - e.z());
            Field.Plan p;
            String why;
            if (b.morale() < 0.25) {
                p = Field.Plan.RETREAT;
                why = "broken";
            } else if (outmatched) {
                p = Field.Plan.RETREAT;
                why = "outmatched";
            } else if (e.sheltered() && archers >= 2) {
                p = Field.Plan.SIEGE;
                why = "sheltered-foe";
            } else if (field.night() && dist > 48.0 && e.weapon() == Field.Weapon.BOW) {
                p = Field.Plan.AMBUSH;
                why = "night-ambush";
            } else if (dist > 64.0 && share >= 0.3) {
                p = Field.Plan.HARASS;
                why = "far-harass";
            } else {
                p = Field.Plan.ASSAULT;
                why = "press";
            }
            out.add(new Field.BandPlan(b.id(), p, why));
        }
        return out;
    }

    @Override
    public List<Field.Order> lead(Field field, Field.BandPlan plan, long seed) {
        Field.Band b = band(field, plan.band());
        Field.Enemy e = field.enemy();
        double cx = b.x(), cz = b.z(), ex = e.x(), ez = e.z();
        double d = Math.max(1e-9, Math.hypot(ex - cx, ez - cz));
        double ux = (ex - cx) / d, uz = (ez - cz) / d;
        double px = -uz, pz = ux;
        List<Field.Unit> units = b.units();
        int n = units.size();
        double spin = b.id() * 0.7;
        Field.Plan p = plan.plan();
        List<Field.Order> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Field.Unit u = units.get(i);
            Field.Role role = u.role();
            Field.Act act;
            String why;
            double x, z;
            double ring = -1; // radius when the point is on a ring round the enemy
            double sideS = -1, sideR = 0; // (±s, radius r) when the point is a side point
            if (p != Field.Plan.AMBUSH && u.health() < 0.25) {
                act = Field.Act.FALL_BACK;
                why = "wounded";
                x = cx - 24.0 * ux;
                z = cz - 24.0 * uz;
            } else {
                switch (p) {
                    case RETREAT -> {
                        act = Field.Act.FALL_BACK;
                        why = "retreat";
                        x = cx - 24.0 * ux;
                        z = cz - 24.0 * uz;
                    }
                    case SIEGE -> {
                        why = SIEGE[role.ordinal()];
                        switch (role) {
                            case SHIELD -> { act = Field.Act.SHIELD_WALL; ring = 12; }
                            case ARCHER -> { act = Field.Act.FIRE; ring = 20; }
                            case MELEE -> { act = Field.Act.HOLD; ring = 16; }
                            default -> { act = Field.Act.SCOUT; ring = 32; }
                        }
                        x = z = 0;
                    }
                    case AMBUSH -> {
                        why = AMBUSH[role.ordinal()];
                        if (role == Field.Role.SCOUT) {
                            act = Field.Act.SCOUT;
                            x = cx + 16.0 * ux;
                            z = cz + 16.0 * uz;
                        } else {
                            act = Field.Act.HOLD;
                            x = cx + (2 * (i % 5) - 4);
                            z = cz + ((2 * (i / 5)) % 10 - 4);
                        }
                    }
                    case HARASS -> {
                        why = HARASS[role.ordinal()];
                        if (role == Field.Role.ARCHER) {
                            act = Field.Act.FIRE;
                            ring = 24;
                        } else {
                            act = Field.Act.HOLD;
                            ring = 30;
                        }
                        x = z = 0;
                    }
                    default -> { // ASSAULT
                        why = ASSAULT[role.ordinal()];
                        switch (role) {
                            case SHIELD -> { act = Field.Act.ADVANCE; ring = 3; }
                            case MELEE -> {
                                if ((i & 1) == 1) { act = Field.Act.FLANK; sideS = 8; sideR = 4; }
                                else { act = Field.Act.ADVANCE; ring = 3; }
                            }
                            case ARCHER -> { act = Field.Act.FIRE; ring = 16; }
                            default -> { act = Field.Act.FLANK; sideS = 16; sideR = 4; }
                        }
                        x = z = 0;
                    }
                }
                if (ring >= 0) {
                    double a = 2.0 * Math.PI * i / n + spin;
                    x = ex + ring * Math.cos(a);
                    z = ez + ring * Math.sin(a);
                } else if (sideS >= 0) {
                    double side = (i & 1) == 0 ? 1.0 : -1.0;
                    x = ex - sideR * ux + side * sideS * px;
                    z = ez - sideR * uz + side * sideS * pz;
                }
            }
            Random rng = new Random(seed ^ (u.id() * GOLDEN));
            x += rng.nextDouble() * 2.0 - 1.0;
            z += rng.nextDouble() * 2.0 - 1.0;
            out.add(new Field.Order(u.id(), act, x, z, why));
        }
        return out;
    }

    static Field.Band band(Field field, int id) {
        for (Field.Band b : field.bands()) if (b.id() == id) return b;
        throw new IllegalArgumentException("no band " + id + " in the field");
    }
}
