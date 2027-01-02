package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * How a machine looks and sounds on the client: the server says how fast it runs, this eases towards it, so machines
 * spin up and run down instead of stopping dead. Uses no client-only classes.
 */
public final class MachineClientState {
    /** Time starts over here, to stay precise. A whole number of every animation's length, so nothing jumps. */
    private static final float ROUND = 2520;

    private final MachineBlockEntity m;
    private float target, rate, lastRate, time, lastTime;
    private Fluid window;
    private float level, lastLevel, levelTarget;
    private int ring = -1;
    /** What a thermometer on it shows, 0..1; below 0 if it has none. */
    private float gauge = -1, gaugeTo = -1;
    private boolean started;

    MachineClientState(MachineBlockEntity m) {
        this.m = m;
        // Two machines side by side shouldn't move in step
        time = lastTime = (m.getBlockPos().hashCode() & 1023) / 97f;
    }

    void target(float rate) {
        target = rate;
        if (!started) {
            this.rate = lastRate = rate;
            started = true;
        }
    }

    void window(@Nullable Fluid fluid, float level) {
        levelTarget = fluid == null ? 0 : level;
        if (fluid != null) {
            if (window == null) this.level = lastLevel = levelTarget;
            window = fluid;
        }
    }

    void gauge(float to) {
        gaugeTo = to;
        if (gauge < 0) gauge = to;
    }

    /** 0..1, or below 0. */
    public float gauge() {
        return gauge;
    }

    /** The great bell was struck this many ticks ago. */
    void ringing(int ticks) {
        if (ring < 0 || ticks < ring - 20) ring = ticks;
    }

    void quiet() {
        ring = -1;
    }

    /** Seconds of the "work" animation, at a pace that follows the machine's. */
    public float time(float partial) {
        return Mth.lerp(partial, lastTime, time);
    }

    /** 0 at rest, 1 at full pace. */
    public float activity(float partial) {
        return Mth.lerp(partial, lastRate, rate);
    }

    /** The fluid behind the glass, or null. */
    @Nullable
    public Fluid fluid() {
        return level < 0.01f && levelTarget <= 0 ? null : window;
    }

    public float level(float partial) {
        return Mth.lerp(partial, lastLevel, level);
    }

    /** Seconds since the great bell was struck, or -1. */
    public float ring(float partial) {
        return ring < 0 ? -1 : (ring + partial) / 20;
    }

    void tick(Level world) {
        lastRate = rate;
        rate += (target - rate) * 0.07f;
        if (Math.abs(target - rate) < 0.005f) rate = target;
        lastTime = time;
        time += rate * pace(m.spec()) / 20;
        if (time > ROUND) {
            time -= ROUND;
            lastTime -= ROUND;
        }
        lastLevel = level;
        level += (levelTarget - level) * 0.1f;
        if (ring >= 0) ring++;
        gauge += (gaugeTo - gauge) * 0.1f;
        if (rate <= 0.05f) return;
        effects(world);
        if ((world.getGameTime() + m.getBlockPos().hashCode() & 7) == 0) hum(world);
    }

    /** How fast the animation runs when the machine runs at full pace. */
    private static float pace(MachineSpec spec) {
        return switch (spec) {
            case FLYWHEEL -> 3;
            case TURBINE -> 2.5f;
            case STEAM_ENGINE, LAVA_ENGINE -> 1.2f;
            // Full pace is four times what its recipes say
            case ECHO_CHAMBER -> (float) Echo.FASTEST;
            case DIN_DYNAMO -> 3;
            default -> 1;
        };
    }

    // ------------------------------------------------------------------ noise and smoke

