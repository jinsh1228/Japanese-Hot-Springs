#version 150

uniform vec4 Glass;
uniform vec3 Low;
uniform vec3 Middle;
uniform vec3 High;

in vec2 uv;

out vec4 fragColor;

float hash(vec2 p) {
    vec3 q = fract(p.xyx * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = smoothstep(vec2(0.0), vec2(1.0), fract(p));
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x),
        mix(hash(i + vec2(0, 1)), hash(i + 1.0), f.x), f.y);
}

float moisture(vec2 p) {
    vec2 f = clamp(p, 0.0, 1.0) * 2.0;
    vec3 row = mix(mix(Low, Middle, min(f.y, 1.0)), High, max(f.y - 1.0, 0.0));
    return mix(mix(row.x, row.y, min(f.x, 1.0)), row.z, max(f.x - 1.0, 0.0));
}

// xy is the slope of the water surface, z its coverage at the resolution of the mirror.
vec3 bead(vec2 delta, float radius, float stretch) {
    delta.y /= stretch;
    float d = length(delta);
    float cover = smoothstep(-0.55, 0.55, radius - d) * smoothstep(0.0, 0.7, radius);
    return vec3(delta / max(max(0.4, radius), d), cover);
}

vec3 drops(vec2 p, vec2 size, float wet, out float cleared) {
    cleared = 0.0;
    float side = step(0.5, p.x);
    vec2 pixel = vec2(min(p.x, 1.0 - p.x), p.y) * size;
    if (pixel.x > 0.30 * size.x || Glass.w < 0.40) return vec3(0.0);

    // The two sides take turns, leaving the middle of the mirror clear.
    float rate = floor(420.0 + 140.0 * hash(Glass.xy));
    float clock = Glass.z * (rate / 8192.0) + hash(Glass.xy + 2.5) + 0.5 * side;
    float phase = fract(clock);
    vec2 key = Glass.xy + vec2(side, mod(floor(clock), rate));
    float seed = hash(key + 3.1);
    float start = 0.50 + 0.45 * hash(key + 6.1);
    float x = 0.045 + 0.20 * seed;
    float damp = moisture(vec2(mix(x, 1.0 - x, side), start));
    float load = smoothstep(0.42, 0.83, damp - 0.10 * hash(key + 8.0));
    float t = max(0.0, phase - 0.24) * 4.6;
    float travel = min(1.12, t * (0.36 + 0.64 * t));
    float y = start * size.y - travel * (start * size.y + 8.0);
    float bend = 8.0 * seed;
    float across = pixel.x - x * size.x - 1.18 * sin(pixel.y * 0.086 + bend) - 0.41 * sin(pixel.y * 0.245 + bend);
    float radius = (1.94 + 0.76 * hash(key + 4.7)) * load * smoothstep(0.02, 0.26, phase);
    float behind = pixel.y - y;
    float trail = smoothstep(0.0, 4.0, behind) * (1.0 - smoothstep(-2.0, 2.0, pixel.y - start * size.y))
        * (1.0 - smoothstep(36.0, 260.0, behind)) * (1.0 - smoothstep(0.48, 0.82, phase));
    float width = radius * (1.07 + 0.19 * sin(pixel.y * 0.42 + bend));
    cleared = trail * load * (1.0 - smoothstep(0.54 * width, width + 1.2, abs(across)));
    float stretch = 1.12 + 0.82 * smoothstep(0.0, 0.28, t);
    float neck = smoothstep(0.0, 5.0, behind) * 0.48;
    vec3 drop = bead(vec2(across, behind), radius * (1.0 - neck), stretch);

    vec2 id = Glass.xy + vec2(12.0 + side, floor(p.y * 4.0));
    vec2 centre = vec2(0.035 + 0.18 * hash(id), 0.14 + 0.72 * hash(id + 1.7));
    vec2 delta = vec2(pixel.x - size.x * centre.x, (fract(p.y * 4.0) - centre.y) * size.y * 0.25);
    float growth = smoothstep(0.46, 0.94, wet - 0.62 * hash(id + 3.7));
    vec3 pearl = bead(delta, (1.0 + 0.88 * hash(id + 6.8)) * growth * (1.0 - cleared), 1.12);
    vec3 water = drop.z > pearl.z ? drop : pearl;
    water.x *= 1.0 - 2.0 * side;
    return water;
}

void main() {
    if (Glass.w <= 0.0) {
        fragColor = vec4(0.5, 0.5, 0.0, 0.0);
        return;
    }
    vec2 c = clamp(uv, 0.0, 1.0);
    vec2 p = c * vec2(1.2, 1.0) + Glass.xy;
    vec2 edge = min(c, 1.0 - c) * vec2(1.2, 1.0);
    float cloud = 0.51 * noise(p * 4.5) + 0.29 * noise(p * 12.0) + 0.14 * noise(p * 36.0) + 0.06 * noise(p * 133.0);
    float rim = 1.0 - smoothstep(0.01, 0.34, min(edge.x, edge.y) + (cloud - 0.5) * 0.20);
    float damp = moisture(c);
    float wet = smoothstep(0.0, 0.93, damp - 0.39 + 0.43 * rim + 0.63 * (cloud - 0.5)) * smoothstep(0.0, 0.32, damp);
    float cleared;
    vec3 drop = drops(c, vec2(240.0, 200.0), wet, cleared);
    float fog = wet * (1.0 - 0.90 * cleared) * (1.0 - 0.86 * drop.z);
    fragColor = vec4(0.5 + 0.5 * drop.xy * drop.z, drop.z, fog);
}
