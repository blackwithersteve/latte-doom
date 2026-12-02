#version 330

uniform sampler2D Sampler0;

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

out vec4 fragColor;

const float WEIGHTS[7] = float[7](0.1585, 0.1465, 0.1157, 0.0782, 0.0452, 0.0224, 0.0095);

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy), last = textureSize(Sampler0, 0) - 1;
    ivec2 step = ivec2(ColorModulator.yz);
    vec3 sum = texelFetch(Sampler0, at, 0).rgb * WEIGHTS[0];
    for (int i = 1; i < 7; i++) {
        sum += (texelFetch(Sampler0, clamp(at + step * i, ivec2(0), last), 0).rgb
            + texelFetch(Sampler0, clamp(at - step * i, ivec2(0), last), 0).rgb) * WEIGHTS[i];
    }
    fragColor = vec4(sum, 1.0);
}
