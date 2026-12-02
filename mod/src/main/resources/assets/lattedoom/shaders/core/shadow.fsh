#version 330

#moj_import <lattedoom:shadows.glsl>

uniform sampler2D Sampler0;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 more1;
layout(location = 2) out vec4 more2;
layout(location = 3) out vec4 more3;

void main() {
    int light = int(gl_FragCoord.y);
    float angle = gl_FragCoord.x * (6.28318530718 / 1024.0) - 3.14159265359;
    vec2 dir = vec2(cos(angle), sin(angle));
    int first = numberAt(Sampler0, 2 * light), count = numberAt(Sampler0, 2 * light + 1);
    float full = 4096.0;
    float t[7], h[7];
    for (int j = 0; j < 7; j++) {
        t[j] = 4096.0;
        h[j] = 0.0;
    }
    for (int k = 0; k < count; k++) {
        int at = 128 + (first + k) * 5;
        vec2 a = vec2(numberAt(Sampler0, at), numberAt(Sampler0, at + 1)) / 65536.0;
        vec2 e = vec2(numberAt(Sampler0, at + 2), numberAt(Sampler0, at + 3)) / 65536.0 - a;
        float det = e.x * dir.y - dir.x * e.y;
        if (abs(det) < 1e-9) {
            continue;
        }
        float d = (e.x * a.y - a.x * e.y) / det, s = (dir.x * a.y - dir.y * a.x) / det;
        if (d <= 0.0 || s < 0.0 || s > 1.0) {
            continue;
        }
        int heights = numberAt(Sampler0, at + 4);
        if (heights < 0) {
            full = min(full, d);
        } else if (d < t[6]) {
            int j = 6;
            while (j > 0 && t[j - 1] > d) {
                t[j] = t[j - 1];
                h[j] = h[j - 1];
                j--;
            }
            t[j] = d;
            h[j] = float(heights);
        }
    }
    fragColor = vec4(full, t[0], h[0], t[1]);
    more1 = vec4(h[1], t[2], h[2], t[3]);
    more2 = vec4(h[3], t[4], h[4], t[5]);
    more3 = vec4(h[5], t[6], h[6], 0.0);
}
