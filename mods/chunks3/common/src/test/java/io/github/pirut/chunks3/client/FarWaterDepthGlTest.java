package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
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
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

/**
 * Far water's depth under Photon on the real driver, with {@code EARTH_GL_TESTS=1}. Every pixel that shows the water's
 * colour must get its depth, or Photon leaves its clouds off that pixel; and that depth must not be nearer than the
 * water, or a cloud just in front of it counts as behind it. The passes are {@link FarLod}'s, in its order.
 */
@EnabledIfEnvironmentVariable(named = "EARTH_GL_TESTS", matches = "1")
class FarWaterDepthGlTest {
    private static final int WIDTH = 960, HEIGHT = 1080, PIXELS = WIDTH * HEIGHT;
    /** The game's 24-bit depth steps, its near plane, and far terrain's. */
    private static final float STEPS = (1 << 24) - 1, GAME_NEAR = 0.05F, FAR_NEAR = 8.0F;
    private static final String FLAT = "#version 330 core\nout vec4 colour; void main() { colour = vec4(1.0); }";
    /** The colour draw's own depth, polygon offset and all, for comparing: nearer than the water. */
    private static final String OFFSET_DEPTH = "#version 330 core\nuniform sampler2D earth_Game;\nuniform sampler2D earth_Far;\n"
            + FarLodShaders.GAME_DEPTH + """
            void main() {
                ivec2 texel = ivec2(gl_FragCoord.xy);
                float after = texelFetch(earth_Game, texel, 0).r;
                if (!(after < texelFetch(earth_Far, texel, 0).r)) discard;
                gl_FragDepth = earth_storedDepth(after);
            }
            """;

    private static long window;
    private static int plain, colouring, deepen, merge, surface, drawnSurface, drawnRest, offsetDepth;

