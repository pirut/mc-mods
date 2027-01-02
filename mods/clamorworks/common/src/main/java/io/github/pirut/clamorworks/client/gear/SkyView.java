package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.gear.Skyship;
import io.github.pirut.clamorworks.gear.Targets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** What the pilot of a Skyship has to know of the land below: how far down it is, and where a charge would land that was let go now. */
final class SkyView {
    private static final int MARK = 0xFF9A3C, EMBER = 0xFF5A2A;
    private static final int SIDES = 24;

    /** Where it lands, this tick and the one before; null if nobody has to know. */
    private static Vec3 mark, markO;
    private static double radius;
    private static boolean big;
    private static int height;

    /** Blocks from the keel of the ship the player is on to the ground, 0 if that is no matter. */
    static int height() {
        return height;
    }

    static void tick() {
        markO = mark;
        mark = null;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !(p.getVehicle() instanceof Skyship ship)) {
            height = 0;
            return;
        }
        if (p.tickCount % 5 == 0) {
            BlockHitResult below = Targets.sight(p.level(), ship.position().add(0, 0.2, 0), new Vec3(0, -1, 0), 300);
            height = below.getType() == HitResult.Type.MISS ? 0 : (int) Math.round(ship.getY() - below.getLocation().y);
        }
        if (ship.place(p) != Skyship.PILOT || ship.charges() <= 0 || ship.broken() || height < 3) return;
        big = ship.loaded().equals("ember_shell");
        radius = big ? 9 : 3.6;
        // As the server lets it go, and as the game moves what is thrown
        Vec3 at = ship.rackAt(), way = new Vec3(ship.going().x, Math.min(0, ship.going().y) - 0.1, ship.going().z);
        for (int t = 0; t < 300; t += 2) {
            Vec3 to = at;
            for (int i = 0; i < 2; i++) {
                to = to.add(way);
                way = way.scale(Blast.DRAG).subtract(0, Blast.GRAVITY, 0);
            }
            BlockHitResult hit = p.level().clip(new ClipContext(at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS) {
                mark = hit.getLocation();
                break;
            }
            at = to;
        }
        if (mark != null && (markO == null || markO.distanceToSqr(mark) > 400)) markO = mark;
    }

    /** {@link io.github.pirut.clamorworks.client.WorldDraw.Painter} */
    static void paint(PoseStack ps, MultiBufferSource buf, Camera camera, float partial) {
        if (mark == null || markO == null) return;
        Vec3 at = markO.lerp(mark, partial), cam = camera.getPosition();
        double wide = 0.05 + cam.distanceTo(at) * 0.004;
        int color = big ? EMBER : MARK;
        ps.pushPose();
        ps.translate(at.x - cam.x, at.y - cam.y + 0.15, at.z - cam.z);
        for (int i = 0; i < SIDES; i += 2) {
            double a = i * Math.PI * 2 / SIDES, b = (i + 1.2) * Math.PI * 2 / SIDES;
            Glow.bar(ps, buf, new Vec3(Math.cos(a) * radius, 0, Math.sin(a) * radius), new Vec3(Math.cos(b) * radius, 0, Math.sin(b) * radius), wide, color, 0.75f);
        }
        for (int i = 0; i < 4; i++) {
            double x = i == 0 ? 1 : i == 1 ? -1 : 0, z = i == 2 ? 1 : i == 3 ? -1 : 0;
            Glow.bar(ps, buf, new Vec3(x * 0.3, 0, z * 0.3), new Vec3(x, 0, z), wide, color, 0.9f);
        }
        ps.popPose();
    }

    private SkyView() {}
}
