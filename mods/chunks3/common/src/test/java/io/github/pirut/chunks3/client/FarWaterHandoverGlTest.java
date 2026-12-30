package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

/**
 * Far water against near water where the game's blocks end, without a shader pack, on the real driver
 * ({@code EARTH_GL_TESTS=1}). A square of water drawn as the game draws it (the sprite times the biome tint, at the
 * sprite's opacity) lies in far water drawn with {@code chunks3_water}: across the edge no step may show, over a
 * deep, dark bed or a bright shallow one.
 */
@EnabledIfEnvironmentVariable(named = "EARTH_GL_TESTS", matches = "1")
class FarWaterHandoverGlTest {
    private static final int WIDTH = 960, HEIGHT = 540;
    /** Vanilla's water sprite: an even grey, as opaque as this everywhere. */
    private static final int GREY = 177, ALPHA = 180;
    /** The default ocean tint. */
    private static final float[] TINT = {63 / 255.0F, 118 / 255.0F, 228 / 255.0F};
    private static final float UP = 40, REACH = 128, FAR = 4096;
    private static long window;

    @BeforeAll static void open() {
        assertTrue(GLFW.glfwInit());
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        window = GLFW.glfwCreateWindow(16, 16, "Far water hand-over check", 0, 0);
        assertNotEquals(0, window);
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        GL30C.glBindVertexArray(GL30C.glGenVertexArrays());
    }

    @AfterAll static void close() {
        GL.setCapabilities(null);
        if (window != 0) GLFW.glfwDestroyWindow(window);
        GLFW.glfwTerminate();
    }

