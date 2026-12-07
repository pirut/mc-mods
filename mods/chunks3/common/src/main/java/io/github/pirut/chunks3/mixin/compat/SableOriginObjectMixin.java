package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.chunks3.compat.SableOrigin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The origin shift of {@link SableOriginMixin} for physics boxes and ropes. Sable gives them their own
 * terrain collision, so they have to live in the same shifted space as the terrain and the ships they
 * are tied to, or a rope pulls its contraption toward a point millions of blocks away.
 */
@Pseudo
@Mixin(targets = {
        "dev.ryanhcode.sable.physics.impl.rapier.box.RapierBoxHandle",
        "dev.ryanhcode.sable.physics.impl.rapier.rope.RapierRopeHandle",
}, remap = false)
abstract class SableOriginObjectMixin {
    private static final String R3D = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;";

    @WrapOperation(method = "create", require = 0, at = @At(value = "INVOKE", target = R3D + "createBox(JIDDDD[D)V"))
    private static void chunks3$createBox(long scene, int id, double hx, double hy, double hz, double mass, double[] pose, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) {
            origin.bodyAdded(id, pose[0], pose[2]);
            pose[0] -= origin.blockX();
            pose[2] -= origin.blockZ();
        }
        original.call(scene, id, hx, hy, hz, mass, pose);
    }

    @WrapOperation(method = "readPose", require = 0, at = @At(value = "INVOKE", target = R3D + "getPose(JI[D)V"))
    private void chunks3$readBox(long scene, int id, double[] pose, Operation<Void> original) {
        original.call(scene, id, pose);
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) {
            pose[0] += origin.blockX();
            pose[2] += origin.blockZ();
        }
    }

    @WrapOperation(method = "remove", require = 0, at = @At(value = "INVOKE", target = R3D + "removeBox(JI)V"))
    private void chunks3$removeBox(long scene, int id, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) origin.bodyRemoved(id);
        original.call(scene, id);
    }

    @WrapOperation(method = "create", require = 0, at = @At(value = "INVOKE", target = R3D + "createRope(JDD[DI)J"))
    private static long chunks3$createRope(long scene, double radius, double segment, double[] points, int count, Operation<Long> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null && count > 0) {
            origin.bodyAdded(points[0], points[2]);
            origin.toPhysics(points, count);
        }
        long handle = original.call(scene, radius, segment, points, count);
        if (origin != null) origin.ropeAdded(handle, radius, segment);
        return handle;
    }

    @WrapOperation(method = "readPose", require = 0, at = @At(value = "INVOKE", target = R3D + "queryRope(JJ)[D"))
    private double[] chunks3$readRope(long scene, long handle, Operation<double[]> original) {
        SableOrigin origin = SableOrigin.find(scene);
        double[] points = original.call(scene, origin == null ? handle : origin.rope(handle));
        if (origin != null && points != null) origin.fromPhysics(points);
        return points;
    }

    @WrapOperation(method = "addPoint", require = 0, at = @At(value = "INVOKE", target = R3D + "addRopePointAtStart(JJDDD)V"))
    private void chunks3$addRopePoint(long scene, long handle, double x, double y, double z, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) {
            x -= origin.blockX();
            z -= origin.blockZ();
            origin.ropeStartChanged(handle);
            handle = origin.rope(handle);
        }
        original.call(scene, handle, x, y, z);
    }

    @WrapOperation(method = "removeFirstPoint", require = 0, at = @At(value = "INVOKE", target = R3D + "removeRopePointAtStart(JJ)V"))
    private void chunks3$removeRopePoint(long scene, long handle, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) origin.ropeStartChanged(handle);
        original.call(scene, origin == null ? handle : origin.rope(handle));
    }

    @WrapOperation(method = "setFirstSegmentLength", require = 0, at = @At(value = "INVOKE", target = R3D + "setRopeFirstSegmentLength(JJD)V"))
    private void chunks3$ropeLength(long scene, long handle, double length, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) origin.ropeFirstLength(handle, length);
        original.call(scene, origin == null ? handle : origin.rope(handle), length);
    }

    @WrapOperation(method = "wakeUp", require = 0, at = @At(value = "INVOKE", target = R3D + "wakeUpRope(JJ)V"))
    private void chunks3$wakeRope(long scene, long handle, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        original.call(scene, origin == null ? handle : origin.rope(handle));
    }

    /** An attachment to no ship (id -1) is a point in the world. */
    @WrapOperation(method = "setAttachment", require = 0, at = @At(value = "INVOKE", target = R3D + "setRopeAttachment(JJIDDDZ)V"))
    private void chunks3$attachRope(long scene, long handle, int body, double x, double y, double z, boolean end, Operation<Void> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin != null) {
            origin.ropeAttached(handle, body, x, y, z, end);
            handle = origin.rope(handle);
            if (body == SableOrigin.WORLD) {
                x -= origin.blockX();
                z -= origin.blockZ();
            }
        }
        original.call(scene, handle, body, x, y, z, end);
    }

    @WrapOperation(method = "remove", require = 0, at = @At(value = "INVOKE", target = R3D + "removeRope(JJ)J"))
    private long chunks3$removeRope(long scene, long handle, Operation<Long> original) {
        SableOrigin origin = SableOrigin.find(scene);
        if (origin == null) return original.call(scene, handle);
        origin.bodyRemoved();
        long rope = origin.rope(handle);
        origin.ropeRemoved(handle);
        return original.call(scene, rope);
    }
}
