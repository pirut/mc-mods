#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec4 VerticalView;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float height;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    float fog = vertexDistance <= FogStart ? 0.0 : vertexDistance < FogEnd ? smoothstep(FogStart, FogEnd, vertexDistance) : 1.0;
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
