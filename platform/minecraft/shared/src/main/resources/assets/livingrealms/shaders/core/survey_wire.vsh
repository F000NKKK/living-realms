#version 450

layout(location = 0) in vec3 InstanceOrigin;
layout(location = 1) in vec4 InstanceColor;

layout(push_constant) uniform SurveyFrame {
    mat4 LocalToClip;
} frame;

layout(location = 0) flat out vec4 markerColor;

// Four parallel edges per axis, two vertices per edge. Draw starts at vertex 0.
void main() {
    int edge = gl_VertexIndex / 2;
    int axis = edge / 4;
    int pair = edge % 4;
    float endpoint = float(gl_VertexIndex % 2);
    float first = float(pair & 1);
    float second = float((pair >> 1) & 1);
    vec3 corner = axis == 0 ? vec3(endpoint, first, second)
            : axis == 1 ? vec3(first, endpoint, second)
            : vec3(first, second, endpoint);
    gl_Position = frame.LocalToClip * vec4(InstanceOrigin + corner, 1.0);
    markerColor = InstanceColor;
}
