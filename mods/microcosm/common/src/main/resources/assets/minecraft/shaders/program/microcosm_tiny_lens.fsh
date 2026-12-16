#version 150

// Microcosm: the eye of a small player. Far things go soft (a macro lens), pale into the air between, and, if asked
// for, the edges of the picture bend and darken. See client/TinyLens.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;

uniform vec2 InSize;
uniform float DepthA;
uniform float DepthB;
uniform float Soft;
uniform float SharpTo;
uniform float SoftBy;
uniform float Haze;
uniform float HazeFrom;
uniform float HazeBy;
uniform float AirR;
uniform float AirG;
uniform float AirB;
uniform float Edge;

in vec2 texCoord;
in vec2 oneTexel;

out vec4 fragColor;

const int TAPS = 16;
// The widest a point is smeared, as a part of the picture's height.
const float WIDEST = 0.0075;
const float TURN = 2.39996323;

// How far off the point drawn here is, in blocks.
float away(float depth) {
    return DepthB / (depth * 2.0 - 1.0 + DepthA);
}

float soft(float far) {
    return Soft * smoothstep(SharpTo, SoftBy, far);
}

void main() {
    vec2 uv = texCoord;
    vec2 fromMiddle = uv * 2.0 - 1.0;
    float out2 = dot(fromMiddle, fromMiddle);
    if (Edge > 0.0) {
        // The middle of the picture swells and its edges are drawn in, as a wide lens bends them.
        float bend = 0.07 * Edge;
        uv = fromMiddle * (1.0 + bend * out2) / (1.0 + bend * 2.0) * 0.5 + 0.5;
    }

    float depth = texture(DepthSampler, uv).r;
    float far = away(depth);
    vec3 colour = texture(DiffuseSampler, uv).rgb;

    float mine = soft(far);
    float radius = mine * WIDEST * InSize.y;
    if (radius > 0.6) {
        float weight = 1.0;
        for (int i = 0; i < TAPS; i++) {
            float turn = float(i) * TURN;
            vec2 at = uv + vec2(cos(turn), sin(turn)) * sqrt((float(i) + 0.5) / float(TAPS)) * radius * oneTexel;
            // What is nearer and sharp keeps its edge: it does not smear into the soft behind it.
            float w = clamp(soft(away(texture(DepthSampler, at).r)) / mine, 0.0, 1.0);
            colour += texture(DiffuseSampler, at).rgb * w;
            weight += w;
        }
        colour /= weight;
    }

    // The sky is the air itself; everything else pales towards it with distance.
    if (Haze > 0.0 && depth < 1.0) {
        colour = mix(colour, vec3(AirR, AirG, AirB), Haze * smoothstep(HazeFrom, HazeBy, far));
    }

    if (Edge > 0.0) {
        colour *= 1.0 - 0.38 * Edge * smoothstep(0.55, 2.0, out2);
    }

    fragColor = vec4(colour, 1.0);
}
