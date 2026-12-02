#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

in vec3 Position;

out vec3 ray;

void main() {
    gl_Position = ModelViewMat * vec4(Position, 1.0);
    ray = Position;
}
