#version 330

uniform sampler2D Sampler0;

out vec4 fragColor;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec3 c = (texelFetch(Sampler0, p, 0).rgb + vec3(15.0, 23.0, 0.0) / 255.0) * 0.5;
    if ((p.x + p.y) % 3 == 0 && (p.y / 3) % 2 == 0) {
        c *= 1.0 - 6.0 / 32.0;
    }
    fragColor = vec4(c, 1.0);
}
