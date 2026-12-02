#version 330

#moj_import <lattedoom:pads.glsl>
#moj_import <lattedoom:doomlight.glsl>

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec2 texCoord;
flat in vec4 attr;
in float axisDepth;

out vec4 fragColor;

void main() {
    vec4 texel = worldTexel(Sampler0, Sampler1, texCoord, attr, TextureMat);
    ivec3 parts = litParts(Sampler0, Sampler1, texCoord, texel, attr, axisDepth, TextureMat);
    float strength = parts.z != 0 ? 1.0 : ColorModulator.z;
    if (strength <= 0.0) {
        discard;
    }
    fragColor = vec4(texelFetch(Sampler1, parts.xy, 0).rgb * strength, 1.0);
}