    private void effects(Level world) {
        RandomSource r = world.random;
        BlockPos p = m.getBlockPos();
        long t = world.getGameTime() + (p.hashCode() & 255);
        double x = p.getX() + 0.5, y = p.getY(), z = p.getZ() + 0.5;
        int top = m.spec().height();
        switch (m.spec().category()) {
            case DRILL -> {
                if (t % 16 == 0) {
                    BlockState under = world.getBlockState(p.below());
                    if (!under.isAir()) {
                        double spread = m.spec().radius() + 0.4;
                        world.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, under), x + spread * (r.nextDouble() - 0.5), y + 0.1,
                                z + spread * (r.nextDouble() - 0.5), 0, 0.1, 0);
                    }
                }
                if (m.spec().fuel() && t % 30 == 0) puff(world, ParticleTypes.SMOKE, x, y + top, z, 0.05);
            }
            case SMELT -> {
                boolean arc = m.spec() == MachineSpec.ARC_KILN;
                if (arc ? t % 14 == 0 : t % 30 == 0) puff(world, arc ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SMOKE, x, y + top, z, 0.06);
            }
            case REFINE -> {
                if (t % 24 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.3);
            }
            case PUMP -> {
                if (t % 40 == 0) puff(world, ParticleTypes.SPLASH, x, y + 0.9, z, 0.3);
            }
            case BOIL -> {
                if (t % 18 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.5);
            }
            case LAVA -> {
                if (t % 12 == 0) puff(world, ParticleTypes.LAVA, x, y + top * 0.6, z, 0.6);
            }
            case DYNAMO -> {
                if (r.nextFloat() < rate * 0.3f) puff(world, ParticleTypes.ELECTRIC_SPARK, x, y + top * 0.4, z, 1.2);
            }
            case DEEP -> {
                if (t % 10 == 0) puff(world, ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y + 0.3, z, 1.5);
            }
            case ENGINE -> {
                if (t % 30 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.4);
            }
            case REACTOR -> {
                if (t % 9 == 0) puff(world, gauge > 0.78f ? ParticleTypes.LAVA : ParticleTypes.FLAME, x, y + top, z, 0.5);
            }
            case EXCHANGE -> {
                if (t % 14 == 0) puff(world, ParticleTypes.CLOUD, x, y + top, z, 0.3);
            }
            default -> {
            }
        }
    }

    /** It hums as long as it runs: slower and softer with little to do. */
    private void hum(Level world) {
        Sounds.Sound loop = Sounds.machine(m.spec());
        if (loop == null) return;
        // What runs at anything between a crawl and many times its pace is heard to do so; the others only run up and down
        float pitch = switch (m.spec().category()) {
            case ENGINE, LAVA -> 0.55f + 0.45f * rate;
            case TURBINE -> 0.5f + 0.5f * rate;
            case ECHO -> 0.7f + 0.8f * rate;
            case DYNAMO -> 0.75f + 0.55f * rate;
            case FLYWHEEL -> 0.9f + 0.2f * rate;
            case REACTOR -> 0.8f + 0.5f * Math.max(0, gauge);
            default -> 0.8f + 0.2f * Math.min(1.5f, rate);
        };
        Hum.block(world, m.getBlockPos(), loop, pitch, Math.min(1, 0.45f + 0.55f * rate));
        if (m.spec().category() == Category.REACTOR) song(world);
    }

    private boolean tuned, known;

    /** An ember reactor in tune sings, the fuller the closer it is to the middle of where it does. */
    private void song(Level world) {
        float heat = gauge * (float) Reactor.CRACK, off = Math.abs(heat - (float) (Reactor.SONG_LOW + Reactor.SONG_HIGH) / 2) / (float) (Reactor.SONG_HIGH - Reactor.SONG_LOW) * 2;
        if (!tuned && off < 0.85f && rate > 0.1f) {
            tuned = true;
            // Not when one only comes near a reactor that has long been in tune
            if (known) Sounds.REACTOR_TUNE.at(world, m.getBlockPos(), 1, 1);
        } else if (off > 1.1f) {
            tuned = false;
        }
        known = true;
        if (tuned) Hum.block(world, m.getBlockPos(), Sounds.REACTOR_SONG, 1, Math.min(1, 1.3f - 0.7f * off));
    }

    private static void puff(Level world, ParticleOptions what, double x, double y, double z, double spread) {
        RandomSource r = world.random;
        world.addParticle(what, x + spread * (r.nextDouble() * 2 - 1), y + 0.05, z + spread * (r.nextDouble() * 2 - 1), 0, 0.03, 0);
    }
}
