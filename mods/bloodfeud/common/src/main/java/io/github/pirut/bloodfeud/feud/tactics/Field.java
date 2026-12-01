package io.github.pirut.bloodfeud.feud.tactics;

import java.util.List;

/** What the war room knows of a battle at one moment, and what it orders. Immutable. */
public record Field(long tick, boolean night, Enemy enemy, List<Band> bands) {
    public Field {
        bands = List.copyOf(bands);
    }

    public enum Weapon { MELEE, BOW, FIRE }

    public enum Role { SHIELD, MELEE, ARCHER, SCOUT }

    public enum Plan { ASSAULT, SIEGE, AMBUSH, HARASS, RETREAT }

    public enum Act { ADVANCE, HOLD, FLANK, FIRE, SHIELD_WALL, FALL_BACK, SCOUT }

    /**
     * The player, as the bands have seen them.
     *
     * @param health    0 to 1
     * @param sheltered inside a build (walls and a roof round them)
     * @param elevated  well above the ground round them (a tower, a hill)
     */
    public record Enemy(double x, double z, double health, Weapon weapon, boolean sheltered, boolean elevated) {
    }

    /** @param morale 0 to 1 */
    public record Band(int id, double x, double z, double morale, List<Unit> units) {
        public Band {
            units = List.copyOf(units);
        }
    }

    /** @param health 0 to 1 */
    public record Unit(int id, Role role, double x, double z, double health) {
    }

    /** @param why the rule that decided it */
    public record BandPlan(int band, Plan plan, String why) {
    }

    /** @param why the rule that decided it */
    public record Order(int unit, Act act, double x, double z, String why) {
    }
}
