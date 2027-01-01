package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Floor;
import io.github.pirut.clamorworks.core.gear.Legs;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The cabin on stilts. Its place is the cabin's; it keeps itself at the right height over whatever its feet find, so little that stands
 * on the ground is ever in its way. It goes over things and under roofs, never through them. With nobody aboard it kneels, so that one can get in.
 */
public final class Walker extends Vehicle {
    /** Client only: the feet. */
    private Legs legs;
    /** Ticks since an order was given to go nowhere new: gives up after a while. */
    private int stuck;
    private double nearest;

    public Walker(EntityType<? extends Walker> type, Level level) {
        super(type, level, Rig.WALKER);
        noPhysics = true;
        setNoGravity(true);
    }

    /** Nobody aboard and nowhere to go. */
    public boolean kneels() {
        return getPassengers().isEmpty() && !ordered();
    }

    /** The floor in a column as {@link Floor} finds it. Where there is none, or nothing is known, as high as the ground is under the cabin now. */
    private double land(double x, double z, double from, int tall) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        LevelChunk chunk = level().getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(bx, 0, bz);
        double floor = chunk == null ? Double.NaN : Floor.find(y -> top(chunk, p.setY(y)), from, tall);
        return Double.isNaN(floor) ? getY() - Rig.STANDS : floor;
    }

    /** How high something fills a block that a foot can stand on, water too; -1 if nothing does. */
    private double top(LevelChunk chunk, BlockPos pos) {
        BlockState s = chunk.getBlockState(pos);
        if (s.isAir()) return -1;
        VoxelShape shape = s.getCollisionShape(level(), pos);
        return !shape.isEmpty() ? shape.max(Direction.Axis.Y) : s.getFluidState().isEmpty() ? -1 : 0.9;
    }

    /** Whether the cabin would be in something there that it isn't in now. One that is stuck already may go where it likes, to get out. */
    private boolean blocked(double x, double y, double z) {
        AABB box = getBoundingBox().deflate(0.05);
        return !level().noCollision(this, box.move(x - getX(), y - getY(), z - getZ())) && level().noCollision(this, box);
    }

    @Override
    protected void drive() {
        wish();
        if (order != null) steerItself();
        drive.tick(getYRot(), throttle, turn, false, 1, 1, running());
        setYRot(getYRot() + (float) drive.turned);
        double x = getX() + drive.moveX, z = getZ() + drive.moveZ, y = getY();
        boolean kneels = kneels();
        // What lies under the cabin where it is going, and what the feet will find
        double high = -1e9, sum = 0, wide = kneels ? 1.1 : 2.1, eye = y + 0.3;
        int tall = Mth.ceil(rig.height);
        for (int i = 0; i < 9; i++) {
            double h = land(x + (i % 3 - 1) * wide + drive.moveX * 9, z + (i / 3 - 1) * wide + drive.moveZ * 9, eye, tall);
            high = Math.max(high, h);
            sum += h;
        }
        // Right under it: close enough together that not even a single post slips between
        double close = -1e9;
        for (int i = 0; i < 16; i++) close = Math.max(close, land(x - 1.25 + (i % 4) * 2.5 / 3, z - 1.25 + (i / 4) * 2.5 / 3, eye, tall));
        high = Math.max(high, close);
        double want = kneels ? high + Rig.KNEELS : Legs.ride(high, sum / 9);
        if (close + 0.2 > y && (drive.moveX != 0 || drive.moveZ != 0)) {
            // Too low to get over it yet: climb first
            drive.bumped(0.3);
            x = getX();
            z = getZ();
        }
        double rise = want - y;
        double vy = Mth.clamp(rise * 0.12, kneels ? -0.12 : -0.18, 0.2);
        if (Math.abs(rise) < 0.01) vy = rise;
        vy = getDeltaMovement().y + Mth.clamp(vy - getDeltaMovement().y, -0.03, 0.04);
        // Over things, never into them: first as far up or down as there is room, then ahead
        if (vy != 0 && blocked(getX(), y + vy, getZ())) vy = 0;
        if ((x != getX() || z != getZ()) && blocked(x, y + vy, z)) {
            drive.bumped(0);
            x = getX();
            z = getZ();
        }
        Vec3 was = position();
        setPos(x, y + vy, z);
        setDeltaMovement(getX() - was.x, vy, getZ() - was.z);
    }

    /** Where it was sent, if it was sent. */
    private void steerItself() {
        double dx = order.getX() + 0.5 - getX(), dz = order.getZ() + 0.5 - getZ(), d = Math.hypot(dx, dz);
        if (d < nearest - 1) {
            nearest = d;
            stuck = 0;
        }
        if (d < 2.5 || ++stuck > 1200) {
            boolean there = d < 2.5;
            level().players().forEach(p -> {
                if (p.distanceToSqr(this) < 256 * 256) {
                    p.displayClientMessage(there ? Txt.of("walker.there", "The Walker has arrived") : Txt.of("walker.stuck", "The Walker can't get any farther"), true);
                }
            });
            order(null);
            return;
        }
        float off = Mth.wrapDegrees((float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90 - getYRot());
        turn = Mth.clamp(off / 20, -1, 1);
        throttle = Math.abs(off) < 50 ? Math.min(1, 0.25 + d / 12) : 0;
    }

    @Override
    public void order(BlockPos to) {
        super.order(to);
        stuck = 0;
        nearest = 1e9;
    }

    @Override
    protected void look() {
        super.look();
        if (legs == null) legs = new Legs();
        legs.tick(getX(), getY(), getZ(), getYRot(), getX() - xo, getZ() - zo, (x, z, from) -> land(x, z, from, 1));
        int i = legs.landed;
        if (i >= 0) {
            double x = legs.foot[i * 3], y = legs.foot[i * 3 + 1], z = legs.foot[i * 3 + 2];
            level().playLocalSound(x, y, z, SoundEvents.DEEPSLATE_STEP, SoundSource.NEUTRAL, 1.6f, 0.5f, false);
            level().playLocalSound(x, y, z, SoundEvents.PISTON_CONTRACT, SoundSource.NEUTRAL, 0.25f, 0.6f, false);
            for (int k = 0; k < 6; k++) level().addParticle(ParticleTypes.POOF, x + random.nextGaussian() * 0.3, y + 0.1, z + random.nextGaussian() * 0.3, 0, 0.02, 0);
        }
        if (running() && random.nextInt(4) == 0) {
            Vec3 pipe = position().add(turned(new Vec3(0.78, 2.75, 0.78)));
            level().addParticle(ParticleTypes.LARGE_SMOKE, pipe.x, pipe.y, pipe.z, 0, 0.04, 0);
        }
    }

    /** Client: the feet, or null before its first tick. */
    public Legs legs() {
        return legs;
    }

    @Override
    public float maxUpStep() {
        return 0;
    }

    /** Down to the ground beside it. */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 at = position().add(turned(new Vec3(-1.9, 0, 0)));
        return new Vec3(at.x, land(at.x, at.z, getY() + 0.3, 2), at.z);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }
}
