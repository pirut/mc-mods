package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.FarCurve;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Locale;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;

/**
 * The zoom patch's own block shader (without a shader pack): the game's block vertices (position, colour with the
 * model's shading baked in, texture, light, normal) drawn as rendertype_solid, cutout and translucent draw them, with:
 * <ul>
 *   <li>Per-vertex {@code earth_Curvature} drop ({@link FarCurve} math), eliminating flat tile-step seams.</li>
 *   <li>Matching analytical Rayleigh + Mie aerial perspective ({@code earth_Haze}, {@code earth_Sun},
 *       {@code earth_FogColor}, pre-curvature {@code earth_worldY}, smooth horizon blend) so zoomed real blocks blend
 *       invisibly into surrounding far terrain.</li>
 *   <li>{@code earth_VerticalView} clip planes and dither fade for Axis Mundi / vertical views.</li>
 *   <li>Optional {@link FarShaders#BEHIND_BLOCKS} test ({@code earth_UseBehindBlocks}) when drawn in
 *       {@link FarPlainDepth}.</li>
 * </ul>
 * Render thread only.
 */
final class ZoomPatchShader {
    /** The block vertex format's elements, at the attribute locations {@code VertexFormat#setupBufferState} gives them. */
    private static final String[] ATTRIBUTES = {"Position", "Color", "UV0", "UV2", "Normal"};

    static String vertex(String version) {
        return version + String.format(Locale.ROOT,
                "const float earth_HazeHeight = %.1f;\nconst float earth_Flat = %.1f;\n",
                FarShaders.HAZE_HEIGHT, FarCurve.FLAT) + """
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
                uniform float earth_Curvature;
                uniform vec4 earth_VerticalView;
                uniform sampler2D earth_Lightmap;

                out vec4 earth_colour;
                out vec2 earth_uv;
                out float earth_distance;
                out float earth_edge;
                out vec3 earth_position;
                out float earth_worldY;

                void main() {
                    vec3 position = Position + earth_Origin;
                    gl_ClipDistance[0] = position.y - earth_VerticalView.x;
                    gl_ClipDistance[1] = earth_VerticalView.w - position.y;
                    earth_worldY = position.y;
                    float flatDist = max(0.0, length(position.xz) - earth_Flat);
                    position.y -= earth_Curvature * flatDist * flatDist;
                    gl_Position = earth_Projection * earth_ModelView * vec4(position, 1.0);
                    earth_distance = earth_FogShape == 0 ? length(position) : max(length(position.xz), abs(position.y));
                    float rise = earth_worldY / earth_HazeHeight;
                    if (rise > 0.01) earth_distance *= (1.0 - exp(-rise)) / rise;
                    earth_edge = smoothstep(0.8 * earth_Edge, earth_Edge, length(position.xz));
                    earth_colour = Color * texture(earth_Lightmap, clamp(vec2(UV2) / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
                    earth_uv = UV0;
                    earth_position = position;
                }
                """;
    }

