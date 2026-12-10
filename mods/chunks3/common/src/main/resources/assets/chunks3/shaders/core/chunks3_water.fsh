#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec4 VerticalView;
// Non-zero when far haze/scattering is enabled; carries 2.5 / edge as a fallback density scale.
uniform float EarthHaze;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float height;
in vec3 earthFrom;
in vec3 earthNormal;
#ifdef EARTH_PATCH_MASK
in vec3 earthPosition;
uniform ivec4 EarthPatchInfo;
uniform isampler2D EarthPatchMask;
#endif

out vec4 fragColor;

float earth_waterHash(vec2 p) {
    vec2 q = fract(p * vec2(0.1031, 0.1030));
    q += dot(q, q.yx + 33.33);
    return fract((q.x + q.y) * q.x);
}

// Smooth 2D value noise for scrolling procedural ocean/lake wave ripples.
float earth_waveNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = earth_waterHash(i);
    float b = earth_waterHash(i + vec2(1.0, 0.0));
    float c = earth_waterHash(i + vec2(0.0, 1.0));
    float d = earth_waterHash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float earth_waveHeight(vec2 xz, float t) {
    vec2 p1 = xz * 0.28 + vec2(t * 0.45, t * 0.28);
    vec2 p2 = xz * 0.075 - vec2(t * 0.22, -t * 0.34);
    return earth_waveNoise(p1) * 0.55 + earth_waveNoise(p2) * 0.45;
}

void main() {
#ifdef EARTH_PATCH_MASK
    if (EarthPatchInfo.z > 0) {
        vec3 p = earthPosition - vec3(0.0, 0.05, 0.0);
        ivec2 cell = ivec2(floor(p.x * 0.0625), floor(p.z * 0.0625));
        if (cell.x >= 0 && cell.y >= 0 && cell.x < EarthPatchInfo.z && cell.y < EarthPatchInfo.z) {
            ivec2 rg = texelFetch(EarthPatchMask, cell, 0).rg;
            if (rg.x != 0 || rg.y != 0) {
                float minY = float(rg.x - 16384) * 16.0;
                float maxY = float(rg.y - 16384) * 16.0;
                if (p.y >= minY && p.y <= maxY) discard;
            }
        }
    }
#endif
#ifdef EARTH_WATER_RUNTIME
    if (EarthPrecise != 0) {
        float blocks = texelFetch(EarthBlocks, ivec2(gl_FragCoord.xy), 0).r;
        if (blocks < 1.0) {
            vec2 size = vec2(textureSize(EarthBlocks, 0));
            vec4 view = EarthFarInverse * vec4(vec3(gl_FragCoord.xy / size, gl_FragCoord.z) * 2.0 - 1.0, 1.0);
            vec4 clip = EarthGameProjection * vec4(view.xyz / view.w, 1.0);
            float gameDepth = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 1.0);
            float stepMargin = EarthGameSteps > 0.0 ? 1.5 / EarthGameSteps : 0.0;
            if (gameDepth >= blocks + stepMargin) discard;
        }
    }
    vec4 sun = EarthSun;
    float waveTime = EarthTime;
    vec2 worldXZ = EarthCamera.xz + earthFrom.xz;
    float camAlt = EarthCamera.y;
    float farEdge = EarthEdge;
    float atmo = EarthAtmosphere;
    vec4 spriteBounds = EarthWaterSprite;
#else
    vec4 sun = vec4(0.35, 0.88, 0.32, 0.85);
    float waveTime = 0.0;
    vec2 worldXZ = earthFrom.xz;
    float camAlt = 64.0;
    float farEdge = EarthHaze > 0.0 ? 2.5 / EarthHaze : 8192.0;
    float atmo = 0.0;
    vec4 spriteBounds = vec4(0.0);
