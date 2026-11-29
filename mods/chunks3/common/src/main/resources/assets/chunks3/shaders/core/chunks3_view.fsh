#version 150

#moj_import <fog.glsl>

// The game's terrain fragment shaders in one: a layer's cutout is a uniform. Terrain partly shown by the vertical
// view fades into the fog colour.

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec4 VerticalView;
// Alpha below which a pixel is cut out: 0.5 for cutout_mipped, 0.1 for cutout and tripwire, 0 for none.
uniform float AlphaCutout;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float height;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < AlphaCutout) {
        discard;
    }
    color = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
    float below = clamp((height - VerticalView.x) / max(VerticalView.y - VerticalView.x, 0.001), 0.0, 1.0);
    float above = clamp((VerticalView.w - height) / max(VerticalView.w - VerticalView.z, 0.001), 0.0, 1.0);
    fragColor = vec4(mix(color.rgb, FogColor.rgb, (1.0 - min(below, above)) * FogColor.a), color.a);
}
