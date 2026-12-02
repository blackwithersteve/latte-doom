int padIndex(sampler2D art, vec2 uv, float depth, mat4 m, bool down) {
    float focal = abs(m[2].w);
    if (focal <= 0.0 || depth <= 0.0) {
        return -1;
    }
    ivec2 size = textureSize(art, 0);
    int h = size.y;
    float s = focal / depth;
    float yc = gl_FragCoord.y * m[3].w;
    int y = int(floor(yc));
    float rt = uv.y * float(h) - (yc - float(y)) / s;
    float kf = floor(rt + 0.5);
    int k = int(kf);
    if (k < 0 || k > h) {
        return -1;
    }
    int x = int(mod(floor(uv.x * float(size.x)), float(size.x)));
    bool here = k < h && texelFetch(art, ivec2(x, min(k, h - 1)), 0).g >= 0.5;
    bool above = k > 0 && texelFetch(art, ivec2(x, max(k - 1, 0)), 0).g >= 0.5;
    bool start = here && !above, end = above && !here;
    float v = 65536.0 * s, near = floor(v + 0.5);
    float scaleF = abs(v - near) < 0.1 ? near - (down ? 1.0 : 0.0) : floor(v);
    if ((!start && !end) || scaleF < 1.0 || scaleF > 2147483647.0) {
        return -1;
    }
    uint scale = uint(scaleF);
    uint iscale = 0xFFFFFFFFu / scale;
    float center = m[3].y;
    bool hit;
    if (abs(rt - kf) < 1.0e-3 && m[2].w > 0.0) {
        int c = int(round(center));
        uint f = uint(round(m[3].z));
        int mu = int(round(kf - float(y - c) / s - float(f) / 65536.0));
        uint fs = f * (scale >> 16) + ((f * (scale & 0xFFFFu) + 65535u) >> 16);
        int delta = int(uint(c - y) * 65536u + scale * uint(k - mu) - fs);
        int g = int(uint(mu - k) * 65536u + f + uint(y - c) * iscale);
        hit = start ? delta <= 0 && delta > -65536 && g < 0 && g >= -65536 : delta > 0 && delta <= 65536 && g >= 0 && g < 65536;
    } else {
        float band = abs(float(y) - center) * (4294967296.0 / scaleF - float(iscale)) / 65536.0;
        float dr = rt - kf;
        hit = start ? float(y) > center && dr >= 0.0 && dr < band : float(y) < center && dr < 0.0 && dr > -band;
    }
    if (!hit) {
        return -1;
    }
    if (start && k == 0) {
        return 0;
    }
    return int(round(texelFetch(art, ivec2(x, k % h), 0).a * 255.0));
}
