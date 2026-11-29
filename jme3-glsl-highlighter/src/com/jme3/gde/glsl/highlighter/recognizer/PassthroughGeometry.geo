// Requires GeometryShader GLSL150 (OpenGL 3.2).
// Position-only example. Forward any additional VS/FS varyings explicitly.
layout(triangles) in;
layout(triangle_strip, max_vertices = 3) out;

void main() {
    for (int vertex = 0; vertex < 3; vertex++) {
        gl_Position = gl_in[vertex].gl_Position;
        EmitVertex();
    }
    EndPrimitive();
}
