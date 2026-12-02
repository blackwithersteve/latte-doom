int baseRow(int flags, mat4 frame) {
    int tint = (flags >> 1) & 127;
    return tint > 0 ? (tint - 1) * 34 : int(round(frame[1].w));
}

// a surface's COLORMAP row, as scene/DoomLight.java
int doomRow(int word, int flags, int light16, float axisDepth, mat4 frame) {
    int row = int(round(frame[0].w));
    if (row >= 0) {
        return row;
    }
    if ((flags & 1) != 0) {
        return 0;
    }
    if (((word >> 3) & 3) == 3) {
        return clamp(light16, 0, 31);
    }
    int extra = int(round(frame[0].z));
    if (((word >> 3) & 3) == 1) {
        int level = clamp(light16 + extra, 0, 15);
        int band = clamp(int(floor(axisDepth / 16.0)), 0, 127);
        int scale = 655360 / (band + 1);
        return clamp((15 - level) * 4 - (scale >> 12) / 2, 0, 31);
    }
    int level = clamp(light16 + extra + (word & 3) - 1, 0, 15);
    int rung = axisDepth <= 0.0 ? 47 : clamp(int(floor(2560.0 / axisDepth)), 0, 47);
    return clamp((15 - level) * 4 - rung / 2, 0, 31);
}

vec4 worldTexel(sampler2D art, sampler2D table, vec2 uv, vec4 attr, mat4 frame) {
    int word = int(round(attr.g * 255.0));
    if ((word & 32) != 0) {
        ivec2 t = ivec2(floor(uv * 64.0)) & 63;
        int phase = int(round(frame[3].x));
        int termRow = int(round(frame[1].x)) + 1 + (phase >> 2), col = (phase & 3) * 64;
        ivec4 atX = ivec4(round(texelFetch(table, ivec2(col + t.x, termRow), 0) * 255.0)) - 2;
        ivec4 atY = ivec4(round(texelFetch(table, ivec2(col + t.y, termRow), 0) * 255.0)) - 2;
        return texelFetch(art, ivec2((t.x + 128 + atY.x + atX.y) & 63, (t.y + 128 + atX.z + atY.w) & 63), 0);
    }
    return texture(art, uv);
}

ivec3 litParts(sampler2D art, sampler2D table, vec2 uv, vec4 texel, vec4 attr, float axisDepth, mat4 frame) {
    int word = int(round(attr.g * 255.0));
    int pad = (word & 64) != 0 ? padIndex(art, uv, axisDepth, frame, (word & 128) != 0) : -1;
    if ((word & 4) != 0 && texel.g < 0.5 && pad < 0) {
        discard;
    }
    int index = pad >= 0 ? pad : int(round(texel.r * 255.0)), source = pad >= 0 ? pad : int(round(texel.b * 255.0));
    int flags = int(round(attr.b * 255.0));
    int bmap = int(round(attr.a * 255.0));
    if (bmap > 0 && texelFetch(table, ivec2(source, int(round(frame[1].x)) + 64 + bmap), 0).r > 0.5) {
        flags |= 1;
    }
    return ivec3(index, doomRow(word, flags, int(round(attr.r * 255.0)) - 8, axisDepth, frame) + baseRow(flags, frame), flags & 1);
}

ivec2 litTexel(sampler2D art, sampler2D table, vec2 uv, vec4 texel, vec4 attr, float axisDepth, mat4 frame) {
    return litParts(art, table, uv, texel, attr, axisDepth, frame).xy;
}

const int BAYER[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);

// alpha keeps a palette index: the translucent draws read it
vec4 litColour(sampler2D table, ivec3 parts, vec4 attr, float axisDepth, mat4 frame, vec4 lighting) {
    int mode = int(round(lighting.x));
    int word = int(round(attr.g * 255.0));
    int kind = (word >> 3) & 3;
    if (mode == 0 || kind == 3 || parts.z != 0 || int(round(frame[0].w)) >= 0) {
        return texelFetch(table, parts.xy, 0);
    }
    int flags = int(round(attr.b * 255.0));
    bool plane = kind == 1;
    float lam = clamp(float(int(round(attr.r * 255.0)) - 8 + int(round(frame[0].z)) + (plane ? 0 : (word & 3) - 1)), 0.0, 15.0);
    float s = 4.0 * (15.0 - lam);
    float rf = plane ? s - 1280.0 / (min(max(axisDepth - 8.0, 0.0), 2032.0) + 16.0) + 0.5
        : s - min(1280.0 / max(axisDepth, 1e-9), 23.5) + 0.5;
    rf = clamp(min(s, rf), 0.0, 31.0);
    int r0 = int(floor(rf)), r1 = min(31, r0 + 1), base = baseRow(flags, frame);
    float f = rf - float(r0);
    vec4 c0 = texelFetch(table, ivec2(parts.x, r0 + base), 0), c1 = texelFetch(table, ivec2(parts.x, r1 + base), 0);
    if (mode == 1) {
        return vec4(mix(c0.rgb, c1.rgb, f), f < 0.5 ? c0.a : c1.a);
    }
    ivec2 d = ivec2(floor(gl_FragCoord.xy / max(lighting.y, 1.0))) & 3;
    return f > (float(BAYER[d.y * 4 + d.x]) + 0.5) / 16.0 ? c1 : c0;
}
