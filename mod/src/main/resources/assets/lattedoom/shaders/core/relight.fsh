#version 330

#moj_import <lattedoom:marine.glsl>
#moj_import <lattedoom:shadows.glsl>

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

layout(std140) uniform Lights {
    vec4 LightCount;
    vec4 LightPlace[64];
    vec4 LightColour[64];
};

layout(std140) uniform Glowing {
    vec4 GlowingCount;
    vec4 GlowingLow[64];
    vec4 GlowingHigh[64];
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform sampler2D Shadow0;
uniform sampler2D Shadow1;
uniform sampler2D Shadow2;
uniform sampler2D Shadow3;

out vec4 fragColor;

vec3 placeAt(ivec2 q, float z, bool zeroToOne) {
    vec2 ndc = (vec2(q) + 0.5) / vec2(textureSize(Sampler1, 0)) * 2.0 - 1.0;
    vec4 at = ModelViewMat * vec4(ndc, zeroToOne ? z : z * 2.0 - 1.0, 1.0);
    return at.xyz / at.w;
}

vec3 across(ivec2 px, ivec2 by, float z, vec3 here, bool zeroToOne) {
    ivec2 last = textureSize(Sampler1, 0) - 1;
    ivec2 l1 = px - by, l2 = px - 2 * by, r1 = px + by, r2 = px + 2 * by;
    bool left = all(greaterThanEqual(l2, ivec2(0))), right = all(lessThanEqual(r2, last));
    float dl1 = texelFetch(Sampler1, clamp(l1, ivec2(0), last), 0).r, dl2 = texelFetch(Sampler1, clamp(l2, ivec2(0), last), 0).r;
    float dr1 = texelFetch(Sampler1, clamp(r1, ivec2(0), last), 0).r, dr2 = texelFetch(Sampler1, clamp(r2, ivec2(0), last), 0).r;
    bool ahead = right && (!left || abs(2.0 * dr1 - dr2 - z) < abs(2.0 * dl1 - dl2 - z));
    return ahead ? placeAt(r1, dr1, zeroToOne) - here : here - placeAt(l1, dl1, zeroToOne);
}

// r_main.c R_PointInSubsector; a child with the top bit set is a subsector
int sectorAt(vec2 p, int nodes, int subs) {
    int ss = 0;
    int n = nodes - 1;
    for (int k = 0; k < 256 && n >= 0; k++) {
        int at = n * 6;
        vec2 o = vec2(numberAt(Sampler3, at), numberAt(Sampler3, at + 1)) / 65536.0;
        vec2 d = vec2(numberAt(Sampler3, at + 2), numberAt(Sampler3, at + 3)) / 65536.0;
        int child = numberAt(Sampler3, at + ((p.y - o.y) * d.x < d.y * (p.x - o.x) ? 4 : 5));
        if (child < 0) {
            ss = child & 0x7FFFFFFF;
            break;
        }
        n = child;
    }
    return numberAt(Sampler3, subs + ss);
}

// scene/DoomLight.wallRow
int wallRow(int light16, int extra, float depth) {
    int level = clamp(light16 + extra, 0, 15);
    int rung = depth <= 0.0 ? 47 : clamp(int(floor(2560.0 / depth)), 0, 47);
    return clamp((15 - level) * 4 - rung / 2, 0, 31);
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec4 a = TextureMat[0], b = TextureMat[1], c = TextureMat[2], d = TextureMat[3];
    bool zeroToOne = d.w > 0.5;
    float mine = texelFetch(Sampler1, px, 0).r;
    vec3 eyePos = placeAt(px, mine, zeroToOne);
    bool hand = c.w > 0.5;
    int fixedRow = int(round(a.w));
    int row, base;
    if (hand) {
        if (mine <= 0.0) {
            discard;
        }
        row = int(round(d.x));
        base = int(round(d.y));
    } else {
        // the level's depth as merge.fsh wrote it
        bool marine = b.w > 0.5;
        vec4 frame = marine ? ColorModulator : vec4(0.0, 0.0, vec2(textureSize(Sampler1, 0)));
        ivec2 p = ivec2(px.x - int(frame.x), int(round(d.z)) - 1 - px.y - int(frame.y));
        ivec2 shown = ivec2(int(frame.z), int(frame.w));
        if (p.x < 0 || p.y < 0 || p.x >= shown.x || p.y >= shown.y) {
            discard;
        }
        float level = levelDepth(Sampler2, p, shown);
        if (marine) {
            level = minecraftDepth(level, ModelOffset.xy, zeroToOne);
        }
        level = tie(level);
        level += level * 1e-6 + (zeroToOne ? 1e-10 : 2e-7);
        if (mine <= level) {
            discard;
        }
        // a unit toward the eye: a face on a line between two sectors takes the one it faces
        vec2 nearer = b.xy + eyePos.xy * (1.0 - 1.0 / max(length(eyePos), 1.0));
        int sector = numberAt(Sampler3, int(round(c.y)) * 1024 + sectorAt(nearer, int(round(b.z)), int(round(c.x))));
        row = fixedRow >= 0 ? fixedRow : wallRow((sector & 255) >> 4, int(round(a.z)), eyePos.x * a.x + eyePos.y * a.y);
        base = (sector >> 8) & 65535;
    }
    vec3 normal = vec3(0.0, 0.0, 1.0);
    if (!hand) {
        normal = normalize(cross(across(px, ivec2(1, 0), mine, eyePos, zeroToOne), across(px, ivec2(0, 1), mine, eyePos, zeroToOne)));
        vec3 along = abs(normal);
        float most = max(along.x, max(along.y, along.z));
        if (most > 0.98) {
            normal = step(vec3(most), along) * sign(normal);
        }
        if (dot(normal, eyePos) > 0.0) {
            normal = -normal;
        }
        for (int i = 0; i < int(round(GlowingCount.x)); i++) {
            vec3 low = GlowingLow[i].xyz, high = GlowingHigh[i].xyz;
            if (all(greaterThan(eyePos, low - 0.1)) && all(lessThan(eyePos, high + 0.1)) && dot(normal, eyePos - (low + high) * 0.5) > 0.0) {
                discard;
            }
        }
    }
    int white = int(round(c.z));
    vec4 src = texelFetch(Sampler0, px, 0);
    vec3 plain = texelFetch(Sampler4, ivec2(white, 0), 0).rgb;
    vec3 colour = src.rgb * texelFetch(Sampler4, ivec2(white, base + row), 0).rgb / max(plain, vec3(1.0 / 255.0));
    int lights = int(round(LightCount.x));
    if (!hand && lights > 0 && fixedRow < 0) {
        vec3 sum = vec3(0.0);
        for (int i = 0; i < lights; i++) {
            vec3 toLight = LightPlace[i].xyz - eyePos;
            float reach = LightPlace[i].w * LightCount.z, dd = dot(toLight, toLight);
            if (dd >= reach * reach) {
                continue;
            }
            float dist = sqrt(dd), fall = 1.0 - dist / reach;
            float facing = clamp((dot(normal, toLight / max(dist, 0.001)) + 0.25) / 1.25, 0.0, 1.0);
            float seen = LightCount.w > 0.5 ? lightSeen(Shadow0, Shadow1, Shadow2, Shadow3, i, eyePos - LightPlace[i].xyz, normal) : 1.0;
            sum += LightColour[i].rgb * (fall * fall * facing * seen);
        }
        colour += src.rgb * sum * LightCount.y;
    }
    fragColor = vec4(min(colour, vec3(1.0)), src.a);
}
