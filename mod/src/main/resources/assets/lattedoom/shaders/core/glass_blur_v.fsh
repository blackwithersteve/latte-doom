#version 330

uniform sampler2D Sampler0;

out vec4 fragColor;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    int h = textureSize(Sampler0, 0).y;
    vec3 sum = vec3(0.0);
    for (int i = -2; i <= 2; i++) {
        sum += texelFetch(Sampler0, ivec2(p.x, clamp(p.y + i, 0, h - 1)), 0).rgb;
    }
    fragColor = vec4(sum / 5.0, 1.0);
}
