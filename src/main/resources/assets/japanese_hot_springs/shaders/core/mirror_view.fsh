#version 150

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform mat4 InverseView;
uniform vec3 Glass;

out vec4 fragColor;

vec3 position(vec2 p, float depth) {
    vec4 world = InverseView * vec4(p, depth * 2.0 - 1.0, 1.0);
    return world.xyz / world.w;
}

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

const vec2 taps[8] = vec2[8](vec2(0.33, 0.0), vec2(-0.33, 0.0), vec2(0.0, 0.33), vec2(0.0, -0.33),
    vec2(0.64, 0.64), vec2(-0.64, 0.64), vec2(0.64, -0.64), vec2(-0.64, -0.64));

vec4 film(vec2 uv, vec2 size, float reach) {
    if (Glass.z == 0.0) return vec4(texture(Sampler0, uv).rgb, 0.0);
    vec2 p = uv * vec2(1.2, 1.0) + Glass.xy;
    vec2 edge = min(uv, 1.0 - uv) * vec2(1.2, 1.0);
    float cloud = 0.54 * noise(p * 5.0) + 0.30 * noise(p * 15.0) + 0.16 * noise(p * 68.0);
    float rim = 1.0 - smoothstep(0.01, 0.36, min(edge.x, edge.y) + (cloud - 0.5) * 0.24);
    float mist = Glass.z * clamp(0.19 + 0.62 * rim + (cloud - 0.5) * 0.85, 0.05, 1.0);
    vec2 cell = p * vec2(38, 33);
    vec2 id = floor(cell);
    vec2 drop = fract(cell) - 0.25 - 0.5 * vec2(hash(id), hash(id + 1.7));
    float bead = smoothstep(0.72, 0.94, hash(id + 3.7)) * smoothstep(0.24, 0.70, mist)
        * (1.0 - smoothstep(0.07, 0.23, length(drop)));
    float width = (0.65 + 5.5 * mist) * (0.38 + 0.62 * smoothstep(0.25, 6.0, reach));
    vec3 soft = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        soft += texture(Sampler0, uv + (taps[i] * width - drop * bead * 8.0) / size).rgb;
    }
    float glint = bead * smoothstep(-0.10, 0.09, drop.y - drop.x);
    return vec4(soft * 0.125 + 0.34 * glint, mist * (1.0 - 0.65 * bead));
}

void main() {
    ivec2 size = textureSize(Sampler0, 0);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    int part = pixel.x / size.x;
    if (part == 3) {
        fragColor = vec4(0.0);
        return;
    }
    pixel.x -= part * size.x;
    vec2 uv = (vec2(pixel) + 0.5) / vec2(size);
    vec2 ndc = uv * 2.0 - 1.0;
    float depth = texelFetch(Sampler1, pixel, 0).r;
    vec3 hit = position(ndc, depth);
    vec3 ray = hit - position(ndc, 0.0);
    if (part == 2) {
        fragColor = film(uv, vec2(size), length(ray));
        return;
    }
    vec3 normal = normalize(cross(dFdx(hit), dFdy(hit)));
    if (dot(normal, ray) > 0.0) normal = -normal;
    if (part == 0) {
        vec4 material = texelFetch(Sampler0, pixel, 0);
        float occlusion = 0.0;
        for (int i = 0; i < 8; i++) {
            vec2 sampleUv = uv + taps[i] * 14.0 / vec2(size);
            float sampleZ = texture(Sampler1, sampleUv).r;
            vec3 d = position(sampleUv * 2.0 - 1.0, sampleZ) - hit;
            float distance = max(length(d), 0.001);
            occlusion += max(dot(normal, d) / distance - 0.08, 0.0) * (1.0 - smoothstep(0.05, 0.58, distance));
        }
        fragColor = vec4(material.rgb * max(0.56, 1.0 - occlusion * 0.16), material.a);
        return;
    }
    normal /= dot(abs(normal), vec3(1.0));
    vec2 oct = normal.z < 0.0 ? (1.0 - abs(normal.yx)) * (step(vec2(0.0), normal.xy) * 2.0 - 1.0) : normal.xy;
    float distanceCode = depth == 1.0 ? 65535.0 : min(round(length(ray) * 1024.0), 65534.0);
    fragColor = vec4(oct * 0.5 + 0.5, floor(distanceCode / 256.0) / 255.0, mod(distanceCode, 256.0) / 255.0);
}
