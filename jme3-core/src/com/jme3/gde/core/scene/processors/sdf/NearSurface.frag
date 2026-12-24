// Editor-only visualization of the live, unsigned GPU distance rings.
// Sample the same surface records as probe hits, without lighting the scene.
#import "Common/ShaderLib/SdfGiTrace.glsllib"
uniform mat4 m_Inverse;
uniform vec3 m_Eye;
in vec2 ndc;
out vec4 outColor;

vec4 fieldGrid(int level) {
#if GPU_LEVELS > 2
    return m_GpuGrids[level];
#else
    return level == 0 ? m_SdfGrid0 : m_SdfGrid1;
#endif
}

float readField(int level, vec3 uv) {
#if GPU_LEVELS > 2
    if (level >= 2) {
        return sdfGiExtraDistance(level, uv);
    }
#endif
    return level == 0 ? textureLod(m_SdfField0, uv, 0.0).r : textureLod(m_SdfField1, uv, 0.0).r;
}

#if defined(MESH_SURFACE) && !defined(MIXED_SURFACE)
// Interpolate only the four corners of the containing tetrahedron. Reject
// owners on a different plane instead of filtering across a thin partition.
vec3 surfaceColor(vec3 point, vec3 normal, vec3 dir, int level, float pitch, float side) {
    vec3 base = fieldGrid(level).xyz - m_SdfGrid2.xyz;
    vec3 grid = clamp((point - base) / pitch, vec3(0.0), vec3(side - 1.001));
    vec3 f = fract(grid);
    vec3 high = step(f.yzx, f.xyz);
    vec3 first = high * (1.0 - high.zxy);
    vec3 last = (1.0 - high) * high.zxy;
    float a = max(f.x, max(f.y, f.z));
    float c = min(f.x, min(f.y, f.z));
    float b = f.x + f.y + f.z - a - c;
    vec4 weights = vec4(1.0 - a, a - b, b - c, c);
    vec4 total = vec4(0.0);
    for (int i = 0; i < 4; ++i) {
        vec3 corner = i == 0 ? vec3(0.0) : i == 1 ? first : i == 2 ? 1.0 - last : vec3(1.0);
        vec3 center = base + (floor(grid) + corner) * pitch;
        SdfGiHit hit = SdfGiHit(SDFGI_UNKNOWN, pitch, vec3(0.0), vec3(0.0), vec3(0.0));
        float offset;
        sdfGiMeshOwner(center, dir, pitch, 1.75, hit, offset);
        if (hit.status == SDFGI_HIT) {
            float error = abs(offset - dot(hit.normal, point - center)) / pitch;
            float alignment = abs(dot(hit.normal, normal));
            float w = weights[i] * (0.15 + 0.85 * alignment) * (1.0 - smoothstep(0.3, 1.2, error));
            total += vec4(hit.diffuse, 1.0) * w;
        }
    }
    if (total.w > 0.0001) {
        return total.rgb / total.w;
    }
    SdfGiHit nearest = SdfGiHit(SDFGI_UNKNOWN, pitch, vec3(0.0), vec3(0.0), vec3(0.0));
    float offset;
    sdfGiMeshOwner(base + grid * pitch, vec3(0.0), pitch, 1.5, nearest, offset);
    return nearest.status == SDFGI_HIT ? nearest.diffuse : vec3(0.16, 0.19, 0.22);
}
#endif

vec3 shadeSurface(vec3 point, vec3 dir, int level, vec3 uv, float side, float pitch, float d) {
    // Four taps only at the hit. A half-cell isosurface keeps thin walls
    // continuous even when their triangles fall between lattice points.
    vec3 e = vec3(1.0, -1.0, -1.0);
    float h = 0.66 / side;
    vec3 gradient = e.xyy * readField(level, uv + e.xyy * h)
            + e.yxy * readField(level, uv + e.yxy * h)
            + e.yyx * readField(level, uv + e.yyx * h)
            + e.xxx * readField(level, uv + e.xxx * h);
    vec3 n = dot(gradient, gradient) > 1e-10 ? normalize(gradient) : -dir;
    if (dot(n, dir) > 0.0) {
        n = -n;
    }
#ifdef SHOW_LEVELS
    // Use the actual hit level, including any fitting of the fine grid.
    // Avoid card and mesh lookups when only inspecting coverage.
    vec3 albedo = level == 0 ? vec3(0.06, 0.78, 0.90) : vec3(1.0, 0.55, 0.08);
    if (level >= 2) {
        albedo = 0.55 + 0.45 * cos(vec3(0.0, 2.1, 4.2) + float(level) * 2.4);
    }
#else
    // The contour is half a cell in front of the surface. Look up the
    // owner near the surface itself to avoid picking the adjacent column
    // at a grazing angle. This correction is local to the editor view.
#if defined(MESH_SURFACE) && !defined(MIXED_SURFACE)
    vec3 albedo = surfaceColor(point - n * d, n, dir, level, pitch, side);
#else
    SdfGiHit hit = SdfGiHit(SDFGI_UNKNOWN, pitch, vec3(0.0), vec3(0.0), vec3(0.0));
    float offset;
    sdfGiRefine(point, dir, d, pitch, hit, offset);
    vec3 albedo = hit.status == SDFGI_HIT ? hit.diffuse : vec3(0.16, 0.19, 0.22);
#endif
#endif
    float key = max(0.0, dot(n, vec3(0.424, 0.848, 0.318)));
    float light = 0.32 + 0.55 * key + 0.13 * max(0.0, dot(n, -dir));
    return albedo * light;
}

void main() {
    vec4 a = m_Inverse * vec4(ndc, -1.0, 1.0);
    vec4 b = m_Inverse * vec4(ndc, 0.0, 1.0);
    vec3 ray = normalize(b.xyz / b.w - a.xyz / a.w);
    vec3 origin = (m_Eye - m_SdfGrid2.xyz) + a.xyz / a.w;
    vec3 inv = 1.0 / mix(ray, vec3(1e-7), lessThan(abs(ray), vec3(1e-7)));
    float side = float(textureSize(m_SdfField0, 0).x);
    vec3 hi = vec3(side - 1.0);
    vec4 lastGrid = fieldGrid(GPU_LEVELS - 1);
    vec3 coarseMin = lastGrid.xyz - m_SdfGrid2.xyz;
    vec3 enter = (coarseMin - origin) * inv;
    vec3 exitAt = (coarseMin + hi * lastGrid.w - origin) * inv;
    vec3 loT = min(enter, exitAt);
    vec3 hiT = max(enter, exitAt);
    float t = max(0.0, max(loT.x, max(loT.y, loT.z)));
    float end = min(hiT.x, min(hiT.y, hiT.z));
    vec3 color = vec3(0.018, 0.024, 0.034);
    for (int stepIndex = 0; stepIndex < 96 && t <= end; ++stepIndex) {
        vec3 p = origin + ray * t;
        int level = 0;
        vec4 field = fieldGrid(0);
        vec3 q = (p - (field.xyz - m_SdfGrid2.xyz)) / field.w;
        while (level + 1 < GPU_LEVELS && !sdfGiInside(q, side)) {
            level++;
            field = fieldGrid(level);
            q = (p - (field.xyz - m_SdfGrid2.xyz)) / field.w;
        }
        float pitch = field.w;
        vec3 uv = sdfGiRing(q, field, side);
        float d = readField(level, uv);
        if (d <= 0.56 * pitch) {
            color = shadeSurface(p, ray, level, uv, side, pitch, d);
            break;
        }
        t += max(d - 0.52 * pitch, 0.12 * pitch);
    }
    outColor = vec4(color, 1.0);
}
