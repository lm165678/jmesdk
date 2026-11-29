// GLRenderer binds outFragData[i] to attachment i before linking GLSL150.
out vec4 outFragData[5];
uniform int m_DeferredShadingId;
uniform bool g_ShadowReceive;

void main() {
    outFragData[0] = vec4(gbuffer0.rgb, float(m_DeferredShadingId) + (g_ShadowReceive ? 0.0 : 0.25));
    outFragData[1] = gbuffer1;
    outFragData[2] = gbuffer2;
    outFragData[3] = gbuffer3;
    outFragData[4] = gbuffer4;
}
