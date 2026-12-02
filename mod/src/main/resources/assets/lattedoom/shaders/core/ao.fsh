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

const int SAMPLES = 16;

vec3 eyeAt(ivec2 at) {
    vec2 size = vec2(textureSize(Sampler1, 0));
    float d = texelFetch(Sampler1, at, 0).r;
    vec4 p = TextureMat * vec4((vec2(at) + 0.5) / size * 2.0 - 1.0, ColorModulator.z > 0.5 ? d : d * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

bool skyAt(ivec2 at) {
    return texelFetch(Sampler1, at, 0).r <= 0.0 || texelFetch(Sampler0, at, 0).r > 0.5;
}

vec3 slope(ivec2 at, ivec2 step, vec3 p) {
    bool ahead = !skyAt(at + step), behind = !skyAt(at - step);
    vec3 a = ahead ? eyeAt(at + step) - p : vec3(0.0), b = behind ? p - eyeAt(at - step) : vec3(0.0);
    return ahead && (!behind || dot(a, a) < dot(b, b)) ? a : b;
}

void main() {
    ivec2 size = textureSize(Sampler1, 0);
    ivec2 at = ivec2(gl_FragCoord.xy) * 2;
    if (skyAt(at)) {
        fragColor = vec4(1.0, 1.0, 0.0, 1.0);
        return;
    }
    if (any(lessThan(at, ivec2(1))) || any(greaterThanEqual(at, size - 1))) {
        fragColor = vec4(1.0, 0.0, 0.0, 1.0);
        return;
    }
    vec3 p = eyeAt(at);
    vec3 c = cross(slope(at, ivec2(1, 0), p), slope(at, ivec2(0, 1), p));
    if (dot(c, c) <= 0.0) {
        fragColor = vec4(1.0, 0.0, 0.0, 1.0);
        return;
    }
    vec3 n = normalize(c);
    if (dot(n, p) > 0.0) {
        n = -n;
    }
    vec3 t = normalize(cross(n, abs(n.z) < 0.9 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0)));
    vec3 b = cross(n, t);
    float radius = ColorModulator.y;
    float turn = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
    float hidden = 0.0;
    for (int i = 0; i < SAMPLES; i++) {
        float a = turn + float(i) * 2.3999632;
        float r = radius * (float(i) + 0.5) / float(SAMPLES);
        float h = 0.25 + 0.7 * fract(float(i) * 0.618034);
        vec3 s = p + (t * cos(a) + b * sin(a)) * (r * sqrt(1.0 - h * h)) + n * (r * h);
        vec4 c = ModelViewMat * vec4(s, 1.0);
        if (c.w <= 0.0) {
            continue;
        }
        ivec2 seen = ivec2((c.xy / c.w * 0.5 + 0.5) * vec2(size));
        if (any(lessThan(seen, ivec2(0))) || any(greaterThanEqual(seen, size)) || skyAt(seen)) {
            continue;
        }
        vec3 q = eyeAt(seen);
        if (length(q) < length(s) - 1.0) {
            hidden += clamp(radius / max(length(q - p), 1e-3) - 0.5, 0.0, 1.0);
        }
    }
    fragColor = vec4(1.0 - hidden / float(SAMPLES), 0.0, 0.0, 1.0);
}
