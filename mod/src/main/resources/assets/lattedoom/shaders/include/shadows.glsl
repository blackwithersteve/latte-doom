// a 32-bit number, low byte first: Minecraft uploads every texture as bytes
int numberAt(sampler2D numbers, int i) {
    uvec4 b = uvec4(round(texelFetch(numbers, ivec2(i & 1023, i >> 10), 0) * 255.0));
    return int(b.r | (b.g << 8u) | (b.b << 16u) | (b.a << 24u));
}

bool stops(float t, float heights, float slope, float d, float bias) {
    int c = int(heights);
    float z = slope * t;
    return t < d - bias && z > float(c & 4095) - 2047.5 && z < float(c >> 12) - 2048.5;
}

float lightSeen(sampler2D s0, sampler2D s1, sampler2D s2, sampler2D s3, int light, vec3 fromLight, vec3 normal) {
    float far = length(fromLight.xy);
    if (far < 0.5) {
        return 1.0;
    }
    float slope = fromLight.z / far, plane = dot(normal, fromLight), bias = plane > 0.0 ? -1.0 : 1.0;
    int u = int(floor((atan(fromLight.y, fromLight.x) + 3.14159265359) * (1024.0 / 6.28318530718)));
    float seen = 0.0;
    for (int k = -1; k <= 1; k++) {
        int v = (u + k) & 1023;
        float angle = (float(v) + 0.5) * (6.28318530718 / 1024.0) - 3.14159265359;
        float across = dot(normal, vec3(cos(angle), sin(angle), slope)), meets = plane / across;
        float d = abs(across) > 0.001 && meets > 0.0 ? meets : far;
        ivec2 at = ivec2(v, light);
        vec4 a = texelFetch(s0, at, 0), b = texelFetch(s1, at, 0), c = texelFetch(s2, at, 0), e = texelFetch(s3, at, 0);
        bool open = d <= a.x + bias && !stops(a.y, a.z, slope, d, bias) && !stops(a.w, b.x, slope, d, bias)
            && !stops(b.y, b.z, slope, d, bias) && !stops(b.w, c.x, slope, d, bias) && !stops(c.y, c.z, slope, d, bias)
            && !stops(c.w, e.x, slope, d, bias) && !stops(e.y, e.z, slope, d, bias);
        seen += open ? 1.0 : 0.0;
    }
    return seen / 3.0;
}
