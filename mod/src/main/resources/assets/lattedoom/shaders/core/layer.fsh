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
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec4 four = texelFetch(Sampler0, ivec2(p.x >> 2, p.y), 0);
    int c = p.x & 3;
    float v = c == 0 ? four.r : c == 1 ? four.g : c == 2 ? four.b : four.a;
    int index = int(v * 255.0 + 0.5);
    vec4 hole = TextureMat[0];
    if (index == int(TextureMat[1].x + 0.5) && float(p.x) >= hole.x && float(p.y) >= hole.y && float(p.x) < hole.z && float(p.y) < hole.w) {
        fragColor = vec4(0.0);
        return;
    }
    fragColor = vec4(texelFetch(Sampler1, ivec2(index, 0), 0).rgb, 1.0);
}
