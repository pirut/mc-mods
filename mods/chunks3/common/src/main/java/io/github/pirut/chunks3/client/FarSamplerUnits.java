package io.github.pirut.chunks3.client;

import java.nio.IntBuffer;
import java.util.BitSet;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.system.MemoryStack;

/**
 * The texture unit far terrain's block texture array is sampled from. OpenGL refuses every draw of a
 * program whose samplers of different types read one unit, and a shader pack's own {@code sampler2D}
 * (Complementary's {@code tex}) reads unit 0, where the array otherwise goes (mc-mods#218).
 */
final class FarSamplerUnits {
    private FarSamplerUnits() {}

    /**
     * {@code own} unless another sampler of the linked {@code program} reads that unit, else the highest
     * unit of the fragment stage that none reads: a pack's samplers are given units from the bottom up,
     * so this takes none of theirs. Every other sampler's unit must have been set already.
     */
    static int arrayUnit(int program, int arrayLocation, int own) {
        BitSet taken = new BitSet();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer size = stack.mallocInt(1), type = stack.mallocInt(1);
            int uniforms = GL20C.glGetProgrami(program, GL20C.GL_ACTIVE_UNIFORMS);
            for (int i = 0; i < uniforms; i++) {
                String name = GL20C.glGetActiveUniform(program, i, size, type);
                if (!sampler(type.get(0))) continue;
                String base = name.endsWith("[0]") ? name.substring(0, name.length() - 3) : name;
                for (int element = 0; element < size.get(0); element++) {
                    int location = GL20C.glGetUniformLocation(program, size.get(0) > 1 ? base + "[" + element + "]" : name);
                    if (location >= 0 && location != arrayLocation) taken.set(GL20C.glGetUniformi(program, location));
                }
            }
        }
        return free(taken, own, GL11C.glGetInteger(GL20C.GL_MAX_TEXTURE_IMAGE_UNITS));
    }

    /** {@code own} if not taken, else the highest free unit below {@code units}; {@code own} when all are. */
    static int free(BitSet taken, int own, int units) {
        if (!taken.get(own)) return own;
        int highest = taken.previousClearBit(units - 1);
        return highest < 0 ? own : highest;
    }

    /** Whether a uniform's GL type is a sampler: the 1.x to 3.x kinds, cube arrays and multisampled ones. */
    static boolean sampler(int type) {
        return type >= 0x8B5D && type <= 0x8B64 || type >= 0x8DC0 && type <= 0x8DC5 || type >= 0x8DC9 && type <= 0x8DD8
                || type >= 0x900C && type <= 0x900F || type >= 0x9108 && type <= 0x910D;
    }
}
