#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 texCoord;
flat out vec4 attr;
out float axisDepth;
out vec3 eyePos;

void main() {
    gl_Position = ModelViewMat * vec4(Position, 1.0);
    texCoord = UV0;
    attr = Color;
    // DOOM's light depth: along the view axis on the map, ignoring pitch
    axisDepth = Position.x * TextureMat[0].x + Position.y * TextureMat[0].y;
    eyePos = Position;
}
