// PBR-specific records consumed by the engine PbrModel decoder.
void main() {
    {
        float metalness = clamp(metallic, 0.0, 1.0);
        float normalLengthSq = dot(worldNormal, worldNormal);
        vec3 surfaceNormal = normalLengthSq > 0.000001
                ? worldNormal * inversesqrt(normalLengthSq) : vec3(0.0, 0.0, 1.0);
        vec3 diffuse = baseColor.rgb * (1.0 - metalness);
        vec3 reflectance = mix(vec3(0.04), baseColor.rgb, metalness);
        vec3 indirect = ambientLightColor.rgb * baseColor.rgb * clamp(ao, 0.0, 1.0) + emissive;
        gbuffer0 = vec4(diffuse, 0.0);
        gbuffer1 = vec4(surfaceNormal, clamp(roughness, 0.0001, 1.0));
        gbuffer2 = vec4(reflectance, 0.0);
        gbuffer3 = vec4(indirect, baseColor.a);
        gbuffer4 = vec4(0.0);
    }
}
