package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.systems.RenderSystem;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

/**
 * mc-mods#218 on the real driver, in a hidden window on an OpenGL 4.1 context as on macOS, with
 * {@code EARTH_GL_TESTS=1}: far terrain's pack program with a pack that samples its own {@code tex}.
 */
@EnabledIfEnvironmentVariable(named = "EARTH_GL_TESTS", matches = "1")
class FarSamplerUnitsGlTest {
    private static long window;

    @BeforeAll static void open() {
        assertTrue(GLFW.glfwInit());
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 1);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        window = GLFW.glfwCreateWindow(16, 16, "Far terrain sampler units", 0, 0);
        assertNotEquals(0, window);
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        if (!RenderSystem.isOnRenderThread()) RenderSystem.initRenderThread();
        System.out.println("SAMPLER_UNITS_GPU " + GL11C.glGetString(GL11C.GL_RENDERER) + " / " + GL11C.glGetString(GL11C.GL_VERSION));
    }

    @AfterAll static void close() {
        GL.setCapabilities(null);
        if (window != 0) GLFW.glfwDestroyWindow(window);
        GLFW.glfwTerminate();
    }

    @Test void aPacksOwnTextureNoLongerGetsFarDrawsRejected() {
        String header = "#version 330 core\n" + FarShaders.TEX_ARRAY;
        String patch = """
                uniform sampler2D tex;
                layout(location = 0) out vec4 colour;
                void voxy_emitFragment(VoxyFragmentParameters parameters) {
                    colour = parameters.sampledColour * texture(tex, vec2(0.5));
                }
                """;
        int program = GlShaders.link(FarShaders.packVertex(header, null), FarShaders.packFragment(header, patch, false), "pack with tex");
        GL20C.glUseProgram(program);
        // As FarGpu sets its own samplers; the pack's "tex" stays on unit 0, where Iris leaves it.
        String[] names = {"earth_Quads", "earth_Looks", "earth_Columns", "earth_Lightmap"};
        int[] units = {3, 4, 5, 2};
        for (int i = 0; i < names.length; i++) GL20C.glUniform1i(GL20C.glGetUniformLocation(program, names[i]), units[i]);
        int array = GL20C.glGetUniformLocation(program, "earth_Textures");
        assertTrue(array >= 0 && GL20C.glGetUniformLocation(program, "tex") >= 0, "both samplers are live");
        int vao = GL30C.glGenVertexArrays();
        GL30C.glBindVertexArray(vao);
        while (GL11C.glGetError() != GL11C.GL_NO_ERROR) continue;

        GL20C.glUniform1i(array, 0);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        assertEquals(GL11C.GL_INVALID_OPERATION, GL11C.glGetError(), "the bug: the array beside the pack's tex on unit 0");

        int unit = FarSamplerUnits.arrayUnit(program, array, 0);
        assertTrue(unit > 7 && unit < GL11C.glGetInteger(GL20C.GL_MAX_TEXTURE_IMAGE_UNITS), "unit " + unit);
        GL20C.glUniform1i(array, unit);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());

        GL30C.glDeleteVertexArrays(vao);
        GL20C.glUseProgram(0);
        GL20C.glDeleteProgram(program);
    }
}
