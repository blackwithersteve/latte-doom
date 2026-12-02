#version 330

#moj_import <lattedoom:sky.glsl>

in vec3 ray;

out vec4 fragColor;

void main() {
    fragColor = skyColour(ray);
}
