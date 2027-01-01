package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
        if (rate > 0.05f) effects(world);
    }

    /** How fast the animation runs when the machine runs at full pace. */
    private static float pace(MachineSpec spec) {
        return switch (spec) {
            case FLYWHEEL -> 3;
            case TURBINE -> 2.5f;
            case STEAM_ENGINE -> 1.2f;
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
                if (t % 46 == 0) sound(world, SoundEvents.GRINDSTONE_USE, 0.16f, 0.55f + 0.1f * r.nextFloat());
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
                if (t % 52 == 0) sound(world, arc ? SoundEvents.BLASTFURNACE_FIRE_CRACKLE : SoundEvents.FURNACE_FIRE_CRACKLE, 0.5f, 0.9f + 0.2f * r.nextFloat());
                if (arc ? t % 14 == 0 : t % 30 == 0) puff(world, arc ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SMOKE, x, y + top, z, 0.06);
            }
            case CRAFT -> {
                if (t % 48 == 0) sound(world, SoundEvents.CRAFTER_CRAFT, 0.14f, 0.7f + 0.1f * r.nextFloat());
            }
            case CHEM -> {
                if (t % 70 == 0) sound(world, SoundEvents.BREWING_STAND_BREW, 0.25f, 0.7f + 0.2f * r.nextFloat());
            }
            case REFINE -> {
                if (t % 60 == 0) sound(world, SoundEvents.LAVA_POP, 0.2f, 0.5f + 0.2f * r.nextFloat());
                if (t % 24 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.3);
            }
            case PUMP -> {
                if (t % 90 == 0) sound(world, SoundEvents.WATER_AMBIENT, 0.15f, 1.2f);
                if (t % 40 == 0) puff(world, ParticleTypes.SPLASH, x, y + 0.9, z, 0.3);
            }
            case SEEP -> {
                if (t % 60 == 0) sound(world, SoundEvents.PISTON_EXTEND, 0.1f, 0.45f);
            }
            case BOIL -> {
                if (t % 40 == 0) sound(world, SoundEvents.FIRE_AMBIENT, 0.2f, 0.8f + 0.2f * r.nextFloat());
                if (t % 18 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.5);
            }
            case ENGINE -> {
                if (t % 20 == 0) sound(world, SoundEvents.PISTON_CONTRACT, 0.05f + 0.06f * rate, 0.4f + 0.2f * rate);
                if (t % 30 == 0) puff(world, ParticleTypes.WHITE_SMOKE, x, y + top, z, 0.4);
            }
            case MAST -> {
                if (t % 60 == 0) sound(world, SoundEvents.AMETHYST_BLOCK_RESONATE, 0.35f, 0.5f);
            }
            case MOVE -> {
                if (t % 26 == 0) sound(world, SoundEvents.PISTON_CONTRACT, 0.06f, 1.4f);
            }
            case REACTOR -> {
                // A low hum that climbs with the heat
                if (t % 64 == 0) sound(world, SoundEvents.BEACON_AMBIENT, 0.6f + 1.2f * rate, 0.5f + Math.max(0, gauge));
                if (t % 9 == 0) puff(world, gauge > 0.78f ? ParticleTypes.LAVA : ParticleTypes.FLAME, x, y + top, z, 0.5);
            }
            case EXCHANGE -> {
                if (t % 50 == 0) sound(world, SoundEvents.LAVA_EXTINGUISH, 0.06f, 0.7f + 0.2f * r.nextFloat());
                if (t % 14 == 0) puff(world, ParticleTypes.CLOUD, x, y + top, z, 0.3);
            }
            case TURBINE -> {
                if (t % 56 == 0) sound(world, SoundEvents.BEACON_AMBIENT, 0.3f + 0.5f * rate, 1.4f + 0.5f * rate);
            }
            case RESEARCH -> {
                if (t % 38 == 0) sound(world, SoundEvents.BOOK_PAGE_TURN, 0.3f, 1.3f + 0.3f * r.nextFloat());
            }
            default -> {
            }
        }
    }

    private void sound(Level world, SoundEvent what, float volume, float pitch) {
        BlockPos p = m.getBlockPos();
        world.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, what, SoundSource.BLOCKS, volume * (0.4f + 0.6f * rate), pitch, false);
    }

    private static void puff(Level world, ParticleOptions what, double x, double y, double z, double spread) {
        RandomSource r = world.random;
        world.addParticle(what, x + spread * (r.nextDouble() * 2 - 1), y + 0.05, z + spread * (r.nextDouble() * 2 - 1), 0, 0.03, 0);
    }
}
