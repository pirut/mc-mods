package io.github.pirut.clamorworks.skarn;

import net.minecraft.util.Mth;

/**
 * The Skarn and their numbers. Times are in ticks and follow the art's {@code attack} and {@code death} animations:
 * {@code hitTick} is the frame on which the blow lands. They are made for crowds: one chipper is a nuisance, forty are a flood.
 * The first four march ({@link #MARCHERS}); the spire stands at its nest, and of the last there is hardly ever one.
 */
public enum SkarnKind {
    //      id               wide  high  health dmg  speed  step  hold  reach strike hit rest death blocks shards stride cycle
    CHIPPER("skarn_chipper", 0.8f, 0.8f, 6, 1.4, 0.235f, 1.05f, 0.1, 0.9, 18, 8, 8, 26, 1.1f, 1, 1.25f, 0.6f),
    RAM("skarn_ram", 1.5f, 1.6f, 44, 6, 0.17f, 1.05f, 0.75, 1.5, 26, 13, 20, 36, 14, 3, 1.04f, 1.2f),
    LOBBER("skarn_lobber", 1.2f, 1.8f, 22, 4.5, 0.15f, 1.05f, 0.25, 20, 34, 19, 34, 36, 8, 3, 2f, 1.4f),
    MONOLITH("skarn_monolith", 2.6f, 4.5f, 300, 14, 0.115f, 2.1f, 1.0, 2.6, 46, 26, 28, 52, 40, 14, 2.1f, 2.4f),
    SPIRE("spire", 1.6f, 3.5f, 300, 7, 0, 0, 1.0, 24, 40, 24, 16, 48, 26, 9, 1, 1),
    /** The giant of the Nether. It has numbers of its own: see {@link io.github.pirut.clamorworks.choir.Colossus}. */
    COLOSSUS("colossus", 4.8f, 11.5f, 1000, 1, 0, 0, 1.0, 0, 80, 40, 20, 140, 40, 0, 6f, 3.2f);

    /** Those that can be in an attack: the first so many. */
    public static final int MARCHERS = 4;

    /** Entity id, model id and name. */
    public final String id;
    public final float width, height;
    public final double health, damage, hold;
    /** Blocks a tick at a march, and how high it steps. */
    public final float speed, step;
    /** How close (edge to edge) it must be to strike; for the lobber, how far it throws. */
    public final double reach;
    public final int strikeTicks, hitTick, restTicks, deathTicks;
    /** What one blow does to a block; see {@link Solid#toughness}. */
    public final float blockDamage;
    public final int shards;
    /** Blocks walked and seconds taken by one round of the {@code walk} animation. */
    public final float stride, cycle;

    SkarnKind(String id, float width, float height, double health, double damage, float speed, float step, double hold, double reach,
              int strikeTicks, int hitTick, int restTicks, int deathTicks, float blockDamage, int shards, float stride, float cycle) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.health = health;
        this.damage = damage;
        this.speed = speed;
        this.step = step;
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

    public float speed(int grade) {
        return speed * (1 + 0.05f * Mth.clamp(grade, 0, 3));
    }

    /** Who gives way to whom in a crowd. */
    float weight() {
        return width * width * height;
    }
}
