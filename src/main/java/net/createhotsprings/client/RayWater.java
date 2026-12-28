package net.createhotsprings.client;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.google.common.collect.ImmutableList;

/** Ray sees the bath in the image, but its voxel map has only the floor beneath it. */
public final class RayWater {
    static final byte PLAIN = 1;
    private static final byte GLASS = 58;
    static final byte SILVER = 59;
    static final byte VAPOUR = 60;
    static final byte SURFACE = 61;
    static final byte FOAM = 62;
    static final byte CLOUD = 63;
    private static volatile boolean loaded;
    private static final String NEAREST = "viewToScreen(vec3(0.0, 0.0, -2.5)).z";
    private static final String MARK = "decodeId8(unpack2x8(texelFetch(colortex5, %s, 0).a).y) >= " + SURFACE;
    private static final String TOP = "    if (blockId == BLOCK_WATER && isEyeInWater <= 1) {";
    private static final String SAMPLE = "    vec4 tex = texture(gtexture, texcoord);";
    private static final String LIGHT = "    vec3 block = getBlockLightForward(p.playerPos, p.normal, p.lightmap.x);";
    private static final String AMBIENT = "    vec3 ambient = getSkyIrradiance(p.normal) * skylightCurve(p.lightmap.y) + block + minAmbientIrradiance();";
    private static final String COLOR = "    outColor = vec4(color, albedo.a);";
    private static final String LAYER = "        outData = encodeTranslucentDataTint(normal, lmcoord, MAT_WATER, 0);";
    private static final String FOCUS = "        if (glassHit || isFocusTranslucent(mat)) d = d0;";
    private static final String DEPTH = "    int mat = int(data & 255u);";
    private static final String SIMPLE = "    int mat = decodeId8(data.x);";
    private static final String LIMIT = " depth0 = max(depth0, " + NEAREST + ");";
    private static final String DECODE = "    materialId = int(round(unpack2x8(d.a).x * UNORM8_MAX));";
    private static final String ENV = "        color += env;";
    private static final String BLIND = "    float blindFog = max(blindness, darknessFactor * (0.6 + 0.4 * darknessLightFactor));";
    private static final String SCATTER = "        behind = behind * T + inscatter;";

    private static final List<String> MIRROR = List.of(
        "    bool washMirror = estimated && surfaceBlockId == BLOCK_WASH_MIRROR;",
        "    if (washMirror) {",
        "        sp.smoothness = 1.0;",
        "        sp.f0 = 1.0;");

    // Only mineral water uses RGB565 in the low bits of the two normals and the two light levels.
    private static final String ENCODE = """
            if (springLayer == %d) {
                uvec3 c = uvec3(round(glcolor.rgb * vec3(31.0, 63.0, 31.0)));
                uint tint = (c.r << 11u) | (c.g << 5u) | c.b;
                int density = int(round(saturate((glcolor.a - 0.4) / 0.6) * 127.0));
                outData.a = pack2x8(vec2(float(MAT_WATER), float(128 + density)) / 255.0);
                outData.rg = (round(outData.rg * 4095.0) * 16.0 + vec2(tint & 15u, (tint >> 4u) & 15u)) / 65535.0;
                outData.b = pack2x8((floor(saturate(lmcoord) * 15.0 + dither) * 16.0 + vec2((tint >> 8u) & 15u, tint >> 12u)) / 255.0);
            }""".formatted(CLOUD).indent(8).stripTrailing();

    private static final String MINERALS = """
            if (water && !below && surfaceFlags >= 128 && decodeId8(unpack2x8(data.a).x) == MAT_WATER) {
                uvec3 bits = uvec3(round(data.rgb * 65535.0));
                uint tint = (bits.x & 15u) | ((bits.y & 15u) << 4u) | ((bits.z & 15u) << 8u) | ((bits.z & 3840u) << 4u);
                vec3 mineral = srgbToLinear(vec3(tint >> 11u, (tint >> 5u) & 63u, tint & 31u) / vec3(31.0, 63.0, 31.0));
                float q = float(surfaceFlags - 128) / 127.0;
                vec2 p = surfPlayer.xz + cameraPosition.xz;
                float drift = sin(dot(p, vec2(1.7, 0.9)) + frameTimeCounter * 0.23)
                            * sin(dot(p, vec2(0.7, -2.1)) - frameTimeCounter * 0.16);
                float opacity = 1.0 - exp(-38.0 * sqr(sqr(q)) * pathLen * (1.0 + 0.17 * drift));
                LightSample springSun = unshadowedSun();
                vec3 lamp = max(lights.block, vec3(0.0));
                float bounce = mix(0.85, 0.08, smoothstep(0.0, 1.0, lmT.y));
                vec3 light = springSun.irradiance * max(springSun.direction.y, 0.0) * sunVis
                    + secondaryHitSky(lightN, lmT.y) + minAmbientIrradiance() + handIrradiance(lights, lightN)
                    + lamp + bounce * sqrt(mix(lamp, vec3(maxOf(lamp)), 0.45) * BLOCKLIGHT_ILLUMINANCE);
                T *= 1.0 - opacity;
                inscatter = mix(inscatter, mineral * light * RCP_PI * (0.75 + 0.06 * drift), opacity);
            }""".indent(8).stripTrailing();

