// ShaderNode generation uses GLSL150. GLRenderer binds outFragData[i] to color
// attachment i before linking, so this uses the native PBR MRT layout without
// relying on a newer GLSL version for layout(location) qualifiers.
out vec4 outFragData[5];
uniform int m_DeferredShadingId;
uniform bool g_ShadowReceive;

void main() {
    {
        float metalness = clamp(metallic, 0.0, 1.0);
        float normalLengthSq = dot(worldNormal, worldNormal);
        vec3 surfaceNormal = normalLengthSq > 0.000001
                ? worldNormal * inversesqrt(normalLengthSq) : vec3(0.0, 0.0, 1.0);
        vec3 diffuse = baseColor.rgb * (1.0 - metalness);
        vec3 reflectance = mix(vec3(0.04), baseColor.rgb, metalness);
        vec3 indirect = ambientLightColor.rgb * baseColor.rgb * clamp(ao, 0.0, 1.0) + emissive;
        // PbrModel decodes the packed diffuse, roughness, F0, indirect light
        // and fog/exposure flags. Use the shared model/receiver header in .a.
        outFragData[0] = vec4(diffuse, float(m_DeferredShadingId) + (g_ShadowReceive ? 0.0 : 0.25));
        outFragData[1] = vec4(surfaceNormal, clamp(roughness, 0.0001, 1.0));
        outFragData[2] = vec4(reflectance, 0.0);
        outFragData[3] = vec4(indirect, baseColor.a);
        outFragData[4] = vec4(0.0);
    }
}
