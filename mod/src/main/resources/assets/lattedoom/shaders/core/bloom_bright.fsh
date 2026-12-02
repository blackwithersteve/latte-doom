#version 330

uniform sampler2D Sampler0;

out vec4 fragColor;

void main() {
    ivec2 last = textureSize(Sampler0, 0) - 1, at = ivec2(gl_FragCoord.xy * 2.0);
    vec3 sum = vec3(0.0);
    for (int k = 0; k < 4; k++) {
        sum += texelFetch(Sampler0, clamp(at + ivec2(k & 1, k >> 1), ivec2(0), last), 0).rgb;
    }
    fragColor = vec4(sum * 0.25, 1.0);
}
