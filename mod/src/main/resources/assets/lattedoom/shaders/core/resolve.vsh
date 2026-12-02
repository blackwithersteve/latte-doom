#version 330

in vec3 Position;

void main() {
    gl_Position = vec4(Position.xy, 0.5, 1.0);
}
