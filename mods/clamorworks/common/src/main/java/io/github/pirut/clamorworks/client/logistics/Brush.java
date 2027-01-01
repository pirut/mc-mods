package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import org.joml.Matrix4f;

/**
 * Writes textured quads from the block atlas with as little work per corner as possible. Goes through the block sheet's own
 * buffer, which all of them share, so a screen full of belts is one draw call. Shading goes into the colour; the normal points up,
 * where the entity shader leaves colours as they are. Reused: render thread only.
 */
final class Brush {
    private VertexConsumer out;
    private float m00, m01, m02, m10, m11, m12, m20, m21, m22, m30, m31, m32;
    int light, overlay;
    /** The camera, in the space being drawn in. */
    float camX, camY, camZ;

    Brush begin(PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        out = buf.getBuffer(Sheets.cutoutBlockSheet());
        Matrix4f m = ps.last().pose();
        m00 = m.m00();
        m01 = m.m01();
        m02 = m.m02();
        m10 = m.m10();
        m11 = m.m11();
        m12 = m.m12();
        m20 = m.m20();
        m21 = m.m21();
        m22 = m.m22();
        m30 = m.m30();
        m31 = m.m31();
        m32 = m.m32();
        this.light = light;
        this.overlay = overlay;
        // The camera is where the matrix leads to 0, 0, 0; it only turns and moves, so its inverse is its transpose
        camX = -(m00 * m30 + m01 * m31 + m02 * m32);
        camY = -(m10 * m30 + m11 * m31 + m12 * m32);
        camZ = -(m20 * m30 + m21 * m31 + m22 * m32);
        return this;
    }

    /** From the camera to a point. */
    float distSqr(float x, float y, float z) {
        float dx = x - camX, dy = y - camY, dz = z - camZ;
        return dx * dx + dy * dy + dz * dz;
    }

    void point(float x, float y, float z, int color, float u, float v) {
        out.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                color, u, v, overlay, light, 0f, 1f, 0f);
    }

    static int grey(float shade) {
        int c = (int) (shade * 255);
        return 0xFF000000 | c << 16 | c << 8 | c;
    }
}
