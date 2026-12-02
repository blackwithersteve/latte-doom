#version 330

#moj_import <lattedoom:pads.glsl>
#moj_import <lattedoom:doomlight.glsl>
#moj_import <lattedoom:shadows.glsl>

// round() every byte: a normalized byte is not exactly n / 255 on every GPU
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

layout(std140) uniform Lights {
    vec4 LightCount;
    vec4 LightPlace[64];
    vec4 LightColour[64];
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Shadow0;
uniform sampler2D Shadow1;
uniform sampler2D Shadow2;
uniform sampler2D Shadow3;

in vec2 texCoord;
flat in vec4 attr;
in float axisDepth;
in vec3 eyePos;

out vec4 fragColor;

void main() {
    // derivatives first: after a discard they are undefined
    vec3 normal = normalize(cross(dFdx(eyePos), dFdy(eyePos)));
    vec4 texel = worldTexel(Sampler0, Sampler1, texCoord, attr, TextureMat);
    ivec3 parts = litParts(Sampler0, Sampler1, texCoord, texel, attr, axisDepth, TextureMat);
    vec4 colour = litColour(Sampler1, parts, attr, axisDepth, TextureMat, ColorModulator);
    int lights = int(round(LightCount.x));
    if (lights > 0 && parts.z == 0 && int(round(TextureMat[0].w)) < 0) {
        bool thing = ((int(round(attr.g * 255.0)) >> 3) & 3) == 3;
        if (dot(normal, eyePos) > 0.0) {
            normal = -normal;
        }
        vec3 sum = vec3(0.0);
        for (int i = 0; i < lights; i++) {
            vec3 d = LightPlace[i].xyz - eyePos;
            float reach = LightPlace[i].w * LightCount.z, dd = dot(d, d);
            if (dd >= reach * reach) {
                continue;
            }
            float dist = sqrt(dd), fall = 1.0 - dist / reach;
            float facing = thing ? 1.0 : clamp((dot(normal, d / max(dist, 0.001)) + 0.25) / 1.25, 0.0, 1.0);
            float seen = LightCount.w > 0.5 ? lightSeen(Shadow0, Shadow1, Shadow2, Shadow3, i, eyePos - LightPlace[i].xyz, normal) : 1.0;
            sum += LightColour[i].rgb * (fall * fall * facing * seen);
        }
        vec3 full = texelFetch(Sampler1, ivec2(parts.x, baseRow(int(round(attr.b * 255.0)), TextureMat)), 0).rgb;
        colour.rgb = min(colour.rgb + full * sum * LightCount.y, vec3(1.0));
    }
    fragColor = colour;
}
