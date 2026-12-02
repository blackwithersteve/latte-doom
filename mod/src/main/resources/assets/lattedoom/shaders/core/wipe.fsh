#version 330

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform sampler2D Sampler5;
uniform sampler2D Sampler6;

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

out vec4 fragColor;

int packedAt(sampler2D s, ivec2 f) {
    vec4 four = texelFetch(s, ivec2(f.x >> 2, f.y), 0);
    int c = f.x & 3;
    float v = c == 0 ? four.r : c == 1 ? four.g : c == 2 ? four.b : four.a;
    return int(v * 255.0 + 0.5);
}

// v_flextran.c Col2RGB8[x][i]
uint col2rgb8(int x, int i) {
    ivec3 c = ivec3(round(texelFetch(Sampler6, ivec2(i, 32), 0).rgb * 255.0));
    return uint((c.r * x) >> 4) << 20 | uint((c.g * x) >> 4) | uint((c.b * x) >> 4) << 10;
}

// f_wipe.c wipe_doCrossfade: old index s under new index e
int blend(int fade, int s, int e) {
    uint v = (col2rgb8(fade, e) + col2rgb8(64 - fade, s)) | 0x1f07c1fu;
    uint k = v & (v >> 15);
    return int(round(texelFetch(Sampler6, ivec2(int(k & 1023u), int(k >> 10)), 0).r * 255.0));
}

vec3 colour(int i) {
    return texelFetch(Sampler1, ivec2(i, 0), 0).rgb;
}

bool inside(vec4 r, ivec2 f) {
    return float(f.x) >= r.x && float(f.y) >= r.y && float(f.x) < r.z && float(f.y) < r.w;
}

int dropAt(int x) {
    vec4 t = texelFetch(Sampler2, ivec2(x, 0), 0);
    return int(t.r * 255.0 + 0.5) + 256 * int(t.g * 255.0 + 0.5) - 1;
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    ivec2 fs = ivec2(TextureMat[3].xy + 0.5), ts = ivec2(TextureMat[3].zw + 0.5);
    ivec2 f = ivec2(((2 * p.x + 1) * fs.x) / (2 * ts.x), ((2 * p.y + 1) * fs.y) / (2 * ts.y));
    int kind = int(TextureMat[0].x + 0.5), fade = int(TextureMat[0].y + 0.5);
    int sentinel = int(TextureMat[0].z + 0.5), marker = int(TextureMat[0].w + 0.5);
    bool steve = ModelViewMat[0].x > 0.5, haveOld = ModelViewMat[0].y > 0.5, haveNew = ModelViewMat[0].z > 0.5;
    ivec2 op = steve ? ivec2(ModelViewMat[1].xy + 0.5) + p : p * textureSize(Sampler4, 0) / ts;
    if (steve && ModelViewMat[0].w > 0.5) {
        op.y = int(ModelViewMat[0].w + 0.5) - 1 - op.y;
    }
    vec4 oldTexel = texelFetch(Sampler4, op, 0);
    vec4 newTexel = texelFetch(Sampler5, p * textureSize(Sampler5, 0) / ts, 0);
    int oldIndex = int(round(oldTexel.a * 255.0)), newIndex = int(round(newTexel.a * 255.0));
    int w = packedAt(Sampler0, f);
    bool inOld = inside(TextureMat[1], f);
    bool inNew = (steve || haveNew) && inside(TextureMat[2], f);
    if (kind == 1) {
        vec4 o = TextureMat[1];
        int d = dropAt(f.x);
        if (w == marker && haveOld && d >= 0 && float(f.x) >= o.x && float(f.x) < o.z && float(f.y) >= o.y + float(d)
            && float(f.y) < o.w + float(d)) {
            ivec2 src = ivec2(f.x, f.y - d) * textureSize(Sampler4, 0) / fs;
            fragColor = vec4(colour(int(round(texelFetch(Sampler4, src, 0).a * 255.0))), 1.0);
            return;
        }
        fragColor = w == sentinel && inNew ? vec4(colour(newIndex), 1.0) : vec4(colour(w), 1.0);
        return;
    }
    if (kind == 2) {
        int s0 = packedAt(Sampler2, f), e0 = packedAt(Sampler3, f);
        bool ov = s0 == marker && inOld, nv = e0 == sentinel && inNew;
        if ((!ov && !nv) || blend(fade, s0, e0) != w) {
            fragColor = vec4(colour(w), 1.0);
        } else if (steve) {
            float a = float(64 - fade) / 64.0;
            vec3 s = ov ? (haveOld ? oldTexel.rgb : colour(sentinel)) : colour(s0);
            fragColor = nv ? vec4(s, a) : vec4(s * a + colour(e0) * (1.0 - a), 1.0);
        } else {
            fragColor = vec4(colour(blend(fade, ov ? (haveOld ? oldIndex : sentinel) : s0, nv ? newIndex : e0)), 1.0);
        }
        return;
    }
    if (w == marker && inOld) {
        if (haveOld) {
            fragColor = vec4(steve ? oldTexel.rgb : colour(oldIndex), 1.0);
            return;
        }
        w = sentinel;
    }
    fragColor = w == sentinel && inNew ? (steve ? vec4(0.0) : vec4(colour(newIndex), 1.0)) : vec4(colour(w), 1.0);
}
