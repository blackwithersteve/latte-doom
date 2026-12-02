#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 texCoord;
flat in vec4 attr;

out vec4 fragColor;

void main() {
    if (TextureMat[2].z > 0.5) {
        float cell = max(TextureMat[1].z, 1.0);
        float left = floor(floor(gl_FragCoord.x / cell) * cell) + 0.5;
        vec2 uv = texCoord + dFdx(texCoord) * (left - gl_FragCoord.x);
        if (uv.x < 0.0 || uv.x >= 1.0 || uv.y < 0.0 || uv.y >= 1.0 || texture(Sampler0, uv).g < 0.5) {
            discard;
        }
    } else {
        int word = int(round(attr.g * 255.0));
        if ((word & 4) != 0 && texture(Sampler0, texCoord).g < 0.5) {
            discard;
        }
    }
    gl_FragDepth = TextureMat[2].y;
    fragColor = vec4(0.0);
}