    @BeforeAll static void open() {
        assertTrue(GLFW.glfwInit());
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        window = GLFW.glfwCreateWindow(16, 16, "Far water depth check", 0, 0);
        assertNotEquals(0, window);
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        GL30C.glBindVertexArray(GL30C.glGenVertexArrays());
        plain = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, "#version 330 core\nvoid main() {}", "far terrain");
        colouring = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FLAT, "water colour");
        deepen = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FarLodShaders.DEEPEN, "floor");
        merge = GlShaders.link(FarLodShaders.FULL_SCREEN, FarLodShaders.MERGE, "merge");
        surface = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FarLodShaders.SURFACE, "surface");
        drawnSurface = GlShaders.link(FarLodShaders.DEEPEN_VERTEX, FarLodShaders.DRAWN_SURFACE, "drawn surface");
        drawnRest = GlShaders.link(FarLodShaders.FULL_SCREEN, FarLodShaders.DRAWN_REST, "drawn rest");
        offsetDepth = GlShaders.link(FarLodShaders.FULL_SCREEN, OFFSET_DEPTH, "offset depth");
    }

    @AfterAll static void close() {
        GL.setCapabilities(null);
        if (window != 0) GLFW.glfwDestroyWindow(window);
        GLFW.glfwTerminate();
    }

    /** A lake 3 to 6 km off behind a bank, from 2.5 km up. */
    @Test void farWaterBehindABankGetsItsDepthWhereItsColourDrew() {
        for (boolean jitter : new boolean[] {false, true}) {
            Frame frame = new Frame(2487, 30, 3000, 6000, 3200, jitter);
            int wet = 0, oldMissed = 0, missed = 0, dry = 0;
            float nearest = 0, offsetNearest = 0;
            float step = 1.0F / STEPS;
            for (int i = 0; i < PIXELS; i++) {
                if (!frame.wet[i]) {
                    if (frame.kept[i] < 1.0F) dry++;
                    continue;
                }
                wet++;
                if (frame.again[i] >= 1.0F) oldMissed++;
                if (frame.kept[i] >= 1.0F) { missed++; continue; }
                // Never nearer than the second draw by more than a step, and never far behind what drew.
                if (frame.again[i] < 1.0F) assertTrue(frame.kept[i] >= frame.again[i] - step, "nearer than the second draw");
                assertTrue(frame.kept[i] <= frame.after[i] + 9 * step, "moved back past the offset");
                assertTrue(frame.kept[i] <= frame.before[i] + 8 * step, "behind what was there before");
                if (frame.truth[i] < 1.0F) {
                    nearest = Math.max(nearest, (frame.truth[i] - frame.kept[i]) * STEPS);
                    offsetNearest = Math.max(offsetNearest, (frame.truth[i] - frame.offset[i]) * STEPS);
                }
            }
            System.out.printf("FAR_WATER_DEPTH shore jitter %s: %d water pixels; without depth: %d drawn twice, %d now; "
                            + "nearer than the water at most: %.0f steps from the colour draw's depth, %.0f now; "
                            + "later water passes %d pixels, %d over the colour draw's depth, %d now%n",
                    jitter, wet, oldMissed, missed, offsetNearest, nearest,
                    frame.passAgain, frame.passOffset, frame.passKept);
            assertTrue(wet > 10_000, "the lake shows");
            assertTrue(oldMissed > 500, "drawn twice, the shore has water colour and no depth");
            assertEquals(0, missed);
            assertEquals(0, dry, "no depth without water colour");
            assertTrue(nearest <= 1.0F, "nearer than the water");
            assertEquals(0, frame.lostPasses, "water on the same plane passes wherever it did");
        }
    }

    /** A cloud 200 blocks above a lake 12 to 18 km off, seen from 6 km up, stays in front of it. */
    @Test void aCloudJustOverAHighViewedLakeStaysInFrontOfIt() {
        for (boolean jitter : new boolean[] {false, true}) {
            Frame frame = new Frame(6000, 22, 12_000, 18_000, 0, jitter);
            Matrix4f inverse = new Matrix4f(frame.game).invert(), back = new Matrix4f(frame.view).invert();
            int wet = 0, before = 0, offset = 0, now = 0;
            for (int i = 0; i < PIXELS; i++) {
                if (!frame.wet[i]) continue;
                wet++;
                Vector4f point = new Vector4f((i % WIDTH + 0.5F) / WIDTH * 2 - 1, (i / WIDTH + 0.5F) / HEIGHT * 2 - 1, 0, 1).mul(inverse);
                Vector3f ray = new Vector3f(point.x, point.y, point.z).div(point.w);
                double along = -frame.height / back.transformDirection(new Vector3f(ray)).y;
                double cloud = -ray.z * along * (frame.height - 200) / frame.height;
                if (cloud < frame.distance(frame.again[i])) before++;
                if (cloud < frame.distance(frame.offset[i])) offset++;
                if (cloud < frame.distance(frame.kept[i])) now++;
            }
            System.out.printf("FAR_WATER_DEPTH cloud jitter %s: cloud in front of %d water pixels: %d drawn twice, "
                    + "%d with the colour draw's depth, %d now%n", jitter, wet, before, offset, now);
            assertTrue(wet > 10_000, "the lake shows");
            assertEquals(wet, now);
            assertEquals(0, frame.lostPasses, "water on the same plane passes wherever it did");
        }
    }

    /** One frame's passes, and what they left. */
    private static final class Frame {
        final float height;
        final Matrix4f view, game;
        final boolean[] wet;
        /** Depths: the game's as it was, merged; the colour draw's; the water's own; the old second draw's; the offset one; ours. */
        final float[] before, after, truth, again, offset, kept;
        /** Pixels where water drawn afterwards on the same plane passes, by which depth is under it. */
        final int passAgain, passOffset, passKept, lostPasses;

        /** A lake between {@code from} and {@code to} blocks off, {@code height} below the camera, with a bank at {@code bank} or none at 0. */
        Frame(float height, float pitch, float from, float to, float bank, boolean jitter) {
            this.height = height;
            view = new Matrix4f().rotateX((float) Math.toRadians(pitch));
            game = new Matrix4f().perspective((float) Math.toRadians(70), (float) WIDTH / HEIGHT, GAME_NEAR, FarRenderer.depthFar());
            Matrix4f far = FarPlainDepth.projection(game, FAR_NEAR, FarRenderer.depthFar());
            // Photon moves what it draws by under a pixel each frame; the depth draws did not.
            Matrix4f moved = jitter ? new Matrix4f().translation(0.6F / WIDTH, 0.6F / HEIGHT, 0).mul(game) : game;

            float water = -height, bed = water - 20, side = 2 * to;
            FloatBuffer points = BufferUtils.createFloatBuffer(18 * 3);
            quad(points, -side, water, -from, side, water, -to);
            quad(points, -side, bed, -from, side, bed, -to);
            // The bank: a wall as high as 120 blocks over the water, on the lake's near shore.
            if (bank > 0) points.put(new float[] {-side, bed, -bank, side, bed, -bank, side, water + 120, -bank,
                    -side, bed, -bank, side, water + 120, -bank, -side, water + 120, -bank});
            int count = points.position() / 3;
            int buffer = GL15C.glGenBuffers();
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
            GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, points.flip(), GL15C.GL_STATIC_DRAW);
            GL20C.glEnableVertexAttribArray(0);
            GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, 0, 0);

            int gameDepth = depth(GL14C.GL_DEPTH_COMPONENT24), farDepth = depth(GL30C.GL_DEPTH_COMPONENT32F);
            int faces = depth(GL30C.GL_DEPTH_COMPONENT32F), scratch = depth(GL30C.GL_DEPTH_COMPONENT32F);
            int held = depth(GL30C.GL_DEPTH_COMPONENT32F), empty = depth(GL30C.GL_DEPTH_COMPONENT32F);
            int own = depth(GL14C.GL_DEPTH_COMPONENT24), second = depth(GL14C.GL_DEPTH_COMPONENT24);
            int moved24 = depth(GL14C.GL_DEPTH_COMPONENT24), ours = depth(GL14C.GL_DEPTH_COMPONENT24);
            int colour = GL11C.glGenTextures();
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, colour);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, WIDTH, HEIGHT, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, 0L);
            int target = GL30C.glGenFramebuffers(), copy = GL30C.glGenFramebuffers();
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
            GL11C.glViewport(0, 0, WIDTH, HEIGHT);
            GL11C.glEnable(GL11C.GL_DEPTH_TEST);
            GL11C.glDepthMask(true);
            for (int cleared : new int[] {gameDepth, farDepth, faces, scratch, empty, own, second, moved24, ours}) {
                attach(cleared, 0);
                GL11C.glClearDepth(1.0);
                GL11C.glClear(GL11C.GL_DEPTH_BUFFER_BIT);
            }
            // Far terrain: the bed and the bank, in its own depth; the same again as the faces' depth.
            for (int each : new int[] {farDepth, faces}) {
                attach(each, 0);
                GL11C.glDepthFunc(GL11C.GL_LESS);
                place(plain, view, far);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 6, count - 6);
            }
            // The water's floor laid into far terrain's depth.
            attach(farDepth, 0);
            GL11C.glDepthFunc(GL11C.GL_ALWAYS);
            place(deepen, view, far);
            matrix(deepen, "earth_GameProjection", game);
            uniform(deepen, "earth_GameSteps", STEPS);
            uniform(deepen, "earth_GameNear", GAME_NEAR);
            GL20C.glUniform2f(GL20C.glGetUniformLocation(deepen, "earth_NearFar"), FAR_NEAR, FarRenderer.depthFar());
            double[] gameLinear = FarPlainDepth.depthLinear(game), farLinear = FarPlainDepth.depthLinear(far);
            GL20C.glUniform2f(GL20C.glGetUniformLocation(deepen, "earth_GameDepthShift"),
                    (float) (1.0 + gameLinear[0]), (float) gameLinear[1]);
            textures(deepen, gameDepth, faces);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
            // The nearer of the game's depth and far terrain's, then copied as it is before the water.
            attach(scratch, 0);
            GL20C.glUseProgram(merge);
            matrix(merge, "earth_FarInverse", new Matrix4f(far).invert());
            matrix(merge, "earth_GameProjection", game);
            uniform(merge, "earth_GameSteps", STEPS);
            GL20C.glUniform4f(GL20C.glGetUniformLocation(merge, "earth_DepthShift"), (float) (1.0 + gameLinear[0]),
                    (float) gameLinear[1], (float) (1.0 + farLinear[0]), (float) farLinear[1]);
            textures(merge, gameDepth, farDepth);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, copy);
            GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL11C.GL_TEXTURE_2D, held, 0);
            GL20C.glDrawBuffers(GL11C.GL_NONE);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, copy);
            GL11C.glReadBuffer(GL11C.GL_NONE);
            assertEquals(GL30C.GL_FRAMEBUFFER_COMPLETE, GL30C.glCheckFramebufferStatus(GL30C.GL_DRAW_FRAMEBUFFER));
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, target);
            GL30C.glBlitFramebuffer(0, 0, WIDTH, HEIGHT, 0, 0, WIDTH, HEIGHT, GL11C.GL_DEPTH_BUFFER_BIT, GL11C.GL_NEAREST);
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
            before = read(held);
            // The water's colour, as FarRenderer draws it under a pack.
            attach(scratch, colour);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            GL11C.glDepthFunc(GL11C.GL_LESS);
            GL11C.glEnable(GL11C.GL_POLYGON_OFFSET_FILL);
            GL11C.glPolygonOffset(-0.01F, -2.0F);
            place(colouring, view, moved);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
            GL11C.glDisable(GL11C.GL_POLYGON_OFFSET_FILL);
            wet = drawn();
            after = read(scratch);

            // The water's own depth everywhere, then the old second draw, which leaves out what lies behind far terrain.
            for (int[] pass : new int[][] {{own, empty}, {second, farDepth}}) {
                attach(pass[0], 0);
                place(surface, view, game);
                surfaceUniforms(surface, game);
                textures(surface, gameDepth, pass[1]);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
            }
            truth = read(own);
            again = read(second);
            attach(moved24, 0);
            GL20C.glUseProgram(offsetDepth);
            uniform(offsetDepth, "earth_GameSteps", STEPS);
            textures(offsetDepth, scratch, held);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            offset = read(moved24);
            // As FarLod.endWater does under Photon.
            attach(ours, 0);
            textures(drawnSurface, scratch, held);
            place(drawnSurface, view, game);
            surfaceUniforms(drawnSurface, game);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
            GL20C.glUseProgram(drawnRest);
            uniform(drawnRest, "earth_GameSteps", STEPS);
            textures(drawnRest, scratch, held);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            kept = read(ours);

            // Water drawn afterwards on the same plane, as the near water and the zoom patch are.
            boolean[][] passes = new boolean[3][];
            int[] under = {second, moved24, ours};
            GL11C.glDepthFunc(GL11C.GL_LEQUAL);
            GL11C.glDepthMask(false);
            for (int i = 0; i < under.length; i++) {
                attach(under[i], colour);
                GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
                place(colouring, view, moved);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
                passes[i] = drawn();
            }
            GL11C.glDepthMask(true);
            int a = 0, o = 0, k = 0, lost = 0;
            for (int i = 0; i < PIXELS; i++) {
                if (passes[0][i]) a++;
                if (passes[1][i]) o++;
                if (passes[2][i]) k++;
                if (passes[0][i] && !passes[2][i]) lost++;
            }
            passAgain = a;
            passOffset = o;
            passKept = k;
            lostPasses = lost;
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());

            for (int texture : new int[] {gameDepth, farDepth, faces, scratch, held, empty, own, second, moved24, ours, colour})
                GL11C.glDeleteTextures(texture);
            GL30C.glDeleteFramebuffers(target);
            GL30C.glDeleteFramebuffers(copy);
            GL15C.glDeleteBuffers(buffer);
        }

        /** Blocks ahead of the camera that a stored depth stands for. */
        double distance(float depth) { return game.m32() / (2.0 * depth - 1.0 + game.m22()); }
    }

    private static void surfaceUniforms(int program, Matrix4f game) {
        matrix(program, "earth_GameProjection", game);
        uniform(program, "earth_GameSteps", STEPS);
        GL20C.glUniform2f(GL20C.glGetUniformLocation(program, "earth_NearFar"), FAR_NEAR, FarRenderer.depthFar());
    }

    private static boolean[] drawn() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(PIXELS * 4);
        GL11C.glReadPixels(0, 0, WIDTH, HEIGHT, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
        boolean[] drawn = new boolean[PIXELS];
        for (int i = 0; i < PIXELS; i++) drawn[i] = pixels.get(i * 4) != 0;
        return drawn;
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
        GL20C.glUseProgram(program);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE1);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, far);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, game);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "earth_Game"), 0);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "earth_Far"), 1);
    }

    private static float[] read(int depth) {
        attach(depth, 0);
        float[] values = new float[PIXELS];
        GL11C.glReadPixels(0, 0, WIDTH, HEIGHT, GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, values);
        return values;
    }
}
