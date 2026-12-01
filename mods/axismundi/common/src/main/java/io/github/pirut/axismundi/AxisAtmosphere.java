package io.github.pirut.axismundi;

/**
 * The client look of each band, as plain math so it can be unit tested (no client classes here).
 *
 * <p>Inside the Nether and End bands the client uses vanilla's own {@code NetherEffects} and
 * {@code EndEffects}. The transition bands blend between those looks and the Overworld's by camera Y:
 * <ul>
 *   <li>Lower transition ({@code -272..-65}): fog moves to the Nether's colour and thickens, the sky fades to black, the
 *       stars go out and the ambient light rises to the Nether's 0.1.</li>
 *   <li>Upper transition ({@code 320..639}): the sky darkens to black, the stars come out, and the fog and
 *       lightmap move toward the End's.</li>
 * </ul>
 * Each weight is 0 at the Overworld edge of its transition and 1 at the far layer's edge, on a smoothstep.
 */
public final class AxisAtmosphere {
    /** Vanilla Nether dimension ambient light. */
    public static final float NETHER_AMBIENT_LIGHT = 0.1F;
    /** Star brightness at the top of the upper transition (vanilla nights reach 0.5). */
    public static final float SPACE_STAR_BRIGHTNESS = 0.8F;
    /** Rain and snow fade out over this many blocks past each edge of the Overworld band. */
    public static final int WEATHER_FADE_BLOCKS = 64;

    private AxisAtmosphere() {}

    public static float smoothstep(float t) {
        if (t <= 0.0F) return 0.0F;
        if (t >= 1.0F) return 1.0F;
        return t * t * (3.0F - 2.0F * t);
    }

