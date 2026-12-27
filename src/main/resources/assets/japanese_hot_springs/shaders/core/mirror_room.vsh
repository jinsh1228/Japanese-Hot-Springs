#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 uv;
out vec3 tint;
out vec2 light;
flat out int lamp;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    uv = UV0;
    float shade = mix(0.8 - 0.2 * abs(Normal.x), Normal.y > 0.0 ? 1.0 : 0.5, abs(Normal.y));
    tint = min(Color.rgb / shade, vec3(1.0)) * Color.a;
    light = vec2(UV2.x & 255, UV2.y) / 16.0;
    lamp = int(UV2.x >= 256);
}
