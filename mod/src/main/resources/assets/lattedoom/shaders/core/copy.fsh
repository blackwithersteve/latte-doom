#version 330

uniform sampler2D Sampler0;

out vec4 fragColor;

void main() {
    fragColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);
}
