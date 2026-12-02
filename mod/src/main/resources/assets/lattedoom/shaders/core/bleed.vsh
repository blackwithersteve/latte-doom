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
    float t = ModelOffset.z / Position.z;
    gl_Position = (ModelViewMat * vec4(Position, 1.0)) * t;
    // a hair farther (reverse depth), so what stands there stays in front
    gl_Position.z -= 0.001 * abs(gl_Position.z);
    texCoord = UV0;
    attr = Color;
    axisDepth = (Position.x * TextureMat[0].x + Position.y * TextureMat[0].y) * t;
    eyePos = Position * t;
}
