#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

// The game's terrain vertex shader (rendertype_solid and the other block layers), with the heights shown cut by
// two clip planes: whatever lies wholly where nothing shows is never drawn, so it hides nothing behind it.

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 ChunkOffset;
uniform int FogShape;
// The heights shown, from the camera: hidden below x, shown from y to z, hidden above w.
uniform vec4 VerticalView;
uniform vec4 PortalPlane;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out float height;
out float portalDistance;

void main() {
    vec3 pos = Position + ChunkOffset;
    portalDistance = dot(PortalPlane, vec4(pos, 1.0));
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    gl_ClipDistance[0] = pos.y - VerticalView.x;
    gl_ClipDistance[1] = VerticalView.w - pos.y;

    vertexDistance = fog_distance(pos, FogShape);
    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
    height = pos.y;
}
