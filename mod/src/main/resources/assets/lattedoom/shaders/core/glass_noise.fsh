#version 330

uniform sampler2D Sampler0;

out vec4 fragColor;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    float level = floor(fract(sin(dot(vec2(p), vec2(12.9898, 78.233))) * 43758.5453) * 8.0);
    fragColor = vec4(texelFetch(Sampler0, p, 0).rgb * (1.0 - level / 32.0), 1.0);
}