    private static String source(String name) throws IOException {
        try (InputStream in = FarWaterHandoverGlTest.class.getResourceAsStream("/assets/chunks3/shaders/core/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static final String NEAR_VERTEX = """
            #version 330 core
            layout(location = 0) in vec3 at;
            uniform mat4 view;
            void main() { gl_Position = view * vec4(at, 1.0); }
            """;
    private static final String NEAR_FRAGMENT = """
            #version 330 core
            uniform vec4 water;
            out vec4 colour;
            void main() { colour = water; }
            """;

    @Test void noStepShowsWhereTheGamesWaterEnds() throws Exception {
        int far = GlShaders.link(source("chunks3_water.vsh"),
                FarWaterShader.injectDefine(source("chunks3_water.fsh"), FarWaterShader.RUNTIME_FSH_HEADER), "far water");
        int near = GlShaders.link(NEAR_VERTEX, NEAR_FRAGMENT, "near water");
        int target = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
        int colour = texture(WIDTH, HEIGHT, null);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, colour, 0);
        GL11C.glViewport(0, 0, WIDTH, HEIGHT);
        int sprite = texture(1, 1, new int[] {GREY, GREY, GREY, ALPHA}), light = texture(1, 1, new int[] {255, 255, 255, 255});

        // Looking down and ahead from over the middle of the square.
        Matrix4f view = new Matrix4f().perspective((float) Math.toRadians(70), (float) WIDTH / HEIGHT, 0.5F, 8192)
                .rotateX((float) Math.toRadians(22));
        float[] square = quad(-REACH, -REACH, REACH, REACH);
        float[] around = join(quad(-FAR, -FAR, FAR, -REACH), quad(-FAR, REACH, FAR, FAR),
                quad(-FAR, -REACH, -REACH, REACH), quad(REACH, -REACH, FAR, REACH));
        int squareBuffer = buffer(square), aroundBuffer = buffer(around);

        // A deep bed, unlit, and a bright shallow one; far water's vertex alpha says how deep it is.
        float[][] beds = {{0.02F, 0.02F, 0.02F, 252}, {0.85F, 0.79F, 0.60F, 192}};
        String[] names = {"deep", "shallow"};
        for (int b = 0; b < beds.length; b++) {
            float[] bed = beds[b];
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
            GL11C.glClearColor(bed[0], bed[1], bed[2], 1);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            GL11C.glEnable(GL11C.GL_BLEND);
            GL11C.glBlendFunc(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA);

            GL20C.glUseProgram(near);
            matrix(near, "view", view);
            float grey = GREY / 255.0F;
            GL20C.glUniform4f(GL20C.glGetUniformLocation(near, "water"), grey * TINT[0], grey * TINT[1], grey * TINT[2], ALPHA / 255.0F);
            attribute(0, squareBuffer);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, square.length / 3);
            GL20C.glDisableVertexAttribArray(0);

            uniforms(far, view, sprite, light);
            int position = GL20C.glGetAttribLocation(far, "Position");
            attribute(position, aroundBuffer);
            constants(far, grey, bed[3] / 255.0F);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, around.length / 3);

            ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            GL11C.glReadPixels(0, 0, WIDTH, HEIGHT, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
            picture(pixels, "water-" + names[b]);

            // Time a screenful of far water: the cost the shader adds to a frame.
            int query = GL33C.glGenQueries();
            float[] full = quad(-FAR, -FAR, FAR, FAR);
            int fullBuffer = buffer(full);
            attribute(position, fullBuffer);
            long best = Long.MAX_VALUE;
            for (int round = 0; round < 5; round++) {
                GL33C.glBeginQuery(GL33C.GL_TIME_ELAPSED, query);
                for (int i = 0; i < 200; i++) GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, full.length / 3);
                GL33C.glEndQuery(GL33C.GL_TIME_ELAPSED);
                best = Math.min(best, GL33C.glGetQueryObjectui64(query, GL33C.GL_QUERY_RESULT));
            }
            GL20C.glDisableVertexAttribArray(position);
            GL15C.glDeleteBuffers(fullBuffer);
            GL33C.glDeleteQueries(query);

            Matrix4f back = new Matrix4f(view).invert();
            int edge = 0, outer = 0, worst = 0, farthest = 0;
            for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
                Vector4f point = new Vector4f((x + 0.5F) / WIDTH * 2 - 1, (y + 0.5F) / HEIGHT * 2 - 1, 1, 1).mul(back);
                Vector3f ray = new Vector3f(point.x, point.y, point.z).div(point.w);
                if (ray.y >= 0) continue;
                float along = -UP / ray.y, across = Math.max(Math.abs(ray.x * along), Math.abs(ray.z * along));
                boolean atEdge = across > REACH + 1 && across < REACH + 16, well = across > 5 * REACH && across < 12 * REACH;
                if (!atEdge && !well) continue;
                int i = (y * WIDTH + x) * 4, step = 0;
                for (int c = 0; c < 3; c++) {
                    float expected = GREY / 255.0F * TINT[c] * (ALPHA / 255.0F) + bed[c] * (1 - ALPHA / 255.0F);
                    step = Math.max(step, Math.abs((pixels.get(i + c) & 255) - Math.round(expected * 255)));
                }
                if (atEdge) {
                    edge++;
                    worst = Math.max(worst, step);
                } else {
                    outer++;
                    farthest = Math.max(farthest, step);
                }
            }
            System.out.printf("FAR_WATER_HANDOVER %s bed: far water differs from near water by at most %d/255 in %d pixels at the edge, "
                    + "%d/255 in %d pixels well beyond; 200 screenfuls %.2f ms%n", names[b], worst, edge, farthest, outer, best / 1e6);
            assertTrue(edge > 1000 && outer > 1000, "both distances show");
            assertTrue(worst <= 4, names[b] + " water steps by " + worst + " at the edge");
            assertTrue(farthest > 20, "far out the water still takes on the sky");
        }
    }

    private static void uniforms(int program, Matrix4f view, int sprite, int light) {
        GL20C.glUseProgram(program);
        matrix(program, "ModelViewMat", new Matrix4f());
        matrix(program, "ProjMat", view);
        set(program, "ChunkOffset", 0, 0, 0);
        set(program, "ColorModulator", 1, 1, 1, 1);
        set(program, "FogStart", 1e8F);
        set(program, "FogEnd", 2e8F);
        set(program, "FogColor", 0.72F, 0.82F, 1.0F, 1);
        set(program, "EarthFlat", 1e8F);
        set(program, "EarthHaze", 2.5F / FAR);
        set(program, "VerticalView", -1e7F, -1e7F, 1e7F, 1e7F);
        set(program, "EarthSun", 0.35F, 0.88F, 0.32F, 0.85F);
        set(program, "EarthCamera", 0, 62 + UP, 0, 0);
        set(program, "EarthEdge", FAR);
        set(program, "EarthNearReach", REACH);
        set(program, "EarthWaterSprite", 0, 0, 1, 1);
        float grey = GREY / 255.0F;
        set(program, "EarthWaterMean", grey, grey, grey, ALPHA / 255.0F);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE2);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, light);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, sprite);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "Sampler0"), 0);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "Sampler2"), 2);
    }

    /** The vertex data every far water vertex here shares: the mesher's colour (the sprite's mean times the tint), and full sky light. */
    private static void constants(int program, float grey, float depth) {
        int at = GL20C.glGetAttribLocation(program, "Color");
        if (at >= 0) GL20C.glVertexAttrib4f(at, grey * TINT[0], grey * TINT[1], grey * TINT[2], depth);
        at = GL20C.glGetAttribLocation(program, "UV2");
        if (at >= 0) GL30C.glVertexAttribI2i(at, 240, 240);
        at = GL20C.glGetAttribLocation(program, "Normal");
        if (at >= 0) GL20C.glVertexAttrib3f(at, 0, 1, 0);
    }

    private static void set(int program, String name, float... v) {
        int at = GL20C.glGetUniformLocation(program, name);
        if (at < 0) return;
        if (v.length == 1) GL20C.glUniform1f(at, v[0]);
        else if (v.length == 3) GL20C.glUniform3f(at, v[0], v[1], v[2]);
        else GL20C.glUniform4f(at, v[0], v[1], v[2], v[3]);
    }

    private static void matrix(int program, String name, Matrix4f m) {
        GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(program, name), false, m.get(BufferUtils.createFloatBuffer(16)));
    }

    /** Two triangles on the water's plane, below the camera. */
    private static float[] quad(float x0, float z0, float x1, float z1) {
        return new float[] {x0, -UP, z0, x0, -UP, z1, x1, -UP, z1, x0, -UP, z0, x1, -UP, z1, x1, -UP, z0};
    }

    private static float[] join(float[]... parts) {
        float[] all = new float[parts.length * parts[0].length];
        for (int i = 0; i < parts.length; i++) System.arraycopy(parts[i], 0, all, i * parts[0].length, parts[0].length);
        return all;
    }

    private static int buffer(float[] data) {
        int buffer = GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, data, GL15C.GL_STATIC_DRAW);
        return buffer;
    }

    private static void attribute(int at, int buffer) {
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
        GL20C.glEnableVertexAttribArray(at);
        GL20C.glVertexAttribPointer(at, 3, GL11C.GL_FLOAT, false, 0, 0);
    }

    private static int texture(int width, int height, int[] texel) {
        int texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        ByteBuffer data = null;
        if (texel != null) {
            data = BufferUtils.createByteBuffer(4);
            for (int v : texel) data.put((byte) v);
            data.flip();
        }
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, width, height, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, data);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        return texture;
    }

    /** Writes the frame to the folder named by {@code EARTH_WATER_PICTURES}, when set. */
    private static void picture(ByteBuffer pixels, String name) throws IOException {
        String folder = System.getenv("EARTH_WATER_PICTURES");
        if (folder == null) return;
        var image = new java.awt.image.BufferedImage(WIDTH, HEIGHT, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            int i = (y * WIDTH + x) * 4;
            image.setRGB(x, HEIGHT - 1 - y, (pixels.get(i) & 255) << 16 | (pixels.get(i + 1) & 255) << 8 | pixels.get(i + 2) & 255);
        }
        javax.imageio.ImageIO.write(image, "png", new java.io.File(folder, name + ".png"));
    }
}
