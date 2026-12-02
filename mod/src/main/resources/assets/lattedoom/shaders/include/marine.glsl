// k: m22 and m32 of Minecraft's projection, as WorldPass.merge hands them
float minecraftDepth(float ours, vec2 k, bool zeroToOne) {
    float ndc = zeroToOne ? ours : ours * 2.0 - 1.0;
    float depth = 0.0;
    if (ndc > 0.0) {
        float theirs = -k.x + k.y * ndc;
        depth = zeroToOne ? theirs : theirs * 0.5 + 0.5;
    }
    return clamp(depth, 0.0, 1.0);
}

// a hair farther so a block in its plane shows, alike in merge.fsh and relight.fsh
float tie(float depth) {
    return depth * (1.0 - 1e-4);
}

float levelDepth(sampler2D depth, ivec2 p, ivec2 shown) {
    ivec2 size = textureSize(depth, 0);
    float nearest = texelFetch(depth, (2 * p + 1) * size / (2 * shown), 0).r;
    vec2 at = (vec2(p) + 0.5) * vec2(size) / vec2(shown) - 0.5;
    ivec2 i = ivec2(floor(at));
    if (i.x < 1 || i.y < 1 || i.x > size.x - 3 || i.y > size.y - 3) {
        return nearest;
    }
    vec2 f = at - vec2(i);
    float a = texelFetch(depth, i, 0).r, b = texelFetch(depth, i + ivec2(1, 0), 0).r;
    float c = texelFetch(depth, i + ivec2(0, 1), 0).r, d = texelFetch(depth, i + ivec2(1, 1), 0).r;
    float l = texelFetch(depth, i - ivec2(1, 0), 0).r, r = texelFetch(depth, i + ivec2(2, 0), 0).r;
    float u = texelFetch(depth, i - ivec2(0, 1), 0).r, w = texelFetch(depth, i + ivec2(0, 2), 0).r;
    float least = min(min(min(a, b), min(c, d)), min(min(l, r), min(u, w)));
    float slack = max(max(max(a, b), max(c, d)), max(max(l, r), max(u, w))) * 1e-4;
    bool plane = least > 0.0 && abs(a + d - b - c) <= slack && abs(l - 2.0 * a + b) <= slack && abs(a - 2.0 * b + r) <= slack
        && abs(u - 2.0 * a + c) <= slack && abs(a - 2.0 * c + w) <= slack;
    return plane ? mix(mix(a, b, f.x), mix(c, d, f.x), f.y) : nearest;
}
