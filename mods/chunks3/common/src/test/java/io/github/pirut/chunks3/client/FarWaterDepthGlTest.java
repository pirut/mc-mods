package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

/**
 * Far water's depth under a pack on the real driver, with {@code EARTH_GL_TESTS=1}: a lake 3 to 6 km off, seen from
 * 2.5 km up, behind a bank. Every pixel that shows the water's colour must also get its depth, or Photon leaves its
 * clouds off that pixel. The second draw of the water left pixels without one; taking the depth from what drew does not.
 */
@EnabledIfEnvironmentVariable(named = "EARTH_GL_TESTS", matches = "1")
class FarWaterDepthGlTest {
    private static final int WIDTH = 960, HEIGHT = 1080;
    /** The game's 24-bit depth steps, its near plane, and far terrain's. */
    private static final float STEPS = (1 << 24) - 1, GAME_NEAR = 0.05F, FAR_NEAR = 8.0F;
    private static final float CAMERA = 2487.0F;
    private static final String FLAT = "#version 330 core\nout vec4 colour; void main() { colour = vec4(1.0); }";

    @Test void everyPixelOfFarWaterColourGetsItsDepth() {
        assertTrue(GLFW.glfwInit());
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        long window = GLFW.glfwCreateWindow(16, 16, "Far water depth check", 0, 0);
        assertNotEquals(0, window);
        try {
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            check(false);
            check(true);
        } finally {
            GL.setCapabilities(null);
            GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
    }

    /** One frame, with or without the pack's sub-pixel jitter on the water's colour draw. */
    private static void check(boolean jitter) {
        Matrix4f view = new Matrix4f().rotateX((float) Math.toRadians(30));
        Matrix4f game = new Matrix4f().perspective((float) Math.toRadians(70), (float) WIDTH / HEIGHT, GAME_NEAR, FarRenderer.depthFar());
        Matrix4f far = FarPlainDepth.projection(game, FAR_NEAR, FarRenderer.depthFar());
        // Photon moves what it draws by under a pixel each frame; the second draw of the water did not.
        Matrix4f moved = jitter ? new Matrix4f().translation(0.6F / WIDTH, 0.6F / HEIGHT, 0).mul(game) : game;

        int vao = GL30C.glGenVertexArrays(), buffer = GL15C.glGenBuffers();
        GL30C.glBindVertexArray(vao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
        FloatBuffer points = BufferUtils.createFloatBuffer(18 * 3);
        float water = -CAMERA, bed = water - 20;
        quad(points, -4000, water, -3000, 4000, water, -6000);
        quad(points, -4000, bed, -3000, 4000, bed, -6000);
        // The bank: a wall as high as 120 blocks over the water, on the lake's near shore.
        points.put(new float[] {-4000, bed, -3200, 4000, bed, -3200, 4000, water + 120, -3200,
                -4000, bed, -3200, 4000, water + 120, -3200, -4000, water + 120, -3200});
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, points.flip(), GL15C.GL_STATIC_DRAW);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, 0, 0);

        int gameDepth = depth(GL14C.GL_DEPTH_COMPONENT24), farDepth = depth(GL30C.GL_DEPTH_COMPONENT32F);
        int faces = depth(GL30C.GL_DEPTH_COMPONENT32F), scratch = depth(GL30C.GL_DEPTH_COMPONENT32F);
        int before = depth(GL30C.GL_DEPTH_COMPONENT32F);
        int again = depth(GL14C.GL_DEPTH_COMPONENT24), kept = depth(GL14C.GL_DEPTH_COMPONENT24);
        int colour = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, colour);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, WIDTH, HEIGHT, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, 0L);
        int target = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
        GL11C.glViewport(0, 0, WIDTH, HEIGHT);
        GL11C.glEnable(GL11C.GL_DEPTH_TEST);
        GL11C.glDepthMask(true);

        int plain = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, "#version 330 core\nvoid main() {}", "far terrain");
        int colouring = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FLAT, "water colour");
        int deepen = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FarLodShaders.DEEPEN, "floor");
        int merge = GlShaders.link(FarLodShaders.FULL_SCREEN, FarLodShaders.MERGE, "merge");
        int surface = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FarLodShaders.SURFACE, "surface");
        int drawn = GlShaders.link(FarLodShaders.FULL_SCREEN, FarLodShaders.DRAWN, "drawn");

        for (int cleared : new int[] {gameDepth, farDepth, faces, scratch, before, again, kept}) {
            attach(cleared, 0);
            GL11C.glClearDepth(1.0);
            GL11C.glClear(GL11C.GL_DEPTH_BUFFER_BIT);
        }
        // Far terrain: the bed and the bank, in its own depth; the same again as the faces' depth.
        for (int each : new int[] {farDepth, faces}) {
            attach(each, 0);
            GL11C.glDepthFunc(GL11C.GL_LESS);
            place(plain, view, far);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 6, 12);
        }
        // The water's floor laid into far terrain's depth.
        attach(farDepth, 0);
        GL11C.glDepthFunc(GL11C.GL_ALWAYS);
        place(deepen, view, far);
        matrix(deepen, "earth_GameProjection", game);
        uniform(deepen, "earth_GameSteps", STEPS);
        uniform(deepen, "earth_GameNear", GAME_NEAR);
        GL20C.glUniform2f(GL20C.glGetUniformLocation(deepen, "earth_NearFar"), FAR_NEAR, FarRenderer.depthFar());
        double[] linear = FarPlainDepth.depthLinear(game);
        GL20C.glUniform2f(GL20C.glGetUniformLocation(deepen, "earth_GameDepthShift"), (float) (1.0 + linear[0]), (float) linear[1]);
        textures(deepen, gameDepth, faces);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
        // The nearer of the game's depth and far terrain's, kept a second time as it was before the water.
        for (int each : new int[] {scratch, before}) {
            attach(each, 0);
            GL20C.glUseProgram(merge);
            matrix(merge, "earth_FarInverse", new Matrix4f(far).invert());
            matrix(merge, "earth_GameProjection", game);
            uniform(merge, "earth_GameSteps", STEPS);
            textures(merge, gameDepth, farDepth);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        }
        // The water's colour, as FarRenderer draws it under a pack.
        attach(scratch, colour);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        GL11C.glDepthFunc(GL11C.GL_LESS);
        GL11C.glEnable(GL11C.GL_POLYGON_OFFSET_FILL);
        GL11C.glPolygonOffset(-0.01F, -2.0F);
        place(colouring, view, moved);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
        GL11C.glDisable(GL11C.GL_POLYGON_OFFSET_FILL);
        boolean[] wet = new boolean[WIDTH * HEIGHT];
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11C.glReadPixels(0, 0, WIDTH, HEIGHT, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
        for (int i = 0; i < wet.length; i++) wet[i] = pixels.get(i * 4) != 0;

        // The old way: the water's surface drawn once more into the game's depth.
        attach(again, 0);
        GL11C.glDepthFunc(GL11C.GL_LESS);
        place(surface, view, game);
        matrix(surface, "earth_GameProjection", game);
        uniform(surface, "earth_GameSteps", STEPS);
        GL20C.glUniform2f(GL20C.glGetUniformLocation(surface, "earth_NearFar"), FAR_NEAR, FarRenderer.depthFar());
        textures(surface, gameDepth, farDepth);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
        // The new way: the depth of what the colour draw drew.
        attach(kept, 0);
        GL20C.glUseProgram(drawn);
        uniform(drawn, "earth_GameSteps", STEPS);
        textures(drawn, scratch, before);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);

        int water2 = 0, missedAgain = 0, missedKept = 0, extraKept = 0;
        float[] second = read(again), taken = read(kept);
        for (int i = 0; i < wet.length; i++) {
            if (wet[i]) water2++;
            if (wet[i] && second[i] >= 1.0F) missedAgain++;
            if (wet[i] && taken[i] >= 1.0F) missedKept++;
            if (!wet[i] && taken[i] < 1.0F) extraKept++;
        }
        System.out.printf("FAR_WATER_DEPTH jitter %s: %d water pixels; without depth: %d drawn twice, %d taken from the draw%n",
                jitter, water2, missedAgain, missedKept);
        assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
        assertTrue(water2 > 10_000, "the lake shows");
        assertTrue(missedAgain > 500, "drawn twice, the shore has water colour and no depth");
        assertEquals(0, missedKept);
        assertEquals(0, extraKept);
    }

    private static void quad(FloatBuffer out, float x0, float y, float z0, float x1, float y1, float z1) {
        out.put(new float[] {x0, y, z0, x1, y, z0, x1, y1, z1, x0, y, z0, x1, y1, z1, x0, y1, z1});
    }

    private static int depth(int format) {
        int texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, format, WIDTH, HEIGHT, 0, GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, 0L);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        return texture;
    }

    private static void attach(int depth, int colour) {
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL11C.GL_TEXTURE_2D, depth, 0);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, colour, 0);
        GL20C.glDrawBuffers(colour == 0 ? GL11C.GL_NONE : GL30C.GL_COLOR_ATTACHMENT0);
        GL11C.glReadBuffer(colour == 0 ? GL11C.GL_NONE : GL30C.GL_COLOR_ATTACHMENT0);
    }

    private static void place(int program, Matrix4f view, Matrix4f projection) {
        GL20C.glUseProgram(program);
        matrix(program, "earth_ModelView", view);
        matrix(program, "earth_Projection", projection);
    }

    private static void matrix(int program, String name, Matrix4f value) {
        GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(program, name), false, value.get(new float[16]));
    }

    private static void uniform(int program, String name, float value) {
        GL20C.glUniform1f(GL20C.glGetUniformLocation(program, name), value);
    }

    private static void textures(int program, int game, int far) {
        org.lwjgl.opengl.GL13C.glActiveTexture(org.lwjgl.opengl.GL13C.GL_TEXTURE1);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, far);
        org.lwjgl.opengl.GL13C.glActiveTexture(org.lwjgl.opengl.GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, game);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "earth_Game"), 0);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "earth_Far"), 1);
    }

    private static float[] read(int depth) {
        attach(depth, 0);
        float[] values = new float[WIDTH * HEIGHT];
        GL11C.glReadPixels(0, 0, WIDTH, HEIGHT, GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, values);
        return values;
    }
}