    private static final String REFLECTION = """
            #ifdef GBUF_WATER
                if (springLayer == %d) {
                    ivec2 size = textureSize(gtexture, 0);
                    size.x /= 4;
                    vec2 fsize = vec2(size);
                    vec2 halfPixel = 0.5 / fsize;
                    vec2 paneMin = tileMid - tileHalf;
                    vec2 paneMax = tileMid + tileHalf;
                    vec2 localUv = clamp((texcoord - paneMin) / max(tileHalf * 2.0, vec2(1e-5)), 0.0, 1.0);
                    vec2 paneSize = tileHalf * 2.0 * fsize;
                    ivec2 lo = clamp(ivec2(floor(paneMin * fsize)), ivec2(0), size - 1);
                    ivec2 hi = clamp(ivec2(ceil(paneMax * fsize)) - 1, lo, size - 1);
                    vec2 glass = clamp(texcoord, min(paneMin + halfPixel, tileMid), max(paneMax - halfPixel, tileMid));
                    vec4 film = textureLod(gtexture, vec2(0.5 + glass.x * 0.25, glass.y), 0.0);
                    vec2 slope = film.rg * 2.0 - 1.0;
                    ivec2 at = clamp(ivec2(texcoord * fsize) - ivec2(round(slope * min(paneSize.x * 0.025, 6.0))), lo, hi);
                    vec4 surface = texelFetch(gtexture, at, 0);
                    vec4 shape = texelFetch(gtexture, at + ivec2(size.x, 0), 0);
                    vec4 steam = texelFetch(gtexture, at + ivec2(3 * size.x, 0), 0);
                    vec3 N = octDecode(shape.xy);
                    vec3 pane = viewToPlayer(viewPos);
                    vec3 shift = (glcolor.rgb * 255.0 - 128.0) / 254.0;
                    vec3 dir = reflect(normalize(pane + shift), normalize(normalPlayer));
                    float reach = dot(round(shape.zw * 255.0), vec2(256.0, 1.0)) / 512.0;
                    vec3 hit = pane + dir * reach;
                    int code = int(round(surface.a * 255.0));
                    bool lamp = code >= 240 && code < 255;
                    vec3 lit;
                    bool distant = reach > 127.99;
                    if (distant) {
                        lit = getSkyIrradiance(dir) * skylightCurve(lmcoord.y) * RCP_PI;
                    } else {
                        vec2 lm = code >= 240 ? lmcoord : vec2(code >> 4, code & 15) / 15.0;
                        GBufferData g = gbufferDefault();
                        g.smoothness = code == 255 ? 0.37 : mix(0.30, 0.57, max(N.y, 0.0));
                        g.f0 = 0.035;
                        if (film.a > 0.04 && paneSize.y >= 36.0) {
                            float width = (0.65 + 5.5 * film.a) * (0.38 + 0.62 * smoothstep(0.25, 6.0, reach)) * min(paneSize.y / 200.0, 1.0);
                            const vec2 taps[4] = vec2[4](vec2(0.33, 0.0), vec2(0.0, 0.33), vec2(0.64), vec2(0.64, -0.64));
                            vec3 soft = vec3(0.0);
                            for (int i = 0; i < 4; i++) {
                                ivec2 delta = ivec2(round(taps[i] * width));
                                soft += texelFetch(gtexture, clamp(at + delta, lo, hi), 0).rgb;
                                soft += texelFetch(gtexture, clamp(at - delta, lo, hi), 0).rgb;
                            }
                            surface.rgb = mix(surface.rgb, soft * 0.125, film.a * 0.93);
                        }
                        g.albedo = srgbToLinear(surface.rgb);
                        if (code == 255) g.albedo = min(g.albedo * 1.85, vec3(1.0));
                        Material m = decodeMaterial(g);
                        LightSample celestial = getCelestialLight();
                        float cloudShadow = getCloudShadow(hit);
                        LightSample sun = noLight();
                        if (dot(N, celestial.direction) > 0.0) {
                            sun = celestial;
                    #ifdef WATER_LIGHT_REFRACTION_SUN
                            float waterDepth;
                            vec3 sunVis = sampleShadowVolume(hit + N * 0.08, false, waterDepth);
                            waterRefractSun(sun.direction, sun.irradiance, waterDepth);
                    #else
                            vec3 sunVis = sampleShadowVolume(hit + N * 0.08, false);
                    #endif
                            sun.irradiance *= mix(vec3(1.0), sunVis, celestialShadowStrength()) * cloudShadow * sunSkylightGate(lm.y);
                        }
                        vec3 block;
                        vec3 specBlock = vec3(0.0);
                    #ifdef LIGHT_SHADOWS
                        vec3 fromVoxel = playerToVoxel(hit + N * TRACE_NORMAL_OFFSET);
                        if (isInVoxelVolume(fromVoxel)) {
                            int bin = lightBinIndex(ivec3(fromVoxel));
                            uint n = lightBinCount(bin);
                            vec3 direct = vec3(0.0);
                            vec3 bounceL = vec3(0.0);
                            int litCount = 0;
                            vec3 voxelPos = playerToVoxel(hit);
                            ivec3 fromCell = ivec3(floor(fromVoxel));
                            for (uint k = 0u; k < n && k < 16u && litCount < 5; k++) {
                                LightInstance B = lightBinLight(bin, k);
                                vec3 toL = B.posRadius.xyz - fromVoxel;
                                float ldist = length(toL);
                                if (ldist >= B.posRadius.w) continue;
                                if (dot(N, toL) <= 0.0 && ldist > 2.5) continue;
                                float vis = 1.0;
                                if (ldist > 1.2) {
                                    ivec3 lightCell = ivec3(floor(B.posRadius.xyz));
                                    int steps = min(int(ceil(ldist)), 8);
                                    for (int s = 0; s < steps; s++) {
                                        ivec3 c = ivec3(floor(mix(fromVoxel, B.posRadius.xyz, (float(s) + 0.5) / float(steps))));
                                        if (c != lightCell && c != fromCell && isInVoxelVolume(c) && isVoxelOpaque(fetchVoxelBlockId(c))) {
                                            vis = 0.0;
                                            break;
                                        }
                                    }
                                }
                                if (vis <= 0.0) continue;
                                vec3 box;
                                vec3 bE;
                                vec3 unshadowed = forwardEntityLightUnshadowed(B, fromVoxel, N, N, box, bE);
                                vec3 w = blockLightShadow(vec3(vis));
                                direct += unshadowed * w + box;
                                bounceL += bE * w;
                        #ifdef LIGHT_SPECULAR
                                if (!lamp && litCount < LIGHT_SPECULAR_COUNT) {
                                    LightSample ls = blockSpecularSample(B, voxelPos, 1.0);
                                    ls.irradiance *= w;
                                    specBlock += evalDirectSpecular(m, N, -dir, ls) * SPECULAR_BLOCK_STRENGTH;
                                }
                        #endif
                                litCount++;
                            }
                            float cov = floodCoverage(hit);
                            vec3 flood = sampleFloodfill(hit, N);
                            vec3 voxelLight = max(direct + bounceL * FORWARD_ENTITY_BOUNCE + flood * FLOODFILL_STRENGTH, flood * 0.8);
                            block = mix(blockLightmapFallback(lm.x), voxelLight, cov);
                        } else {
                            block = getBlockLightForward(hit, N, lm.x);
                        }
                    #else
                        block = getBlockLightForward(hit, N, lm.x);
                    #endif
                        vec3 bounce = celestial.irradiance * (max(celestial.direction.y, 0.0)
                            * cloudShadow * 0.16 * (1.0 - 0.65 * N.y)) * vec3(1.0, 0.78, 0.56);
                        vec3 ambient = (getSkyIrradiance(N) + bounce) * skylightCurve(lm.y)
                            + block + minAmbientIrradiance() + getHandLightFill(hit) * HAND_LIGHT_BOUNCE;
                        if (code == 255) {
                            vec3 spill = blockLightmapFallback(lm.x);
                            ambient += mix(spill, vec3(maxOf(spill)), 0.20) * 0.52;
                        }
                        lit = evalDiffuseIrradiance(m, ambient) + evalDirectDiffuse(m, N, -dir, sun);
                    #ifdef HAND_LIGHT
                        for (int hi = 0; hi < 2; hi++) {
                            if ((hi == 0 ? heldBlockLightValue : heldBlockLightValue2) > 0) {
                                HandLight hl = handLightAt(hi == 0);
                                vec3 toH = hl.pos - hit;
                                float hdist = length(toH);
                                if (hdist < hl.range) {
                                    LightSample hs;
                                    hs.direction = toH / max(hdist, EPS);
                                    hs.irradiance = handLightIrradiance(hl, hdist);
                                    hs.angularSize = atan(hl.radius, max(hdist, EPS));
                                    lit += evalDirectDiffuse(m, N, -dir, hs);
                                }
                            }
                        }
                    #endif
                        if (!lamp) {
                            vec3 highlight = evalDirectSpecular(m, N, -dir, sun, celestialDiscScale()) * celestialSpecularStrength() + specBlock;
                            lit += highlight * (1.0 - 0.85 * film.a);
                        }
                        if (lamp) lit += g.albedo * smoothstep(0.08, 0.85, maxOf(g.albedo))
                            * (float(code - 240) / 14.0) * getVisibleEmissionLuminance() * EMISSION_STRENGTH;
                    }
                    vec3 front = normalize(normalPlayer);
                    float grazing = 1.0 - abs(dot(front, dir));
                    vec2 edge = min(localUv, 1.0 - localUv) * vec2(1.2, 1.0);
                    float rim = 1.0 - smoothstep(0.0, 0.024, min(edge.x, edge.y));
                    float haze = film.a * (0.45 + 0.16 * grazing);
                    vec3 paneFallback = blockLightmapFallback(lmcoord.x);
            #ifdef FLOODFILL
                    vec3 paneVoxel = playerToVoxel(pane + front * 0.5);
                    vec3 paneFlood = isInVoxelVolume(paneVoxel) ? sampleFloodRaw(paneVoxel) : vec3(0.0);
                    vec3 lampFill = max(mix(paneFallback, paneFlood, floodCoverage(pane)), paneFallback * 0.55);
            #else
                    vec3 lampFill = paneFallback;
            #endif
                    vec3 light = getSkyIrradiance(front) * skylightCurve(lmcoord.y) + lampFill + minAmbientIrradiance();
                    vec3 scatter = mix(light, vec3(maxOf(light)), 0.55) * vec3(0.85, 0.94, 1.0) * RCP_PI;
                    if (distant) lit += scatter * 0.18;
                    if (steam.a > 0.0) {
                        vec3 sampleData = saturate(steam.rgb / steam.a);
                        vec3 puff = pane + dir * (sampleData.b * 64.0);
                        vec3 cloud = springVapourLight(puff, sampleData.r) + minAmbientIrradiance()
                            + getSkyIrradiance(-dir) * skylightCurve(sampleData.g);
                        vec3 bounce = mix(lit, vec3(maxOf(lit)), 0.78);
                        vec3 mist = max(cloud * RCP_PI, bounce * 0.76) + 0.35 * scatter;
                        lit = mix(lit, mist * vec3(0.89, 0.94, 1.0), 0.88 * steam.a);
                    }
                    lit = mix(lit * vec3(0.86, 0.91, 0.94), scatter, haze);
                    if (film.b > 0.0) {
                        vec2 eye = vec2(dot(dir, vec3(-front.z, 0.0, front.x)), dir.y);
                        vec2 spot = slope + eye * 0.32 - vec2(-0.22, 0.45);
                        float glint = exp2(-13.0 * dot(spot, spot));
                        float arc = smoothstep(0.22, 0.86, -slope.y) * (1.0 - abs(slope.x));
                        lit *= 1.0 - film.b * (0.10 + 0.50 * dot(slope, slope));
                        lit += scatter * film.b * (1.48 * glint + 0.55 * arc);
                    }
                    lit *= 1.0 - rim * 0.30;
                    lit += scatter * (0.02 + 0.18 * sqr(grazing) + rim * smoothstep(0.1, 0.9, localUv.y) * 0.32);
                    gl_FragDepth = gl_FragCoord.z;
                    outColor = vec4(lit, 0.985 * glcolor.a);
                    outData = vec4(0.0);
                    outWaterBehind = vec4(0.0);
            #ifdef RAY_GLASS_FRAME_REFRACTION
                    outFrameFreeTerrain = vec4(0.0);
            #endif
                    return;
                }
            #endif
            """.formatted(SILVER);

