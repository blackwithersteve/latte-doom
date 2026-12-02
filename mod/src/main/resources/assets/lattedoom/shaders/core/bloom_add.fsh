#version 330

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

out vec4 fragColor;

void main() {
    vec3 picture = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0).rgb;
    vec3 glow = texture(Sampler1, gl_FragCoord.xy / vec2(textureSize(Sampler0, 0))).rgb;
    fragColor = vec4(1.0 - (1.0 - picture) * (1.0 - min(glow * ColorModulator.x, vec3(1.0))), 1.0);
}
