#import "Common/ShaderLib/Lighting.glsllib"

// Forward metallic-roughness direct lighting and diffuse ambient.
// Standalone BRDF avoids depending on the shader generator's import order.
void main() {
    {
        vec3 normal = normalize(worldNormal);
        vec3 viewDirection = normalize(viewDir);
        vec4 lightVector;
        vec3 lightDistance;
        lightComputeDir(worldPosition, lightColor.w, lightPosition, lightVector, lightDistance);
        float attenuation = lightVector.w;
        // The light type is uniform for each MultiPass draw. Only spots have a valid cone.
        if (lightColor.w > 1.5) {
            vec3 spotDirection = (viewMatrixInverse * vec4(lightDirection.xyz, 0.0)).xyz;
            attenuation *= computeSpotFalloff(vec4(spotDirection, lightDirection.w), lightDistance);
        }
        vec3 lightDir = lightVector.xyz;
        vec3 halfVector = lightDir + viewDirection;
        halfVector *= inversesqrt(max(dot(halfVector, halfVector), 0.000001));
        float nDotL = max(dot(normal, lightDir), 0.0);
        float nDotV = max(abs(dot(normal, viewDirection)), 0.001);
        float nDotH = max(dot(normal, halfVector), 0.0);
        float vDotH = max(dot(viewDirection, halfVector), 0.0);

        float metalness = clamp(metallic, 0.0, 1.0);
        float roughnessValue = clamp(roughness, 0.03, 1.0);
        float alpha = max(roughnessValue * roughnessValue, 0.0064);
        float alphaSquared = alpha * alpha;
        float distributionDenominator = nDotH * nDotH * (alphaSquared - 1.0) + 1.0;
        float distribution = alphaSquared / (3.14159265359 * distributionDenominator * distributionDenominator);
        vec3 baseReflectance = mix(vec3(0.04), baseColor.rgb, metalness);
        vec3 fresnel = mix(baseReflectance, vec3(1.0), pow(2.0, (-5.55473 * vDotH - 6.98316) * vDotH));
        float k = alpha * 0.5;
        float visibilityV = nDotV + sqrt((nDotV - nDotV * k) * nDotV + k);
        float visibilityL = nDotL + sqrt((nDotL - nDotL * k) * nDotL + k);
        vec3 specular = distribution * fresnel / max(visibilityV * visibilityL, 0.01);
        vec3 diffuse = baseColor.rgb * (1.0 - metalness) * (vec3(1.0) - fresnel) / 3.14159265359;
        vec3 ambient = ambientLightColor.rgb * baseColor.rgb * clamp(ao, 0.0, 1.0);
        outColor = vec4((diffuse + specular) * lightColor.rgb * nDotL * attenuation + ambient, baseColor.a);
    }
}
