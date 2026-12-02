#version 330

in vec2 texCoord;
in vec4 tint;

out vec4 fragColor;

void main() {
    float r = length(texCoord);
    if (r >= 1.0) {
        discard;
    }
    float a = 1.0 - r * r;
    fragColor = vec4(tint.rgb * a * a, 1.0);
}
