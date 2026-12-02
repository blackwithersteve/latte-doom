#version 330

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform sampler2D Sampler3;

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

out vec4 fragColor;

float distanceAt(ivec2 at) {
    vec2 size = vec2(textureSize(Sampler2, 0));
    float d = texelFetch(Sampler2, at, 0).r;
    vec4 p = TextureMat * vec4((vec2(at) + 0.5) / size * 2.0 - 1.0, ColorModulator.z > 0.5 ? d : d * 2.0 - 1.0, 1.0);
    return length(p.xyz / p.w);
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    // the alpha keeps the palette index the glass reads
    vec4 picture = texelFetch(Sampler0, at, 0);
    if (texelFetch(Sampler2, at, 0).r <= 0.0 || texelFetch(Sampler3, at, 0).r > 0.5) {
        fragColor = ColorModulator.w > 0.5 ? vec4(1.0) : picture;
        return;
    }
    ivec2 last = textureSize(Sampler1, 0) - 1, full = textureSize(Sampler2, 0) - 1, cell = at / 2;
    float here = distanceAt(at), sum = 0.0, weight = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 h = clamp(cell + ivec2(x, y), ivec2(0), last);
            vec2 a = texelFetch(Sampler1, h, 0).rg;
            if (a.g < 0.5 && abs(distanceAt(min(h * 2, full)) - here) <= here * 0.03) {
                sum += a.r;
                weight += 1.0;
            }
        }
    }
    float ao = weight > 0.0 ? sum / weight : 1.0;
    fragColor = ColorModulator.w > 0.5 ? vec4(vec3(ao), picture.a) : vec4(picture.rgb * mix(1.0, ao, ColorModulator.x), picture.a);
}
