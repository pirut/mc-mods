package io.github.pirut.bloodfeud.feud.tactics;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Seeded synthetic battles for the C0 war room: L bands, U units split as evenly as possible, every band within 200
 * blocks of the enemy (160 at the start, so a moved enemy stays within 200), roles about 25 % shield / 35 % melee /
 * 30 % archer / 10 % scout, and morale, health, weapon, shelter, height and night varied so that every rule of
 * TACTICS.md fires on some fields.
 */
public final class TacticsFields {
    private TacticsFields() {
    }

    private static final Field.Weapon[] WEAPONS = Field.Weapon.values();

    /** A field of {@code bands} bands and {@code units} units in total, all drawn from {@code seed}. */
    public static Field field(long seed, int bands, int units) {
        Random r = new Random(seed);
        Field.Enemy enemy = new Field.Enemy(
                r.nextDouble() * 400 - 200,
                r.nextDouble() * 400 - 200,
                0.05 + 0.95 * r.nextDouble(),
                WEAPONS[r.nextInt(WEAPONS.length)],
                r.nextDouble() < 0.35,
                r.nextDouble() < 0.3);
        boolean night = r.nextDouble() < 0.4;
        List<Field.Band> list = new ArrayList<>(bands);
        int unitId = 1000 + r.nextInt(1000);
        for (int b = 0; b < bands; b++) {
            int n = units / bands + (b < units % bands ? 1 : 0);
            double ang = r.nextDouble() * Math.PI * 2, d = r.nextDouble() * 160;
            double bx = enemy.x() + Math.cos(ang) * d, bz = enemy.z() + Math.sin(ang) * d;
            double morale = 0.1 + 0.9 * r.nextDouble(); // about 1 band in 6 is broken (< 0.25)
            List<Field.Unit> us = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                double roll = r.nextDouble();
                Field.Role role = roll < 0.25 ? Field.Role.SHIELD
                        : roll < 0.60 ? Field.Role.MELEE
                        : roll < 0.90 ? Field.Role.ARCHER
                        : Field.Role.SCOUT;
                double h = r.nextDouble();
                double health = 1 - 0.95 * h * h; // about 1 unit in 9 is wounded (< 0.25)
                us.add(new Field.Unit(unitId, role, bx + r.nextDouble() * 16 - 8, bz + r.nextDouble() * 16 - 8, health));
                unitId += 1 + r.nextInt(3);
            }
            list.add(new Field.Band(b * 3 + 1, bx, bz, morale, us));
        }
        return new Field(seed & 0xFFFFFF, night, enemy, list);
    }

    /**
     * A field of a random size, from a single unit up to a few hundred, small ones often enough that the enemy
     * outmatches the whole war band now and then (and with fewer units than bands now and then, so some bands are
     * empty).
     */
    public static Field random(long seed) {
        Random r = new Random(seed ^ 0x5DEECE66DL);
        int bands = 1 + r.nextInt(r.nextBoolean() ? 4 : 16);
        int units = r.nextInt(10) == 0 ? r.nextInt(bands + 1) : bands + r.nextInt(bands * 12);
        return field(r.nextLong(), bands, units);
    }

    /**
     * The same bands with the enemy moved for round {@code round}: it walks a circle of radius 20 through where it
     * started (never more than 40 blocks from it), once every 160 rounds, so plans change (distance rules) from round
     * to round. A new Field each round, as in the game.
     */
    public static Field moved(Field base, int round) {
        Field.Enemy e = base.enemy();
        double a = round * (2 * Math.PI / 160);
        Field.Enemy moved = new Field.Enemy(e.x() + 20 * Math.cos(a) - 20, e.z() + 20 * Math.sin(a), e.health(),
                e.weapon(), e.sheltered(), e.elevated());
        return new Field(base.tick() + round, base.night(), moved, base.bands());
    }
}
