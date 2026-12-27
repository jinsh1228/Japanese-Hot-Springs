#version 150

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform mat4 ProjMat;
uniform float NearDepth;

in vec2 uv;
in vec2 light;
in vec3 offset;
in float viewDepth;

out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy) - ivec2(3 * textureSize(Sampler1, 0).x, 0);
    float depth = texelFetch(Sampler1, pixel, 0).r;
    float behind = ProjMat[3][2] / (2.0 * depth - 1.0 + ProjMat[2][2]);
    float fade = smoothstep(0.0, 0.18, behind - 1.0 / gl_FragCoord.w);
    float fromMirror = length(offset) * max(0.0, 1.0 - NearDepth / max(viewDepth, 1e-4));
    fragColor = vec4(light, clamp(fromMirror / 64.0, 0.0, 1.0), texture(Sampler0, uv).a * fade);
}