#endif

    float dist = length(earthFrom);
    vec3 viewDir = dist > 0.001 ? (-earthFrom / dist) : vec3(0.0, 1.0, 0.0);

    // World-space tiled water sprite near the player, smoothly transitioning out before atlas aliasing begins.
    vec4 baseSample;
    if (spriteBounds.z > spriteBounds.x) {
        float texWeight = 1.0 - smoothstep(72.0, 220.0, dist);
        if (texWeight > 0.01) {
            vec2 tileUv = fract(worldXZ + vec2(waveTime * 0.06, waveTime * 0.04));
            vec2 uv = mix(spriteBounds.xy, spriteBounds.zw, tileUv);
            vec4 tiled = texture(Sampler0, uv);
            baseSample = vec4(mix(vec3(0.88, 0.91, 0.95), tiled.rgb, texWeight), 1.0);
        } else {
            baseSample = vec4(0.88, 0.91, 0.95, 1.0);
        }
    } else {
        baseSample = texture(Sampler0, texCoord0);
    }

    vec3 baseWater = baseSample.rgb * vertexColor.rgb * ColorModulator.rgb;

    // Beer-Lambert depth absorption decoded from the quantized vertex alpha (0..32 m water column depth).
    float depthNorm = clamp((vertexColor.a - 0.58) / 0.41, 0.0, 1.0);
    float waterDepth = depthNorm * depthNorm * 32.0;
    vec3 transmittance = exp(-waterDepth * vec3(0.28, 0.10, 0.052));
    vec3 shallowTint = baseWater * vec3(1.12, 1.24, 1.18);
    vec3 deepTint = baseWater * vec3(0.40, 0.62, 0.90);
    vec3 waterBody = mix(deepTint, shallowTint, clamp(transmittance.g * 0.82 + 0.18, 0.0, 1.0));
    float baseAlpha = clamp(1.0 - transmittance.r * 0.44, 0.56, 0.985) * ColorModulator.a;

    // Distance-attenuated 2-octave procedural wave normals on horizontal water surfaces.
    vec3 N = normalize(length(earthNormal) > 0.1 ? earthNormal : vec3(0.0, 1.0, 0.0));
    float dayFactor = smoothstep(-0.12, 0.20, sun.w);
    float twilight = exp(-sun.w * sun.w * 24.0);
    if (N.y > 0.5) {
        float eps = mix(0.18, 1.6, smoothstep(60.0, 1800.0, dist));
        float h0 = earth_waveHeight(worldXZ, waveTime);
        float hx = earth_waveHeight(worldXZ + vec2(eps, 0.0), waveTime);
        float hz = earth_waveHeight(worldXZ + vec2(0.0, eps), waveTime);
        float waveAmp = (1.0 - smoothstep(180.0, 3200.0, dist)) * 0.16
                + (1.0 - smoothstep(1800.0, 12000.0, dist)) * 0.045;
        N = normalize(vec3((h0 - hx) / eps * waveAmp, 1.0, (h0 - hz) / eps * waveAmp));
    }

    // Schlick Fresnel sky reflection.
    float ndv = clamp(dot(N, viewDir), 0.0, 1.0);
    float fresnel = 0.03 + 0.97 * pow(1.0 - ndv, 4.5);
    vec3 zenithSky = mix(FogColor.rgb * 0.60 + vec3(0.03, 0.06, 0.14),
            mix(FogColor.rgb * 0.55 + vec3(0.16, 0.34, 0.62), vec3(0.55, 0.36, 0.34), twilight * 0.55), dayFactor);
    vec3 horizonSky = mix(FogColor.rgb, mix(FogColor.rgb * 1.02, vec3(1.05, 0.64, 0.36), twilight * 0.65), dayFactor);
    vec3 skyReflect = mix(zenithSky, horizonSky, pow(1.0 - ndv, 1.6));
    vec3 waterRgb = mix(waterBody, skyReflect, fresnel * 0.78);
    float waterAlpha = clamp(mix(baseAlpha, 0.985, fresnel * 0.85), 0.55, 0.99);

    // GGX sun / moon specular glint.
    vec3 L = sun.xyz;
    float ndl = max(dot(N, L), 0.0);
    if (ndl > 0.001 && L.y > 0.01) {
        vec3 H = normalize(L + viewDir);
        float ndh = max(dot(N, H), 0.0);
        float rough = mix(0.09, 0.22, smoothstep(120.0, 3000.0, dist));
        float a = rough * rough;
        float a2 = a * a;
        float denom = ndh * ndh * (a2 - 1.0) + 1.0;
        float ggx = a2 / max(3.14159265 * denom * denom, 0.0001);
        float specVis = smoothstep(0.01, 0.16, L.y) * ndl;
        vec3 glintCol = mix(vec3(0.55, 0.70, 1.0),
                mix(vec3(1.15, 1.08, 0.95), vec3(1.55, 0.78, 0.32), twilight), dayFactor);
        waterRgb += glintCol * min(ggx * 0.065 * specVis * mix(0.32, 1.0, dayFactor), 1.35);
    }

    // Matching analytical Rayleigh + Mie aerial perspective using pre-curvature world Y (`height`).
    float fog = vertexDistance <= FogStart ? 0.0
            : vertexDistance < FogEnd ? smoothstep(FogStart, FogEnd, vertexDistance) : 1.0;
    if (atmo > 0.0) {
        fog = max(fog, atmo * (1.0 - exp(-dist / 18000.0)) * 0.65);
    }
    if (EarthHaze > 0.0 && dist > 1.0) {
        vec3 rayDir = earthFrom / dist;
        float camH = max(camAlt - 62.0, 0.0);
        float fragH = max(camAlt + height - 62.0, 0.0);
        float avgH = 0.5 * (camH + fragH);
        float dH = abs(fragH - camH);
        float rayleighPath = dist * exp(-avgH / 8000.0) * (dH > 80.0 ? (1.0 - exp(-dH / 8000.0)) / (dH / 8000.0) : 1.0);
        float miePath = dist * exp(-min(camH, fragH) / 1200.0) * (dH > 40.0 ? (1.0 - exp(-dH / 1200.0)) / (dH / 1200.0) : 1.0);
        float edgeScale = clamp(12000.0 / max(farEdge, 1024.0), 0.35, 2.2);
        vec3 betaR = vec3(0.000018, 0.000042, 0.000095) * edgeScale;
        float betaM = 0.000032 * edgeScale;
        vec3 tau = betaR * rayleighPath + vec3(betaM * miePath);
        vec3 airTrans = exp(-tau);
        float cosTheta = dot(rayDir, sun.xyz);
        float g = 0.72;
        float g2 = g * g;
        float miePhase = (1.0 - g2) / max(12.5663706 * pow(max(1.0 + g2 - 2.0 * g * cosTheta, 0.05), 1.5), 0.05);
        float rayleighPhase = 0.75 * (1.0 + cosTheta * cosTheta);
        vec3 rayleighCol = mix(FogColor.rgb * 0.65 + vec3(0.04, 0.07, 0.14),
                mix(FogColor.rgb * 0.55 + vec3(0.18, 0.34, 0.58), vec3(0.55, 0.36, 0.34), twilight * 0.55), dayFactor);
        vec3 mieCol = mix(FogColor.rgb * 0.8, mix(vec3(0.95, 0.90, 0.80), vec3(1.15, 0.62, 0.30), twilight), dayFactor);
        vec3 scatterTint = (betaR * rayleighPhase * rayleighCol + vec3(betaM * min(miePhase * 0.65, 1.8)) * mieCol)
                / max(betaR + vec3(betaM), vec3(1e-7));
        vec3 scattered = waterRgb * airTrans + scatterTint * (vec3(1.0) - airTrans);
        float horizon = max(fog, smoothstep(0.82 * farEdge, farEdge, length(earthFrom.xz)));
        waterRgb = mix(scattered, FogColor.rgb, horizon * FogColor.a);
    } else if (fog > 0.0) {
        waterRgb = mix(waterRgb, FogColor.rgb, fog * FogColor.a);
    }

    vec4 color = vec4(waterRgb, waterAlpha);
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