    static String fragment(String version, boolean atmosphere) {
        return version + (atmosphere ? "#define EARTH_ATMOSPHERE\n" : "")
                + String.format(Locale.ROOT, "const float earth_HazeHeight = %.1f;\n", FarShaders.HAZE_HEIGHT)
                + FarShaders.BEHIND_BLOCKS + """
                uniform sampler2D earth_Atlas;
                uniform vec4 earth_ColorModulator;
                uniform float earth_FogStart;
                uniform float earth_FogEnd;
                uniform vec4 earth_FogColor;
                uniform float earth_AlphaCut;
                uniform float earth_Opaque;
                uniform float earth_Atmosphere;
                uniform float earth_Haze;
                uniform vec4 earth_Sun;
                uniform vec4 earth_VerticalView;
                uniform int earth_UseBehindBlocks;

                in vec4 earth_colour;
                in vec2 earth_uv;
                in float earth_distance;
                in float earth_edge;
                in vec3 earth_position;
                in float earth_worldY;

                out vec4 earth_fragColor;

                float earth_verticalFade() {
                    float below = clamp((earth_worldY - earth_VerticalView.x) / max(earth_VerticalView.y - earth_VerticalView.x, 0.001), 0.0, 1.0);
                    float above = clamp((earth_VerticalView.w - earth_worldY) / max(earth_VerticalView.w - earth_VerticalView.z, 0.001), 0.0, 1.0);
                    float seen = min(below, above);
                    if (seen >= 1.0) return 1.0;
                    if (seen <= 0.0) discard;
                    float fade = seen * seen * (3.0 - 2.0 * seen);
                    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
                    if (dither >= fade) discard;
                    return fade;
                }

                void main() {
                    if (earth_UseBehindBlocks != 0) earth_behindBlocks();
                    vec4 colour = texture(earth_Atlas, earth_uv) * earth_colour * earth_ColorModulator;
                    if (colour.a < earth_AlphaCut) discard;
                    float fog = earth_distance <= earth_FogStart ? 0.0
                            : earth_distance < earth_FogEnd ? smoothstep(earth_FogStart, earth_FogEnd, earth_distance) : 1.0;
                    fog = max(fog, earth_edge);
                    vec3 fogTarget = earth_FogColor.rgb;
                    if (earth_Haze > 0.0) {
                        // Stratified lower-atmosphere optical path using pre-curvature world Y, matching far terrain.
                        float above = max(-earth_worldY, 0.0) / earth_HazeHeight;
                        float hazed = earth_distance * (above > 0.01 ? (1.0 - exp(-above)) / above : 1.0);
                        float rayleigh = 0.3 * (1.0 - exp(-hazed / 5000.0));
                        float horizon = 0.5 * (1.0 - exp(-hazed * earth_Haze));
                        float aerial = clamp(rayleigh + horizon, 0.0, 1.0);
                        // Analytical Rayleigh scatter + Henyey-Greenstein Mie forward sun glow, smoothly converging to earth_FogColor.
                        float dist = length(earth_position);
                        vec3 viewDir = dist > 1.0e-4 ? earth_position / dist : vec3(0.0, 0.0, 1.0);
                        float cosTheta = dot(viewDir, earth_Sun.xyz);
                        float dayFactor = smoothstep(0.35, 0.9, earth_Sun.w);
                        const float g = 0.76;
                        float denom = max(1.0 + g * g - 2.0 * g * cosTheta, 0.05);
                        float miePhase = (1.0 - g * g) / (4.0 * 3.14159265 * denom * sqrt(denom));
                        float mieAmount = clamp(miePhase * 0.14 * dayFactor * (1.0 - exp(-hazed / 8000.0)), 0.0, 0.25);
                        vec3 rayleighColor = mix(earth_FogColor.rgb, earth_FogColor.rgb * vec3(0.92, 0.97, 1.06), 0.35 * dayFactor * (1.0 - horizon));
                        vec3 mieColor = mix(vec3(1.0, 0.82, 0.62), vec3(1.0, 0.96, 0.88), clamp(earth_Sun.y * 2.0, 0.0, 1.0));
                        vec3 scatterColor = mix(rayleighColor, mieColor, mieAmount);
                        fog = max(fog, aerial);
                        fogTarget = mix(scatterColor, earth_FogColor.rgb, smoothstep(0.55, 0.95, fog));
                    }
                #ifdef EARTH_ATMOSPHERE
                    fog = max(fog, earth_Atmosphere * (1.0 - exp(-length(earth_position) / 18000.0)) * 0.65);
                #endif
                    float viewFade = earth_verticalFade();
                    if (viewFade < 1.0) fog = max(fog, 1.0 - viewFade);
                    if (fog > 0.0) colour.rgb = mix(colour.rgb, fogTarget, clamp(fog, 0.0, 1.0) * earth_FogColor.a);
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
