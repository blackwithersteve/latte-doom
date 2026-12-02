#version 330

#moj_import <lattedoom:marine.glsl>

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
    vec4 frame = TextureMat[0];
    vec4 k = TextureMat[1];
    ivec2 p = ivec2(int(gl_FragCoord.x) - int(frame.x), int(k.x) - 1 - int(gl_FragCoord.y) - int(frame.y));
    ivec2 shown = ivec2(int(frame.z), int(frame.w));
    if (p.x < 0 || p.y < 0 || p.x >= shown.x || p.y >= shown.y) {
        discard;
    }
    ivec2 c = (2 * p + 1) * textureSize(Sampler0, 0) / (2 * shown);
    float ours = levelDepth(Sampler1, p, shown);
    vec4 steve = TextureMat[2];
    if (steve.x > 0.5) {
        if (steve.y > 0.5 && ours <= 0.0) {
            discard;
        }
        gl_FragDepth = tie(ours);
        fragColor = vec4(texelFetch(Sampler0, c, 0).rgb, 1.0);
        return;
    }
    gl_FragDepth = tie(minecraftDepth(ours, k.yz, k.w > 0.5));
    fragColor = vec4(texelFetch(Sampler0, c, 0).rgb, 1.0);
}
