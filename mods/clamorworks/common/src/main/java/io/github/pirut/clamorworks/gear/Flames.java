package io.github.pirut.clamorworks.gear;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** What a jet of burning oil looks like: particles, made on the client. */
public final class Flames {
    /** One tick of it: {@code n} flames that fly out along the cone and go out near its end. */
    public static void jet(Level level, Vec3 mouth, Vec3 dir, double range, double half, int n) {
        if (!level.isClientSide()) return;
        RandomSource random = level.random;
        double wide = Math.tan(Math.toRadians(half)) * 0.8;
        for (int i = 0; i < n; i++) {
            // A flame particle slows by a twenty-fifth each tick and lives about a second: this gets it to the end of the cone
            double speed = range * (0.035 + 0.03 * random.nextDouble());
            double x = dir.x + (random.nextDouble() - 0.5) * 2 * wide, y = dir.y + (random.nextDouble() - 0.5) * wide, z = dir.z + (random.nextDouble() - 0.5) * 2 * wide;
            Vec3 at = mouth.add(dir.scale(random.nextDouble() * 0.8));
            level.addParticle(i % 4 == 3 ? ParticleTypes.SMALL_FLAME : ParticleTypes.FLAME, at.x, at.y, at.z, x * speed, y * speed, z * speed);
        }
        if (random.nextInt(3) == 0) {
            Vec3 at = mouth.add(dir.scale(range * (0.5 + 0.4 * random.nextDouble())));
            level.addParticle(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.3, at.z, dir.x * 0.05, 0.06, dir.z * 0.05);
        }
        if (random.nextInt(4) == 0) level.addParticle(ParticleTypes.LAVA, mouth.x + dir.x * range * 0.6, mouth.y, mouth.z + dir.z * range * 0.6, 0, 0, 0);
    }

    private Flames() {}
}
