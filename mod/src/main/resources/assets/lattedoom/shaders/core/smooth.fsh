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

vec4 tap(ivec2 t, ivec2 size, bool level) {
    t = clamp(t, ivec2(0), size - 1);
    vec4 c = texelFetch(Sampler0, t, 0);
    float a = level ? 1.0 - texelFetch(Sampler1, t, 0).a : c.a;
    return vec4(c.rgb * a, a);
}

void main() {
    vec2 src = TextureMat[0].xy, shown = TextureMat[0].zw;
    ivec2 size = ivec2(src + 0.5);
    bool level = TextureMat[1].x > 0.5;
    vec2 box = clamp(src / shown, 1e-5, 1.0);
    vec2 tx = gl_FragCoord.xy * src / shown - 0.5 * box;
    vec2 base = floor(tx);
    vec2 f = smoothstep(vec2(1.0) - box, vec2(1.0), tx - base);
    ivec2 i = ivec2(base);
    vec4 c = mix(mix(tap(i, size, level), tap(i + ivec2(1, 0), size, level), f.x),
        mix(tap(i + ivec2(0, 1), size, level), tap(i + ivec2(1, 1), size, level), f.x), f.y);
    if (level) {
        fragColor = vec4(c.a > 0.0 ? c.rgb / c.a : texelFetch(Sampler0, clamp(i, ivec2(0), size - 1), 0).rgb, 1.0);
        return;
    }
    fragColor = c.a > 0.0 ? vec4(c.rgb / c.a, c.a) : vec4(0.0);
}