    private static final Map<String, Map<String, String>> FILES = Map.of(
        "/program/surface/gbuffers_translucent.vsh", Map.of(
            "    in vec2 mc_Entity;", "    in vec2 mc_Entity;\n    in vec2 mc_midTexCoord;\n    uniform vec4 springPatternGlass;\n    flat out int springLayer;",
            TOP, """
                    springLayer = int(round(mc_Entity.y));
                    if (springLayer == 0 && all(greaterThan(mc_midTexCoord, springPatternGlass.xy))
                            && all(lessThan(mc_midTexCoord, springPatternGlass.zw))) springLayer = %d;
                    if (springLayer == %d) {
                        tileMid = mc_midTexCoord;
                        tileHalf = abs(texcoord - mc_midTexCoord);
                    }
                """.formatted(GLASS, SILVER) + TOP),
        "/program/surface/gbuffers_translucent.fsh", Map.of(
            "flat in int blockId;", """
                flat in int blockId;
                #ifdef GBUF_WATER
                flat in int springLayer;

                vec3 springVapourLight(vec3 pos, float lm) {
                    vec3 glow = mix(blockLightmapFallback(lm), sampleFloodfillVolume(pos), floodCoverage(pos));
                    float peak = maxOf(glow);
                    float unit = BLOCKLIGHT_ILLUMINANCE * BLOCKLIGHT_BRIGHTNESS;
                    float floorLight = (0.12 + 0.17 * lm) * sqr(lm) * unit;
                    float neutral = max(0.00002 * unit, 1e-8);
                    vec3 tint = (glow + neutral) / (peak + neutral);
                    float light = max(mix(luminance(glow), peak, 0.22), floorLight);
                    return mix(vec3(1.0), tint, 0.44) * light;
                }
                #endif""",
            SAMPLE, REFLECTION + SAMPLE,
            LIGHT, """
                #ifdef GBUF_WATER
                    vec3 block = springLayer == %d ? springVapourLight(p.playerPos, p.lightmap.x)
                        : getBlockLightForward(p.playerPos, p.normal, p.lightmap.x);
                    if (springLayer == %d) {
                        vec3 lamp = blockLightmapFallback(sqrt(p.lightmap.x));
                        block = max(block, mix(lamp, vec3(lamp.r), 0.25));
                    } else if (springLayer == %d) {
                        vec3 lamp = blockLightmapFallback(1.0) * (0.55 * p.lightmap.x);
                        block = max(block, mix(lamp, vec3(lamp.r), 0.45));
                    }
                #else
                %s
                #endif""".formatted(VAPOUR, FOAM, GLASS, LIGHT),
            // Only replace missing bounce light. Night exposure can make the lightmap alone brighter than a lamp.
            AMBIENT, """
                #ifdef GBUF_ENTITIES_TRANSLUCENT
                    if ((entityId == ENTITY_CURRENT_PLAYER || entityId == ENTITY_PLAYER) && currentRenderedItemId == 0 && !shiny) {
                        float openSky = smoothstep(0.45, 1.0, p.lightmap.y);
                        float fill = p.lightmap.x * mix(1.48, 0.55 * p.lightmap.x, openSky);
                        vec3 lamp = blockLightmapFallback(1.0) * fill;
                        vec3 bounce = mix(lamp, vec3(lamp.r), 0.23) / (1.0 + 0.20 * maxOf(lamp) * getExposure());
                        bounce *= 1.0 + 0.32 * p.normal.y;
                        block += bounce * saturate(1.0 - luminance(block) / max(luminance(bounce), 1e-8));
                    }
                #endif
                """ + AMBIENT,
            // Fade after the alpha test so the thin edges of each puff survive.
            COLOR, "#ifdef GBUF_WATER\n    if (springLayer == " + VAPOUR + ") {"
                + "\n        albedo.a *= mix(0.14, 1.0, smoothstep(0.25, 2.0, -viewPos.z));\n    }\n#endif\n" + COLOR,
            LAYER, LAYER.replace("MAT_WATER, 0", "MAT_WATER, springLayer == " + SURFACE + " ? " + SURFACE + " : 0") + "\n" + ENCODE,
            "        outWaterBehind = vec4(0.0);", "        if (springLayer == " + CLOUD + ") albedo.a *= 1.0 - smoothstep(0.4, 0.65, glcolor.a);\n        outWaterBehind = vec4(0.0);"),
        "/lib/common/gbuffer.glsl", Map.of(
            DECODE, DECODE + "\n    if (materialId == 10 && d.a >= 0.5) {"
                + "\n        normal = octDecode(floor(round(d.rg * 65535.0) / 16.0) / 4095.0);"
                + "\n        lightmap = floor(round(lightmap * 255.0) / 16.0) / 15.0;\n    }"),
        "/program/surface/translucent_composite.fsh", Map.of(
            "        tintIndex = translucentTintIndex(surfaceFlags);", "        tintIndex = water && decodeId8(unpack2x8(data.a).x) == MAT_WATER ? 0 : translucentTintIndex(surfaceFlags);",
            // Depthless vapour is in front of the atmospheric fog, even where the background is sky.
            ENV, ENV + """

                        if (d0 == d1 && translucent.a > 0.0 && isEyeInWater == 0 && texelFetch(colortex5, texel, 0).a == 0.0) {
                            outTranslucentTransmission = vec4(translucent.rgb, 2.0 + translucent.a);
                            translucent = vec4(0.0);
                        }
                    """,
            SCATTER, MINERALS + "\n" + SCATTER),
        "/program/sky/fog_apply.fsh", Map.of(
            BLIND, """
                    vec4 vapour = texelFetch(TEX_TRANSLUCENT_TRANSMISSION, texel, 0);
                    if (vapour.a > 1.5) {
                        color = color * (3.0 - vapour.a) + vapour.rgb;
                        sparkle *= 3.0 - vapour.a;
                    }
                """ + BLIND),
        // Use Ray's bounded screen refraction even at the edges, where a voxel trace would see through the minerals.
        "/program/surface/water_trace.fsh", Map.of(
            "        if (checkHeight) {", "        vec2 springData = unpack2x8(texelFetch(colortex5, texel, 0).a);"
                + "\n        if (checkHeight && !(decodeId8(springData.x) == MAT_WATER && decodeId8(springData.y) >= " + SURFACE + ")) {"),
        // Measure and blur against the same plane when looking just over the water.
        "/lib/post/autofocus.glsl", Map.of(
            FOCUS, "        if (glassHit || isFocusTranslucent(mat)) {\n            d = mat == MAT_WATER && " + MARK.formatted("p")
                + " ? max(d0, " + NEAREST + ") : d0;\n        }"),
        "/lib/post/dof.glsl", Map.of(
            DEPTH, DEPTH + "\n    if (mat == MAT_WATER && (data >> 8u) >= " + SURFACE + "u)" + LIMIT,
            SIMPLE, SIMPLE + "\n    if (mat == MAT_WATER && decodeId8(data.y) >= " + SURFACE + ")" + LIMIT));

