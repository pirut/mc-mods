package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.MicroSpace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * What being small feels like, beyond what is seen: motes of dust hang in the air, each as big as a fist, and the
 * step of a giant is a thud that is felt in the ground. Client only, and only in the micro-world.
 */
public final class Ambience {
    private Ambience() {}

    /** How far away, in micro blocks, a giant's step is still felt. */
    private static final double FELT = 1100;
    /** How hard the ground is shaking, 0 to 1; it dies away in about a second. */
    private static float shake, oldShake;
    private static int ticks;

    /** Run once a client tick. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        oldShake = shake;
        shake *= 0.86F;
        if (shake < 0.002F) shake = 0;
        ticks++;
        if (player == null || mc.level == null || mc.isPaused() || !MicroSpace.inZone(player.getX())) {
            shake = oldShake = 0;
            return;
        }
        RandomSource random = player.getRandom();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 2; i++) {
            double x = player.getX() + (random.nextDouble() - 0.5) * 28, y = player.getY() + random.nextDouble() * 12 - 2,
                    z = player.getZ() + (random.nextDouble() - 0.5) * 28;
            if (mc.level.getBlockState(at.set(x, y, z)).isAir()) mc.level.addParticle(ParticleTypes.WHITE_ASH, x, y, z, 0, 0, 0);
        }
    }

    /** A giant set a foot down at this spot of the micro-world. */
    static void step(double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        Vec3 to = new Vec3(x - player.getX(), y - player.getY(), z - player.getZ());
        double far = to.length();
        if (far >= FELT) return;
        float near = (float) (1 - far / FELT);
        // Heard from where the giant is, but from close by: the game's sounds do not carry a thousand blocks.
        Vec3 from = far < 6 ? to : to.scale(6 / far);
        mc.level.playLocalSound(player.getX() + from.x, player.getEyeY() + from.y, player.getZ() + from.z, SoundEvents.RAVAGER_STEP,
                SoundSource.NEUTRAL, 0.25F + near * 1.25F, 0.5F, false);
        shake = Math.max(shake, near * near * 0.8F);
    }

    /** How far the camera is off its place this frame, in blocks. */
    public static Vec3 sway(float partialTick) {
        float now = oldShake + (shake - oldShake) * partialTick;
        if (now <= 0) return Vec3.ZERO;
        double time = ticks + partialTick;
        return new Vec3(Math.sin(time * 2.9) * 0.04 * now, Math.sin(time * 3.7) * 0.11 * now, Math.cos(time * 2.3) * 0.04 * now);
    }
}
