layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

vec4 skyColour(vec3 ray) {
    int row = int(round(TextureMat[0].z));
    int width = int(round(TextureMat[2].x));
    int height = int(round(TextureMat[2].y));
    int mode = int(round(TextureMat[0].w));
    int colours = int(round(TextureMat[2].z));
    float forward = ray.x * TextureMat[0].x + ray.y * TextureMat[0].y;
    float frac = forward > 0.0 ? TextureMat[1].x - TextureMat[1].y * ray.z / forward : mode == 2 && ray.z < 0.0 ? 1.0e6 : -1.0e6;
    float past = frac < 0.0 ? -frac : frac - float(height);
    float reach = 0.25 * float(height);
    int cap = frac < 0.0 ? colours & 255 : colours >> 8;
    if (frac < 0.0 && mode == 1 || past >= reach && mode == 2) {
        return texelFetch(Sampler1, ivec2(cap, row), 0);
    }
    float turns;
    float depth = dot(ray, TextureMat[3].yzw);
    if (TextureMat[2].w > 0.0 && depth > 0.0) {
        float left = ray.y * TextureMat[0].x - ray.x * TextureMat[0].y;
        turns = fract(TextureMat[3].x + TextureMat[2].w * left / depth);
    } else {
        turns = fract(atan(ray.y, ray.x) * 0.15915494309189535 + TextureMat[1].z);
    }
    int column = int(floor(turns * 1024.0));
    column = int(floor(float(column) * TextureMat[1].w));
    // a flipped sky (Boom 272) has negative columns: wrap downwards, as y does
    int x = column - int(floor(float(column) / float(width))) * width;
    int y = int(floor(frac));
    if (mode == 2 && past > 0.0) {
        y = frac < 0.0 ? 0 : height - 1;
    }
    y = y - int(floor(float(y) / float(height))) * height;
    vec4 texel = texelFetch(Sampler1, ivec2(int(round(texelFetch(Sampler0, ivec2(x, clamp(y, 0, height - 1)), 0).r * 255.0)), row), 0);
    if (mode != 2 || past <= 0.0) {
        return texel;
    }
    vec4 fill = texelFetch(Sampler1, ivec2(cap, row), 0);
    float fade = smoothstep(0.0, reach, past);
    return vec4(mix(texel.rgb, fill.rgb, fade), fade < 0.5 ? texel.a : fill.a);
}
