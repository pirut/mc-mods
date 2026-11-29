#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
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
    fragColor = vec4(mix(color.rgb, FogColor.rgb, fog * FogColor.a), color.a);
}
