package io.github.pirut.clamorworks.skarn;

import net.minecraft.util.Mth;

/**
 * The four Skarn and their numbers. Times are in ticks and follow the art's {@code attack} and {@code death} animations:
 * {@code hitTick} is the frame on which the blow lands.
 */
public enum SkarnKind {
    //      id               wide  high  health dmg speed  hold  reach strike hit  rest death blocks shards stride cycle
    CHIPPER("skarn_chipper", 0.8f, 0.8f, 13, 2.5, 0.31, 0.05, 1.5, 18, 8, 10, 26, 5, 1, 1.25f, 0.6f),
    RAM("skarn_ram", 1.5f, 1.6f, 52, 7, 0.21, 0.75, 2.2, 26, 13, 24, 36, 26, 3, 1.04f, 1.2f),
    LOBBER("skarn_lobber", 1.2f, 1.8f, 27, 5, 0.20, 0.25, 20, 34, 19, 30, 36, 14, 3, 2f, 1.4f),
    MONOLITH("skarn_monolith", 2.6f, 4.5f, 260, 14, 0.15, 1.0, 4.2, 46, 26, 28, 52, 70, 14, 2.1f, 2.4f);

    /** Entity id, model id and name. */
    public final String id;
    public final float width, height;
    public final double health, damage, speed, hold;
    /** How close (edge to edge) it must be to strike; for the lobber, how far it throws. */
    public final double reach;
    public final int strikeTicks, hitTick, restTicks, deathTicks;
    /** What one blow does to a block; see {@link BlockWounds}. */
    public final float blockDamage;
    public final int shards;
    /** Blocks walked and seconds taken by one round of the {@code walk} animation. */
    public final float stride, cycle;

    SkarnKind(String id, float width, float height, double health, double damage, double speed, double hold, double reach,
              int strikeTicks, int hitTick, int restTicks, int deathTicks, float blockDamage, int shards, float stride, float cycle) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.health = health;
        this.damage = damage;
        this.speed = speed;
        this.hold = hold;
        this.reach = reach;
        this.strikeTicks = strikeTicks;
        this.hitTick = hitTick;
        this.restTicks = restTicks;
        this.deathTicks = deathTicks;
        this.blockDamage = blockDamage;
        this.shards = shards;
        this.stride = stride;
        this.cycle = cycle;
    }

    private static final double[] TOUGHER = {1, 1.7, 2.7, 3.9}, STRONGER = {1, 1.5, 2.1, 3};

    /** Vanilla caps health at 1024. */
    public double health(int grade) {
        return Math.min(1000, health * TOUGHER[Mth.clamp(grade, 0, 3)]);
    }

    public double damage(int grade) {
        return damage * STRONGER[Mth.clamp(grade, 0, 3)];
    }

    public float blockDamage(int grade) {
        return (float) (blockDamage * STRONGER[Mth.clamp(grade, 0, 3)]);
    }

    public double speed(int grade) {
        return speed * (1 + 0.05 * Mth.clamp(grade, 0, 3));
    }
}
