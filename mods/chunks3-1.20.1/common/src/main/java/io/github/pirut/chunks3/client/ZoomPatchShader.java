package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.Cubic;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;

/**
 * The zoom patch's own block shader: the game's block vertices (position, colour with the model's shading baked in,
 * texture, light, normal) drawn as rendertype_solid, cutout and translucent draw them, in far terrain's own depth and
 * projection (see {@link FarPlainDepth}), with far terrain's fog, haze and edge fade rather than the game's fog, and
 * the same test against the game's blocks far terrain makes ({@link FarShaders#BEHIND_BLOCKS}), so a patch kilometres
 * out never paints over a block near the player. Render thread only.
 */
final class ZoomPatchShader {
    /** The block vertex format's elements, at the attribute locations {@code VertexFormat#setupBufferState} gives them. */
    private static final String[] ATTRIBUTES = {"Position", "Color", "UV0", "UV2", "Normal"};

    static String vertex(String version) {
        return version + String.format(java.util.Locale.ROOT, "const float earth_HazeHeight = %.1f;\n", FarShaders.HAZE_HEIGHT) + """
                in vec3 Position;
                in vec4 Color;
                in vec2 UV0;
                in ivec2 UV2;
                in vec3 Normal;

                uniform mat4 earth_ModelView;
                uniform mat4 earth_Projection;
                uniform vec3 earth_Origin;
                uniform int earth_FogShape;
                uniform float earth_Edge;
                uniform sampler2D earth_Lightmap;

                out vec4 earth_colour;
                out vec2 earth_uv;
                out float earth_distance;
                out float earth_edge;
                out vec3 earth_position;

                void main() {
                    vec3 position = Position + earth_Origin;
                    gl_Position = earth_Projection * earth_ModelView * vec4(position, 1.0);
                    earth_distance = earth_FogShape == 0 ? length(position) : max(length(position.xz), abs(position.y));
                    float rise = position.y / earth_HazeHeight;
                    if (rise > 0.01) earth_distance *= (1.0 - exp(-rise)) / rise;
                    earth_edge = smoothstep(0.8 * earth_Edge, earth_Edge, length(position.xz));
                    earth_colour = Color * texture(earth_Lightmap, clamp(vec2(UV2) / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
                    earth_uv = UV0;
                    earth_position = position;
                }
                """;
    }

    static String fragment(String version, boolean atmosphere) {
        return version + (atmosphere ? "#define EARTH_ATMOSPHERE\n" : "") + FarShaders.BEHIND_BLOCKS + """
                uniform sampler2D earth_Atlas;
                uniform vec4 earth_ColorModulator;
                uniform float earth_FogStart;
                uniform float earth_FogEnd;
                uniform vec4 earth_FogColor;
                uniform float earth_AlphaCut;
                uniform float earth_Opaque;
                uniform float earth_Atmosphere;

                in vec4 earth_colour;
                in vec2 earth_uv;
                in float earth_distance;
                in float earth_edge;
                in vec3 earth_position;

                out vec4 earth_fragColor;

                void main() {
                    earth_behindBlocks();
                    vec4 colour = texture(earth_Atlas, earth_uv) * earth_colour * earth_ColorModulator;
                    if (colour.a < earth_AlphaCut) discard;
                    float fog = earth_distance <= earth_FogStart ? 0.0
                            : earth_distance < earth_FogEnd ? smoothstep(earth_FogStart, earth_FogEnd, earth_distance) : 1.0;
                    fog = max(fog, earth_edge);
                #ifdef EARTH_ATMOSPHERE
                    fog = max(fog, earth_Atmosphere * (1.0 - exp(-length(earth_position) / 18000.0)) * 0.65);
                #endif
                    if (fog > 0.0) colour.rgb = mix(colour.rgb, earth_FogColor.rgb, fog * earth_FogColor.a);
                    earth_fragColor = vec4(colour.rgb, earth_Opaque > 0.5 ? 1.0 : colour.a);
                }
                """;
    }

    private int program;
    private boolean failed;
    private final Object2IntOpenHashMap<String> locations = new Object2IntOpenHashMap<>();

    /** The program, built the first time; 0 when it does not build (the patch is then off, and says so). */
    int program() {
        if (program == 0 && !failed) {
            try {
                String version = FarGpu.glslVersion();
                program = link(vertex(version), fragment(version, FarAtmosphere.ENABLED));
            } catch (IllegalStateException failure) {
                failed = true;
                Cubic.LOGGER.warn("The zoom patch's shader failed to build; zoomed views stay far terrain", failure);
            }
        }
        return program;
    }

    boolean failed() { return failed; }

    int location(String name) {
        int at = locations.getOrDefault(name, Integer.MIN_VALUE);
        if (at == Integer.MIN_VALUE) {
            at = GL20C.glGetUniformLocation(program, name);
            locations.put(name, at);
        }
        return at;
    }

    /** Links with the block format's attributes at the places the vertex arrays put them. */
    private static int link(String vertexSource, String fragmentSource) {
        int vertex = compile(GL20C.GL_VERTEX_SHADER, vertexSource);
        int fragment;
        try { fragment = compile(GL20C.GL_FRAGMENT_SHADER, fragmentSource); }
        catch (IllegalStateException failure) { GL20C.glDeleteShader(vertex); throw failure; }
        int program = GL20C.glCreateProgram();
        GL20C.glAttachShader(program, vertex);
        GL20C.glAttachShader(program, fragment);
        for (int i = 0; i < ATTRIBUTES.length; i++) GL20C.glBindAttribLocation(program, i, ATTRIBUTES[i]);
        GL20C.glLinkProgram(program);
        GL20C.glDetachShader(program, vertex);
        GL20C.glDetachShader(program, fragment);
        GL20C.glDeleteShader(vertex);
        GL20C.glDeleteShader(fragment);
        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == GL11C.GL_FALSE) {
            String log = GL20C.glGetProgramInfoLog(program);
            GL20C.glDeleteProgram(program);
            throw new IllegalStateException("Could not link the zoom patch shader: " + log);
        }
        return program;
    }

    private static int compile(int type, String source) {
        int shader = GL20C.glCreateShader(type);
        GL20C.glShaderSource(shader, source);
        GL20C.glCompileShader(shader);
        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == GL11C.GL_FALSE) {
            String log = GL20C.glGetShaderInfoLog(shader);
            GL20C.glDeleteShader(shader);
            throw new IllegalStateException("Could not compile the zoom patch shader: " + log);
        }
        return shader;
    }

    void close() {
        if (program != 0) GL20C.glDeleteProgram(program);
        program = 0;
        locations.clear();
    }
}
