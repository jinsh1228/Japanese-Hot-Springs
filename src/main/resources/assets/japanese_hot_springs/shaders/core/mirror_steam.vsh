#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in ivec2 UV2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 uv;
out vec2 light;
out vec3 offset;
out float viewDepth;

void main() {
    vec3 v = mat3(ModelViewMat) * Position;
    gl_Position = ProjMat * vec4(v, 1.0);
    uv = UV0;
    light = vec2(UV2) / 240.0;
    offset = Position;
    viewDepth = -v.z;
}
