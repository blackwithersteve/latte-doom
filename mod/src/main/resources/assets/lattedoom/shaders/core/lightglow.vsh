#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 texCoord;
out vec4 tint;

void main() {
    float r = abs(UV0.x);
    vec4 middle = ModelViewMat * vec4(Position, 1.0);
    vec2 across = ModelOffset.xy * r;
    texCoord = sign(UV0);
    gl_Position = middle + vec4(texCoord * across, 0.0, 0.0);
    float seen = 0.0;
    if (middle.w > 0.0) {
        vec4 near = ModelViewMat * vec4(Position * (1.0 - min(0.5 * r / max(length(Position), 1e-3), 0.5)), 1.0);
        float depth = ModelOffset.z > 0.5 ? near.z / near.w : near.z / near.w * 0.5 + 0.5;
        vec2 size = vec2(textureSize(Sampler0, 0));
        vec2 at = (middle.xy / middle.w * 0.5 + 0.5) * size, apart = across / middle.w * 0.5 * size * 0.25;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                ivec2 p = clamp(ivec2(at + vec2(i, j) * apart), ivec2(0), ivec2(size) - 1);
                seen += texelFetch(Sampler0, p, 0).r <= depth ? 1.0 / 9.0 : 0.0;
            }
        }
    }
    tint = vec4(Color.rgb * ColorModulator.rgb * seen, 1.0);
}
