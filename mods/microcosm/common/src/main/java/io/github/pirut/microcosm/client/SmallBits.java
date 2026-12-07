package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bits of a small block flying off as it is hit and broken: the game's own block bits, 128 times smaller and slower,
 * that land on the small world's ground.
 */
public final class SmallBits {
    private SmallBits() {}

    private static final double SIZE = 1.0 / MicroSpace.SCALE;
    /** How many bits have been made, for tests. */
    public static int made;

    private static final class Bit extends TerrainParticle {
        private final MicroTerrain terrain;

        Bit(ClientLevel level, MicroTerrain terrain, double x, double y, double z, double xd, double yd, double zd, BlockState state, BlockPos tint) {
            super(level, x, y, z, xd, yd, zd, state, tint);
            this.terrain = terrain;
            this.xd *= SIZE;
            this.yd *= SIZE;
            this.zd *= SIZE;
            this.gravity *= (float) SIZE;
            this.hasPhysics = false;
            this.scale((float) (2 * SIZE));
        }

        /**
         * Scaling a particle shrinks its bounds with it; these are put back to a size that reaches past the near
         * distance the view is culled with (the usual one), nearer than which lies all a small player looks at close
         * up, or the bits are culled as out of sight. Nothing collides here: the bounds only decide what is seen.
         */
        @Override
        public net.minecraft.client.particle.Particle scale(float factor) {
            super.scale(factor);
            this.setSize(0.4F, 0.4F);
            return this;
        }

        /** Never left out as out of sight: a small player's bits are all close by, and few. */
        @Override
        public boolean shouldCull() { return false; }

        /**
         * The game's own push for a bit knocked off a face ({@code setPower}) adds a tenth of a block a tick upward,
         * which here would throw the bit thirteen small blocks a tick out of sight; this is that push at small size.
         */
        void power(float power) {
            this.xd *= power;
            this.yd = (this.yd - 0.1 * SIZE) * power + 0.1 * SIZE;
            this.zd *= power;
        }

        @Override
        public void tick() {
            double x = this.x, y = this.y, z = this.z;
            super.tick();
            if (!this.isAlive()) return;
            int scale = MicroSpace.SCALE;
            // Lands on the small ground, and lies there.
            if (InPlace.solid(level, terrain, (int) Math.floor(this.x * scale), (int) Math.floor(this.y * scale), (int) Math.floor(this.z * scale))) {
                this.setPos(x, y, z);
                this.xd *= 0.5;
                this.zd *= 0.5;
                this.yd = 0;
            }
        }
    }

    /** One bit off the face of a small block being hit. */
    public static void hit(BlockState state, int ix, int iy, int iz) {
        Minecraft mc = Minecraft.getInstance();
        MicroTerrain terrain = mc.level == null ? null : InPlace.terrain(mc.level);
        if (terrain == null || state.getRenderShape() == RenderShape.INVISIBLE) return;
        RandomSource random = mc.level.random;
        double x = (ix + 0.1 + random.nextDouble() * 0.8) * SIZE, y = (iy + 1.02) * SIZE, z = (iz + 0.1 + random.nextDouble() * 0.8) * SIZE;
        Bit bit = new Bit(mc.level, terrain, x, y, z, 0, 0, 0, state, BlockPos.containing(x, y, z));
        bit.power(0.2F);
        bit.scale(0.6F);
        mc.particleEngine.add(bit);
        made++;
    }

    /** The bits of a broken small block, as the game throws them off a broken block. */
    public static void broke(BlockState state, int ix, int iy, int iz) {
        Minecraft mc = Minecraft.getInstance();
        MicroTerrain terrain = mc.level == null ? null : InPlace.terrain(mc.level);
        if (terrain == null || state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE) return;
        BlockPos tint = BlockPos.containing(ix * SIZE, iy * SIZE, iz * SIZE);
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) for (int k = 0; k < 4; k++) {
            double dx = (i + 0.5) / 4, dy = (j + 0.5) / 4, dz = (k + 0.5) / 4;
            mc.particleEngine.add(new Bit(mc.level, terrain, (ix + dx) * SIZE, (iy + dy) * SIZE, (iz + dz) * SIZE, dx - 0.5, dy - 0.5, dz - 0.5, state, tint));
            made++;
        }
    }
}
