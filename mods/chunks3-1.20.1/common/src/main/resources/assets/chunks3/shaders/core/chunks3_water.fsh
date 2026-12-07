#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec4 VerticalView;
// The far haze's density per block, as far ground's (see FarShaders' earth_Haze); 0 for none.
uniform float EarthHaze;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float height;
in vec3 earthFrom;
#ifdef EARTH_PATCH_MASK
in vec3 earthPosition;

// A zoom patch's tiles whose water it draws itself (see ZoomMask): far water inside them is left out. Set by hand
// after the shader is applied; compiled in only with zoom cubes on.
uniform int EarthPatchCount;
uniform vec4 EarthPatchBounds;
uniform vec4 EarthPatchTiles[64];
#endif

out vec4 fragColor;

void main() {
#ifdef EARTH_PATCH_MASK
    if (EarthPatchCount > 0) {
        vec3 p = earthPosition;
        if (p.x >= EarthPatchBounds.x && p.z >= EarthPatchBounds.y && p.x <= EarthPatchBounds.z && p.z <= EarthPatchBounds.w) {
            for (int i = 0; i < EarthPatchCount; i++) {
                vec4 tile = EarthPatchTiles[i];
                if (p.x >= tile.x && p.x <= tile.x + 16.0 && p.z >= tile.y && p.z <= tile.y + 16.0 && p.y >= tile.z && p.y <= tile.w) discard;
            }
        }
    }
#endif
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    float fog = vertexDistance <= FogStart ? 0.0 : vertexDistance < FogEnd ? smoothstep(FogStart, FogEnd, vertexDistance) : 1.0;
    if (EarthHaze > 0.0) {
        // The haze lies in the low air: a line of sight down from high above crosses less of it.
        float rise = max(-height, 0.0) / 1000.0;
        float hazed = length(earthFrom) * (rise > 0.01 ? (1.0 - exp(-rise)) / rise : 1.0);
        fog = max(fog, 0.3 * (1.0 - exp(-hazed / 5000.0)) + 0.5 * (1.0 - exp(-hazed * EarthHaze)));
    }
    color.rgb = mix(color.rgb, FogColor.rgb, fog * FogColor.a);
    float below = clamp((height - VerticalView.x) / max(VerticalView.y - VerticalView.x, 0.001), 0.0, 1.0);
    float above = clamp((VerticalView.w - height) / max(VerticalView.w - VerticalView.z, 0.001), 0.0, 1.0);
    float seen = min(below, above);
    if (seen < 1.0) {
        if (seen <= 0.0) {
            discard;
        }
        float fade = seen * seen * (3.0 - 2.0 * seen);
        color.rgb = mix(color.rgb, FogColor.rgb, (1.0 - fade) * FogColor.a);
        color.a *= fade;
        if (color.a <= 0.001) {
            discard;
        }
    }
    fragColor = color;
}