    public static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }

    /** 0 at the Overworld floor (-64) and above, 1 at the Nether roof (-273) and below. */
    public static float netherWeight(double y) {
        float span = AxisBands.OVERWORLD_MIN_Y - AxisBands.NETHER_MAX_Y; // 209
        return smoothstep((float) ((AxisBands.OVERWORLD_MIN_Y - y) / span));
    }

    /** 0 at the Overworld ceiling (319) and below, 1 at the End floor (640) and above. */
    public static float endWeight(double y) {
        float span = AxisBands.END_MIN_Y - AxisBands.OVERWORLD_MAX_Y; // 321
        return smoothstep((float) ((y - AxisBands.OVERWORLD_MAX_Y) / span));
    }

    /** Which vanilla dimension look the client uses at this camera Y. */
    public enum Look { OVERWORLD, NETHER, END }

    public static Look look(double y) {
        int by = (int) Math.floor(y);
        if (by <= AxisBands.NETHER_MAX_Y) return Look.NETHER;
        if (by >= AxisBands.END_MIN_Y) return Look.END;
        return Look.OVERWORLD;
    }

    /** Sky colour: fades to black toward both the Nether (no sky) and the End (dark sky). */
    public static double[] skyColor(double r, double g, double b, double y) {
        float keep = 1.0F - Math.max(netherWeight(y), endWeight(y));
        return new double[]{r * keep, g * keep, b * keep};
    }

    /**
     * The layer whose fog the transition fog blends toward at this camera Y: the Nether below the Overworld, the
     * End above it, none inside the Overworld band or inside a layer.
     */
    public static Look farFogLook(double y) {
        if (look(y) != Look.OVERWORLD) return Look.OVERWORLD;
        if (netherWeight(y) > 0.0F) return Look.NETHER;
        if (endWeight(y) > 0.0F) return Look.END;
        return Look.OVERWORLD;
    }

    /**
     * The camera height whose biomes the far layer's fog colour is sampled at: the nearest height of that layer
     * (the Nether's roof, the End's floor), or the camera's own once inside it. At the seam both are the same.
     */
    public static double farFogY(double y) {
        return switch (farFogLook(y)) {
            case NETHER -> Math.min(y, AxisBands.NETHER_MAX_Y);
            case END -> Math.max(y, AxisBands.END_MIN_Y);
            case OVERWORLD -> y;
        };
    }

    /**
     * Base fog colour in the transitions: the biome fog sampled round the camera through the Overworld's look,
     * blended toward the same sample through the far layer's look ({@code far}), as the far layer computes it.
     * At each seam the weight reaches 1, so the colour meets what the layer itself draws there. Inside a layer
     * the local colour (already the layer's own) is kept.
     */
    public static double[] fogBlend(double[] local, double[] far, double y) {
        float w = switch (farFogLook(y)) {
            case NETHER -> netherWeight(y);
            case END -> endWeight(y);
            case OVERWORLD -> 0.0F;
        };
        if (w <= 0.0F) return local;
        return new double[]{local[0] + (far[0] - local[0]) * w, local[1] + (far[1] - local[1]) * w, local[2] + (far[2] - local[2]) * w};
    }

    /**
     * The Overworld look's sunrise tint on the fog, faded out through the upper transition: the End look has
     * none ({@code EndEffects.getSunriseColor} is null), so at Y 640 the tint must already be gone. Returns a
     * new array (vanilla's is shared) or the input when nothing changes.
     */
    public static float[] sunriseTint(float[] tint, double y) {
        if (tint == null || look(y) != Look.OVERWORLD) return tint;
        float keep = 1.0F - endWeight(y);
        if (keep >= 1.0F) return tint;
        return new float[]{tint[0], tint[1], tint[2], tint[3] * keep};
    }

    /** Traverse the boss fog ramp in 1.5 seconds. A stalled frame consumes at most one 20 Hz tick. */
    public static float advanceBossFog(float progress, boolean present, float elapsedSeconds) {
        float step = Math.clamp(elapsedSeconds, 0.0F, 0.05F) / 1.5F;
        return Math.clamp(progress + (present ? step : -step), 0.0F, 1.0F);
    }

    /** Vanilla's thick-fog start for a foggy dimension (the Nether). */
    public static float netherFogStart(float renderDistance) {
        return renderDistance * 0.05F;
    }

    /** Vanilla's thick-fog end for a foggy dimension (the Nether). */
    public static float netherFogEnd(float renderDistance) {
        return Math.min(renderDistance, 192.0F) * 0.5F;
    }

    /** Fog start in the lower transition, closing in toward the Nether's. Unchanged elsewhere. */
    public static float fogStart(float vanilla, float renderDistance, double y) {
        if (look(y) != Look.OVERWORLD) return vanilla;
        return lerp(netherWeight(y), vanilla, netherFogStart(renderDistance));
    }

    /** Fog end in the lower transition, closing in toward the Nether's. Unchanged elsewhere. */
    public static float fogEnd(float vanilla, float renderDistance, double y) {
        if (look(y) != Look.OVERWORLD) return vanilla;
        return lerp(netherWeight(y), vanilla, netherFogEnd(renderDistance));
    }

    /** Stars: go out toward the Nether, come out toward the End. */
    public static float starBrightness(float vanilla, double y) {
        float wn = netherWeight(y);
        if (wn > 0.0F) return vanilla * (1.0F - wn);
        float we = endWeight(y);
        return Math.max(vanilla, lerp(we, vanilla, SPACE_STAR_BRIGHTNESS));
    }

    /** Ambient light for the lightmap: 0 in the Overworld and End, rising to the Nether's 0.1. */
    public static float ambientLight(double y) {
        return NETHER_AMBIENT_LIGHT * netherWeight(y);
    }

    /** {@code LightTexture.getBrightness} with an ambient light of our choosing. */
    public static float brightness(float ambientLight, int lightLevel) {
        float f = lightLevel / 15.0F;
        float curve = f / (4.0F - 3.0F * f);
        return lerp(ambientLight, curve, 1.0F);
    }

    /**
     * The End's forced-bright lightmap colour for one block-light brightness (vanilla
     * {@code LightTexture.updateLightTexture}, {@code forceBrightLightmap} branch, before night vision and gamma).
     * {@code blockBrightness} is {@code getBrightness(level)} times the flicker factor.
     */
    public static float[] endLightmapColor(float blockBrightness) {
        float f9 = blockBrightness;
        float f10 = f9 * ((f9 * 0.6F + 0.4F) * 0.6F + 0.4F);
        float f11 = f9 * (f9 * f9 * 0.6F + 0.4F);
        float r = clamp01(lerp(0.25F, f9, 0.99F));
        float g = clamp01(lerp(0.25F, f10, 1.12F));
        float b = clamp01(lerp(0.25F, f11, 1.0F));
        return new float[]{r, g, b};
    }

    /** How strongly the End lightmap is mixed in at this camera Y (only inside the upper transition). */
    public static float endLightmapWeight(double y) {
        return look(y) == Look.OVERWORLD ? endWeight(y) : 0.0F;
    }

    /** Camera height from which the terrain fog starts closing in to the End's, which it reaches at the End floor. */
    public static final double END_FOG_FROM_Y = 480.0;

    /** Vanilla's terrain fog start for a dimension without thick fog (the End). */
    public static float clearFogStart(float renderDistance) {
        return renderDistance - Math.max(4.0F, Math.min(64.0F, renderDistance / 10.0F));
    }

    /**
     * How far the terrain fog has closed in to the End's: 0 up to {@link #END_FOG_FROM_Y}, 1 from the End floor up. By
     * then the vertical view ({@link AxisView}) shows no far terrain any more, so the fog need not reach it.
     */
    public static float endFogWeight(double y) {
        return smoothstep((float) ((y - END_FOG_FROM_Y) / (AxisBands.END_MIN_Y - END_FOG_FROM_Y)));
    }

    /**
     * Chunks3's terrain fog (pushed out to the far terrain's reach) through the transitions and in the Nether and
     * End layers: it closes in to vanilla's fog for those dimensions, which it reaches at the Nether roof and the End
     * floor and keeps past them. The End has no far view, so the loaded terrain's edge is fogged as vanilla's is.
     */
    public static float[] terrainFog(float start, float end, float renderDistance, double y) {
        float w = netherWeight(y);
        if (w > 0.0F) return new float[]{lerp(w, start, netherFogStart(renderDistance)), lerp(w, end, netherFogEnd(renderDistance))};
        float e = endFogWeight(y);
        if (e > 0.0F) return new float[]{lerp(e, start, clearFogStart(renderDistance)), lerp(e, end, renderDistance)};
        return new float[]{start, end};
    }

    /** Blocks below the End floor over which the End skybox fades in over the normal sky. */
    public static final int END_SKY_FADE_BLOCKS = 32;

    /**
     * Opacity of the End skybox drawn over the normal sky just below the End floor: 0 until 32 blocks below it,
     * 1 at the floor, where the End look (the End skybox alone) takes over. 0 inside the End band itself.
     */
    public static float endSkyFade(double y) {
        if (look(y) != Look.OVERWORLD) return 0.0F;
        return smoothstep((float) ((y - (AxisBands.END_MIN_Y - END_SKY_FADE_BLOCKS)) / END_SKY_FADE_BLOCKS));
    }

    /**
     * Opacity of the fog-coloured veil drawn over the sky through the lower transition: 0 at the Overworld floor, 1 at
     * the Nether roof, where the Nether look (no sky; the background is the fog colour) takes over.
     */
    public static float netherSkyVeil(double y) {
        return look(y) == Look.OVERWORLD ? netherWeight(y) : 0.0F;
    }

    /** Vanilla's lightmap night-vision step: scale the colour up toward full brightness by {@code scale}. */
    public static float[] nightVision(float[] color, float scale) {
        if (scale <= 0.0F) return color;
        float max = Math.max(color[0], Math.max(color[1], color[2]));
        if (max >= 1.0F || max <= 0.0F) return color;
        float k = 1.0F / max;
        return new float[]{lerp(scale, color[0], color[0] * k), lerp(scale, color[1], color[1] * k), lerp(scale, color[2], color[2] * k)};
    }

    /**
     * Whether terrain fog should use {@code FogShape.SPHERE} instead of {@code FogShape.CYLINDER}. Vanilla's
     * {@code RenderSystem.setShaderFogShape} is a binary enum (no continuous blend between cylinder and sphere),
     * so switching at any height creates a one-frame fog-factor jump on oblique sightlines inside the fog band.
     * Using spherical fog uniformly across all Axis bands eliminates any shape discontinuity at Y -64, Y -273, or
     * Y 640 while matching vanilla's Nether fog and preserving horizontal Overworld/End sightlines ({@code dy ≈ 0}).
     */
    public static boolean useSphericalFog(double y) {
        return true;
    }

    /**
     * Vanilla's terrain fog factor in {@code [0, 1]} for a fragment offset {@code (dx, dy, dz)} from the camera,
     * matching Minecraft 1.21.1 {@code fog.glsl}'s {@code fog_distance} and {@code smoothstep(fogStart, fogEnd, d)}.
     */
    public static float fogFactor(double dx, double dy, double dz, float start, float end, boolean spherical) {
        double dist = spherical ? Math.sqrt(dx * dx + dy * dy + dz * dz) : Math.max(Math.hypot(dx, dz), Math.abs(dy));
        if (dist <= start) return 0.0F;
        if (dist >= end || end <= start) return 1.0F;
        return smoothstep((float) ((dist - start) / (end - start)));
    }

    /** Scale on the client's rain and thunder level: 1 in the Overworld band, 0 once well into another band. */
    public static float weatherScale(double y) {
        float up = smoothstep((float) ((y - AxisBands.OVERWORLD_MAX_Y) / WEATHER_FADE_BLOCKS));
        float down = smoothstep((float) ((AxisBands.OVERWORLD_MIN_Y - y) / WEATHER_FADE_BLOCKS));
        return 1.0F - Math.max(up, down);
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(1.0F, v);
    }
}
