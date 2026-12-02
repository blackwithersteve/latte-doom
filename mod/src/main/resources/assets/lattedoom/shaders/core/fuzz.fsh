#version 330

// Woof fuzzes in place: a cell reading a fuzzed cell above darkens it again
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

in vec2 texCoord;

out vec4 fragColor;

const int JITTER[50] = int[50](1, -1, 1, -1, 1, 1, -1, 1, 1, -1, 1, 1, 1, -1, 1, 1, 1, -1, -1, -1, -1, 1, -1, -1, 1,
    1, 1, 1, -1, 1, -1, 1, 1, -1, -1, 1, 1, -1, -1, -1, -1, 1, 1, 1, 1, -1, 1, 1, -1, 1);

const int DARK[50] = int[50](4, 0, 6, 0, 6, 6, 0, 6, 6, 0, 6, 6, 6, 0, 6, 8, 6, 0, 0, 0, 0, 4, 0, 0, 6, 6, 6, 6, 0, 4, 0, 6, 6,
    0, 0, 6, 6, 0, 0, 0, 0, 6, 6, 6, 6, 0, 6, 6, 0, 6);

bool covered(vec2 uv) {
    return uv.x >= 0.0 && uv.x < 1.0 && uv.y >= 0.0 && uv.y < 1.0 && texture(Sampler0, uv).g >= 0.5;
}

int behind(float x, float y) {
    ivec2 at = clamp(ivec2(int(x), int(y)), ivec2(0), textureSize(Sampler2, 0) - 1);
    return int(round(texelFetch(Sampler2, at, 0).a * 255.0));
}

int lookup(int index, int row) {
    return int(round(texelFetch(Sampler1, ivec2(index, row), 0).a * 255.0));
}

void main() {
    int style = int(round(TextureMat[2].x));
    int base = int(round(TextureMat[1].w));
    vec2 frag = gl_FragCoord.xy;
    int there;
    if (style == 2) {
        if (!covered(texCoord)) {
            discard;
        }
        there = lookup(behind(frag.x, frag.y), base + 8);
    } else {
        float cell = max(TextureMat[1].z, 1.0);
        vec2 du = dFdx(texCoord), dv = dFdy(texCoord);
        ivec2 block = ivec2(floor(frag / cell));
        float left = floor(float(block.x) * cell) + 0.5;
        float row = floor(float(block.y) * cell) + 0.5;
        vec2 uv = texCoord + du * (left - frag.x);
        if (!covered(uv)) {
            discard;
        }
        int pos = (block.y + block.x * 7 + int(round(TextureMat[1].y))) % 50;
        int cellY = block.y;
        if (style == 1) {
            int links = 0, dark = 6;
            float source = row;
            for (int i = 0; i < 6; i++) {
                if (!covered(uv + dv * (row - 1.0 - frag.y))) {
                    source = row;
                    for (int k = 0; k < 16 && float(k) < cell; k++) {
                        if (covered(uv + dv * (row + float(k) - frag.y))) {
                            source = row + float(k);
                            break;
                        }
                    }
                    dark = 6;
                    break;
                }
                if (JITTER[pos] > 0) {
                    source = row + 1.0;
                    dark = DARK[pos];
                    break;
                }
                links++;
                cellY--;
                row = floor(float(cellY) * cell) + 0.5;
                pos = (pos + 49) % 50;
            }
            there = lookup(behind(left, source), base + dark);
            for (int i = 0; i < links; i++) {
                there = lookup(there, base);
            }
        } else {
            int times = 0;
            float source = row;
            for (int i = 0; i < 6; i++) {
                times++;
                if (JITTER[pos] > 0) {
                    source = row + 1.0;
                    break;
                }
                source = row - 1.0;
                if (i == 5 || !covered(uv + dv * (source - frag.y))) {
                    break;
                }
                cellY--;
                row = floor(float(cellY) * cell) + 0.5;
                pos = (pos + 49) % 50;
            }
            there = behind(left, source);
            for (int i = 0; i < times; i++) {
                there = lookup(there, base + 6);
            }
        }
    }
    fragColor = texelFetch(Sampler1, ivec2(there, int(round(TextureMat[1].x))), 0);
}
