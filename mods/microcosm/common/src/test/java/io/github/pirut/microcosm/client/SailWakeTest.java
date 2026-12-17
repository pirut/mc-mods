package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.ParticleStatus;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SailWakeTest {
    @Test void verticalLaunchDrawsTwoShortTaperedArcsFromTheOpenCanopy() {
        Vec3 feet = new Vec3(19_000_000, 4096, -19_000_000);
        for (int side : new int[]{-1, 1}) {
            Vec3 tip = SailControls.tip(feet, 0, side);
            assertEquals(side * 1.77, tip.x - feet.x, 1e-6);
            Vec3 eye = feet.add(0, 3.1, -3.7);
            var trail = new SailControls.Trail(tip.add(0, -6, 0), 0, 0);
            for (int y = -5; y <= 0; y++) trail.advance(tip.add(0, y, 0));
            var mesh = new Mesh();
            assertTrue(trail.draw(mesh, eye, new Vec3(side, 0, 0), SailControls.segments(ParticleStatus.ALL), 1, 1));
            assertEquals(24, mesh.points.size());
            assertEquals(7, mesh.colours.stream().distinct().count());
            assertEquals(0, mesh.middle(0).distanceTo(tip.subtract(eye)), 1e-6);
            double outward = 0;
            for (int i = 0; i < mesh.points.size(); i += 4) {
                Vec3 a = mesh.points.get(i), b = mesh.points.get(i + 1), c = mesh.points.get(i + 2);
                assertTrue(b.subtract(a).cross(c.subtract(a)).dot(a) < 0, "back face toward the camera");
                if (i > 0) {
                    assertEquals(a, mesh.points.get(i - 1));
                    assertEquals(b, mesh.points.get(i - 2));
                }
                double step = side * (mesh.middle(i + 2).x - mesh.middle(i).x);
                assertTrue(step > outward);
                outward = step;
            }
            Vec3 tail = mesh.middle(22);
            assertTrue(tail.y < mesh.middle(0).y - 2 && tail.distanceTo(mesh.middle(0)) < 2.6);
            assertTrue(mesh.width(22) < mesh.width(0) / 4);
        }
    }

    @Test void turningAndParticleSettingsKeepTheWakeAwayFromTheCamera() {
        Vec3 tip = SailControls.tip(Vec3.ZERO, 90, 1);
        assertEquals(1.77, tip.z, 1e-6);
        var trail = new SailControls.Trail(tip.add(0.3, 0, 0), 0, 0);
        trail.advance(tip);
        var mesh = new Mesh();
        Vec3 outward = new Vec3(0, 0, 1);
        assertFalse(trail.draw(mesh, Vec3.ZERO, outward, SailControls.segments(ParticleStatus.MINIMAL), 1, 1));
        assertFalse(trail.draw(mesh, tip, outward, SailControls.segments(ParticleStatus.ALL), 1, 1));
        assertTrue(mesh.points.isEmpty());
        assertTrue(trail.draw(mesh, Vec3.ZERO, outward, SailControls.segments(ParticleStatus.DECREASED), 0.5F, 1));
        assertEquals(12, mesh.points.size());
        assertEquals(tip.x + 0.15, mesh.middle(0).x, 1e-6);
    }

    private static final class Mesh implements VertexConsumer {
        final List<Vec3> points = new ArrayList<>();
        final List<Integer> colours = new ArrayList<>();

        Vec3 middle(int i) { return points.get(i).lerp(points.get(i + 1), 0.5); }
        double width(int i) { return points.get(i).distanceTo(points.get(i + 1)); }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            points.add(new Vec3(x, y, z));
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            colours.add(r << 16 | g << 8 | b);
            return this;
        }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