    private RayWater() { }

    public static void loaded(boolean value) {
        loaded = value;
    }

    static boolean loaded() {
        return loaded;
    }

    public static boolean matches(Function<String, List<String>> files) {
        var ids = files.apply("/lib/ids/material_ids.glsl");
        if (ids == null || !ids.contains("const int MAT_WATER = 10;")) {
            return false;
        }
        for (var part : FILES.entrySet()) {
            var lines = files.apply(part.getKey());
            if (lines == null || !lines.containsAll(part.getValue().keySet())) {
                return false;
            }
        }
        return true;
    }

    public static ImmutableList<String> adapt(String path, ImmutableList<String> lines) {
        if (path.equals("/program/surface/gbuffers_solid.fsh")) {
            // Only the spring edition estimates a perfect metal here. Keep the gloss and let the paint catch diffuse light.
            int start = Collections.indexOfSubList(lines, MIRROR);
            if (start < 0) {
                return lines;
            }
            int f0 = start + MIRROR.size() - 1;
            return ImmutableList.<String>builderWithExpectedSize(lines.size())
                .addAll(lines.subList(0, f0)).add("        sp.f0 = 0.35;").addAll(lines.subList(f0 + 1, lines.size())).build();
        }
        var changes = FILES.get(path);
        if (changes == null) {
            return lines;
        }
        var result = ImmutableList.<String>builderWithExpectedSize(lines.size());
        for (var line : lines) {
            result.add(changes.getOrDefault(line, line));
        }
        return result.build();
    }
}
