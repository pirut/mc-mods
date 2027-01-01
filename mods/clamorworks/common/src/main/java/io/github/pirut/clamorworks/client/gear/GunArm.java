package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.gear.GunItem;
import io.github.pirut.clamorworks.gear.Skyship;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

/** How others see somebody hold a gun. The game lets the arm hang, and bends it back when they crouch: then the gun points at the ground. */
public final class GunArm {
    /** The arm's own angle at which the guns' item models lie level in it: see docs/art/gear.md, section 1. */
    private static final float LEVEL = -18;
    /** How far the arm goes up and down with the eye, and to the side before the body has turned. */
    private static final float UP = 70, DOWN = 35, SIDE = 50;

    /** After the game has set up everything. Angles in degrees, {@code headYaw} from the body. */
    public static void pose(HumanoidModel<?> model, LivingEntity e, float headYaw, float headPitch) {
        boolean gun = GunItem.of(e.getMainHandItem()) != null;
        if (!gun && e.getVehicle() instanceof Skyship s && s.place(e) == Skyship.PILOT) steer(model, s);
        if (!gun || e.isVisuallySwimming() || e.isFallFlying() || e.isSleeping()) return;
        ModelPart arm = e.getMainArm() == HumanoidArm.LEFT ? model.leftArm : model.rightArm;
        arm.xRot = (LEVEL + pitch(headPitch)) * Mth.DEG_TO_RAD;
        arm.yRot = side(headYaw) * Mth.DEG_TO_RAD;
        arm.zRot = 0;
    }

    /** Before the game sets up anything: the crew of a Skyship stands, all but the guest. The game would have everybody sit who rides. */
    public static void stand(HumanoidModel<?> model, LivingEntity e) {
        if (model.riding && e.getVehicle() instanceof Skyship s && s.place(e) != Skyship.GUEST) model.riding = false;
    }

    /** The pilot has both hands on the wheel. */
    private static void steer(HumanoidModel<?> model, Skyship ship) {
        float over = ship.rudder(1) * Mth.DEG_TO_RAD * 0.6f;
        model.rightArm.xRot = -1.25f + over;
        model.leftArm.xRot = -1.25f - over;
        model.rightArm.yRot = -0.2f;
        model.leftArm.yRot = 0.2f;
        model.rightArm.zRot = model.leftArm.zRot = 0;
    }

    static float pitch(float look) {
        return Mth.clamp(look, -UP, DOWN);
    }

    static float side(float look) {
        return Mth.clamp(look, -SIDE, SIDE);
    }

    private GunArm() {}
}
