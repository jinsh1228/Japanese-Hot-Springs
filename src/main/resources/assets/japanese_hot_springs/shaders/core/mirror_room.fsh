#version 150

uniform sampler2D Sampler0;

in vec2 uv;
in vec3 tint;
in vec2 light;
flat in int lamp;

out vec4 fragColor;

void main() {
    vec4 tex = texture(Sampler0, uv);
    if (tex.a < 0.1) discard;
    vec2 levels = round(clamp(light, vec2(0.0), vec2(14.0, 15.0)));
    float code = lamp != 0 ? 240.0 + levels.x : 16.0 * levels.x + levels.y;
    fragColor = vec4(tex.rgb * tint, code / 255.0);
}
