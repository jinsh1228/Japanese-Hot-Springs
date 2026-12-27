#version 150

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform mat4 InverseView;
uniform vec2 ViewSize;

out vec4 fragColor;

vec3 position(vec2 p, float depth) {
    vec4 world = InverseView * vec4(p, depth * 2.0 - 1.0, 1.0);
    return world.xyz / world.w;
}

const vec2 taps[8] = vec2[8](vec2(0.33, 0.0), vec2(-0.33, 0.0), vec2(0.0, 0.33), vec2(0.0, -0.33),
    vec2(0.64, 0.64), vec2(-0.64, 0.64), vec2(0.64, -0.64), vec2(-0.64, -0.64));

void main() {
    ivec2 fullSize = textureSize(Sampler0, 0);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    int part = pixel.x / fullSize.x;
    pixel.x -= part * fullSize.x;
    vec2 uv = (vec2(pixel) + 0.5) / ViewSize;
    vec2 ndc = uv * 2.0 - 1.0;
    float depth = texelFetch(Sampler1, pixel, 0).r;
    vec3 hit = position(ndc, depth);
    vec3 ray = hit - position(ndc, 0.0);
    vec3 normal = normalize(cross(dFdx(hit), dFdy(hit)));
    if (dot(normal, ray) > 0.0) normal = -normal;
    if (part == 0) {
        vec4 material = texelFetch(Sampler0, pixel, 0);
        float occlusion = 0.0;
        if (ViewSize.y >= 64.0) {
            float scale = 14.0 * (ViewSize.y / 200.0);
            vec2 invFull = 1.0 / vec2(fullSize);
            for (int i = 0; i < 8; i++) {
                vec2 samplePx = clamp(vec2(pixel) + 0.5 + taps[i] * scale, vec2(0.5), ViewSize - 0.5);
                float sampleZ = texture(Sampler1, samplePx * invFull).r;
                vec3 d = position(samplePx / ViewSize * 2.0 - 1.0, sampleZ) - hit;
                float distance = max(length(d), 0.001);
                occlusion += max(dot(normal, d) / distance - 0.08, 0.0) * (1.0 - smoothstep(0.05, 0.58, distance));
            }
        }
        fragColor = vec4(material.rgb * max(0.56, 1.0 - occlusion * 0.16), material.a);
        return;
    }
    normal /= dot(abs(normal), vec3(1.0));
    vec2 oct = normal.z < 0.0 ? (1.0 - abs(normal.yx)) * (step(vec2(0.0), normal.xy) * 2.0 - 1.0) : normal.xy;
    float distanceCode = depth == 1.0 ? 65535.0 : min(round(length(ray) * 512.0), 65534.0);
    fragColor = vec4(oct * 0.5 + 0.5, floor(distanceCode / 256.0) / 255.0, mod(distanceCode, 256.0) / 255.0);
}
