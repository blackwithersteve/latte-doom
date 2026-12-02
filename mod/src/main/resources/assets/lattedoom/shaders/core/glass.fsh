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
uniform sampler2D Sampler2;
uniform sampler2D Sampler3;

in vec2 texCoord;
flat in vec4 attr;
in float axisDepth;

out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord);
    int ours = int(round(texelFetch(Sampler1, litTexel(Sampler0, Sampler1, texCoord, texel, attr, axisDepth, TextureMat), 0).a * 255.0));
    int there = int(round(texelFetch(Sampler2, ivec2(gl_FragCoord.xy), 0).a * 255.0));
    int both = int(round(texelFetch(Sampler3, ivec2(ours, there), 0).r * 255.0));
    fragColor = texelFetch(Sampler1, ivec2(both, int(round(TextureMat[1].x))), 0);
}
