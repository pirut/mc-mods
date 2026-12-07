#version 150

#moj_import <fog.glsl>

// The game's terrain fragment shaders in one: a layer's cutout and translucency are uniforms. Terrain partly shown by
// the vertical view fades both colour into the fog and coverage into the background behind it (interleaved gradient
// noise dither for opaque/cutout layers, smooth alpha scaling for translucent layers).

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec4 VerticalView;
// Alpha below which a pixel is cut out: 0.5 for cutout_mipped, 0.1 for cutout and tripwire, 0 for none.
uniform float AlphaCutout;
// 1.0 for translucent layers (alpha-blended water, glass), 0.0 for opaque and cutout layers (dithered coverage).
uniform float Translucent;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float height;
in float portalDistance;

out vec4 fragColor;

void main() {
    if (portalDistance < 0.0) discard;
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < AlphaCutout) {
        discard;
    }
    color = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
    float below = clamp((height - VerticalView.x) / max(VerticalView.y - VerticalView.x, 0.001), 0.0, 1.0);
    float above = clamp((VerticalView.w - height) / max(VerticalView.w - VerticalView.z, 0.001), 0.0, 1.0);
    float seen = min(below, above);
    if (seen < 1.0) {
        if (seen <= 0.0) {
            discard;
        }
        float fade = seen * seen * (3.0 - 2.0 * seen);
        color.rgb = mix(color.rgb, FogColor.rgb, (1.0 - fade) * FogColor.a);
        if (Translucent > 0.5) {
            color.a *= fade;
            if (color.a <= 0.001) {
                discard;
            }
        } else {
            float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
            if (dither >= fade) {
                discard;
            }
        }
    }
    fragColor = color;
}
