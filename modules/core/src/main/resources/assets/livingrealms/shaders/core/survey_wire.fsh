#version 450

layout(location = 0) flat in vec4 markerColor;
layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = markerColor;
}
