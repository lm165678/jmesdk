#include "Solid.h"
#include <condition_variable>
#include <exception>
#include <map>
#include <mutex>
#include <tuple>
#include <system_error>

static thread_local const Scene *activeScene;
static thread_local MeshData *receiver;
// A rejected hemisphere is not a missing raster sample. Never refill
// a known interior with the fallback ray integrator.
static void rejectSample(int x,int y) {
    int i=y*receiver->size+x;
    if (receiver->source[i].a>0) {
        receiver->rejected[i]=1;
    }
}
#define LM_REJECTED_SAMPLE(col,row) rejectSample(col,row)
// Match the original Windows sequence independently of scheduling and libc.
static thread_local uint32_t jitterState;
static float sampleJitter() {
    jitterState=jitterState*214013u+2531011u;
    return float((jitterState>>16)&32767u)/32767.f;
}
#define LM_SAMPLE_JITTER() sampleJitter()
#define LM_RECEIVER_NORMAL(col,row,norm) do { \
    const auto &q=receiver->texels[(row)*receiver->size+(col)]; \
    if (q.face>=0) { \
        V n=activeScene->surface(*receiver,q).n; \
        norm=lm_v3(n.x,n.y,n.z); \
    } \
} while(0)
#include "OffscreenGL.h"

static void rasterize(MeshData &m) {
    int n=m.size;
    m.texels.resize(n*n);
    m.total.resize(n*n);
    m.source.resize(n*n);
    for (int f=0;f<int(m.indices.size());f+=3) {
        lm_vec2 t[3];
        for (int j=0;j<3;j++) {
            auto &v=m.vertex(f,j);
            t[j]=lm_v2(v.s*n,v.tv*n);
        }
        auto ab=lm_sub2(t[1],t[0]),ac=lm_sub2(t[2],t[0]);
        float det=ab.x*ac.y-ab.y*ac.x;
        if (fabsf(det)<1e-10f) {
            continue;
        }
        auto lo=lm_min2(t[0],lm_min2(t[1],t[2])),hi=lm_max2(t[0],lm_max2(t[1],t[2]));
        for (int y=std::max(int(lo.y),0);y<std::min(n,int(ceilf(hi.y)));y++) {
            for (int x=std::max(int(lo.x),0);x<std::min(n,int(ceilf(hi.x)));x++) {
                lm_vec2 cell[]={lm_v2(x,y),lm_v2(x+1,y),lm_v2(x+1,y+1),lm_v2(x,y+1)},clip[16];
                int count=lm_convexClip(cell,4,t,3,clip);
                if (count<3) {
                    continue;
                }
                auto point=lm_v2(0,0);
                float area=0;
                for (int k=0;k<count;k++) {
                    point=lm_add2(point,clip[k]);
                    auto a=lm_sub2(clip[k],cell[0]),b=lm_sub2(clip[(k+1)%count],cell[0]);
                    area+=a.x*b.y-a.y*b.x;
                }
                auto p=lm_sub2(lm_scale2(point,1.f/count),t[0]);
                auto &q=m.texels[y*n+x];
                if (fabsf(area)>q.area) {
                    q={f,(p.x*ac.y-p.y*ac.x)/det,(ab.x*p.y-ab.y*p.x)/det,fabsf(area)};
                }
            }
        }
    }
}

static V direct(const Scene &s,const Hierarchy &tree,const Surface &p) {
    V sum{};
    for (auto &l:s.lights) {
        V d=l.dir*(-1);
        float limit=s.farPlane,weight=1;
        if (l.type) {
            V delta=l.p-p.p;
            limit=delta.length();
            if (limit<1e-6f || (l.range>0 && limit>=l.range)) {
                continue;
            }
            d=delta*(1/limit);
            // Match the PBR path: smooth quartic cutoff followed by inverse-square attenuation.
            float ratio=l.range>0 ? limit/l.range : 0;
            weight=(1-ratio*ratio*ratio*ratio)/(limit*limit);
            if (l.type==2) {
                float cone=std::clamp((-d.dot(l.dir)-l.outer)/std::max(1e-6f,l.inner-l.outer),0.f,1.f);
                weight*=cone;
            }
        }
        float cosine=p.n.dot(d);
        if (cosine>0 && weight>0 && (!l.castShadow || !tree.trace(p.p+p.geometric*s.nearPlane,d,limit))) {
            sum=sum+l.color*(weight*cosine);
        }
    }
    return sum;
}

static void progress(const char *phase,int pass,int count,int mesh,int meshes,int percent) {
    printf("%s %d/%d Geometry %d/%d %d%%\n",phase,pass,count,mesh,meshes,percent);
    fflush(stdout);
}


// One copy per GL context. CPU-side mesh and source radiance are shared.
struct GlMesh {
    unsigned vao=0, image=0, mask=0;
};

struct Stage {
    const char *name;
    int pass, count, number, meshes;
    void report(int percent) const {
        progress(name,pass,count,number,meshes,percent);
    }
};

template<class Fn> static void parallel(int size, int limit, Stage stage, int from, Fn fn) {
    std::atomic<int> next{0}, completed{0};
    std::mutex output;
    int last=from;
    std::vector<std::thread> pool;
    auto run=[&]() {
        for (;;) {
            int start=next.fetch_add(64);
            if (start>=size) {
                return;
            }
            int end=std::min(size,start+64);
            for (int i=start;i<end;i++) {
                fn(i);
            }
            // Only lock at percentage boundaries. Wait for completed chunks,
            // not the potentially much larger number of assigned chunks.
            int done=completed.fetch_add(end-start)+end-start;
            auto value=[&](int items) {
                return from+int(int64_t(items)*(100-from)/size);
            };
            int percent=value(done);
            if (percent>value(done-(end-start))) {
                std::lock_guard<std::mutex> guard(output);
                if (percent>last) {
                    stage.report(percent);
                    last=percent;
                }
            }
        }
    };
    int workers=std::min(limit,std::max(1,int(std::thread::hardware_concurrency())));
    try {
        for (int i=1;i<workers;i++) {
            pool.emplace_back(run);
        }
    } catch (const std::system_error&) {
        // Use the threads already started if the host cannot supply more.
    }
    run();
    for (auto &thread:pool) {
        thread.join();
    }
}

// Stable per-texel shifts keep straight occluders from crossing the same
// quadrature ray over a whole row. Independent of mesh order and lane count.
static float shiftSample(uint32_t key) {
    key^=key>>16;
    key*=0x7feb352du;
    key^=key>>15;
    key*=0x846ca68bu;
    key^=key>>16;
    return float(key>>8)*(1.f/16777216.f);
}

// Cosine-stratified reference gather. The first moment gives the derivative
// of irradiance in the tangent plane, divided by luminance on finalization.
static V gather(const Scene &s,const Hierarchy &tree,const Surface &p,int pass,Pixel *gradient,int texel) {
    V axis=fabsf(p.n.y)<.9f ? V{0,1,0} : V{1,0,0};
    V t=p.n.cross(axis).unit(),b=p.n.cross(t);
    V sum{};
    uint32_t key=uint32_t(texel)+uint32_t(pass)*0x9e3779b9u;
    float rotation=2*pi*shiftSample(key);
    float radial=shiftSample(key^0xb5297a4du);
    for (int i=0;i<s.rays;i++) {
        float r2=(i+radial)/s.rays;
        float r=sqrtf(r2);
        float z=sqrtf(1-r2);
        float phi=i*2.39996323f+rotation;
        V tangent=t*(cosf(phi)*r)+b*(sinf(phi)*r);
        V dir=tangent+p.n*z;
        V incoming{};
        bool hit=tree.trace(p.p+p.geometric*s.nearPlane,dir,s.gatherLimit(pass),&incoming);
        if (!hit && pass==0 && (s.flags&SKY)) {
            incoming=s.environment(dir);
        }
        if (s.flags&AO) {
            incoming=hit ? V{} : V{1,1,1};
        }
        if (gradient) {
            float lum=incoming.luma();
            gradient->rgb=gradient->rgb+tangent*(lum/std::max(.1f,z));
            gradient->a+=lum;
        }
        sum=sum+incoming;
    }
    return sum*(pi/s.rays);
}

static unsigned nearestTexture(bool repeatX,bool repeatY) {
    unsigned id;
    glGenTextures(1,&id);
    glBindTexture(GL_TEXTURE_2D,id);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,repeatX ? GL_REPEAT:GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,repeatY ? GL_REPEAT:GL_CLAMP_TO_EDGE);
    return id;
}

static unsigned image(int w,int h,const Pixel *data) {
    unsigned id=nearestTexture(false,false);
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA32F,w,h,0,GL_RGBA,GL_FLOAT,data);
    return id;
}

// One cache per integration lane. Contexts are independent and each mask
// stays valid across every bounce, unlike a mesh's outgoing radiance.
class CoverageMasks {
    std::map<std::tuple<int,float,float>,unsigned> images;

    static unsigned upload(const Texture &tex,float opacity,float cutoff) {
        // GL_UNPACK_ALIGNMENT is 4 in the worker, including for odd-width R8 rows.
        int stride=(tex.w+3)&~3;
        std::vector<uint8_t> pixels(size_t(stride)*tex.h);
        for (int y=0;y<tex.h;y++) {
            for (int x=0;x<tex.w;x++) {
                pixels[y*stride+x]=tex.data[y*tex.w+x].a*opacity>=cutoff ? 255 : 0;
            }
        }
        unsigned id=nearestTexture(tex.wrap&1,tex.wrap&2);
        glTexImage2D(GL_TEXTURE_2D,0,GL_R8,tex.w,tex.h,0,GL_RED,GL_UNSIGNED_BYTE,pixels.data());
        return id;
    }

public:
    unsigned get(const Scene &s,const Material &mat) {
        const bool textured=mat.cutoff>0 && mat.baseMap>=0;
        const float coverage=mat.base.a>=mat.cutoff ? 1.f : 0.f;
        // A texture index includes its wrap modes. Different material cutouts
        // of that same texture must not share the thresholded pixels.
        if (!std::isfinite(mat.base.a) || !std::isfinite(mat.cutoff)) {
            throw std::runtime_error("Non-finite material alpha or cutoff");
        }
        const auto key=textured ? std::make_tuple(mat.baseMap,mat.base.a,mat.cutoff)
                                : std::make_tuple(-1,coverage,0.f);
        auto &id=images[key];
        if (!id) {
            if (textured) {
                id=upload(s.textures[mat.baseMap],mat.base.a,mat.cutoff);
            } else {
                uint8_t value=coverage ? 255 : 0;
                id=nearestTexture(false,false);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R8,1,1,0,GL_RED,GL_UNSIGNED_BYTE,&value);
            }
        }
        return id;
    }

    ~CoverageMasks() {
        for (const auto &entry:images) {
            glDeleteTextures(1,&entry.second);
        }
    }
};

static unsigned createProgram(const Scene &s,std::vector<GlMesh> &resources,CoverageMasks &masks) {
    auto program=lm_LoadProgram(
        "#version 150\n"
        "in vec3 position; in vec4 coords; out vec4 uv; uniform mat4 view, proj;\n"
        "in float solid; flat out float closed;\n"
        "void main(){closed=solid; uv=coords; gl_Position=proj*view*vec4(position,1);}",
        "#version 150\n"
        "in vec4 uv; out vec4 frag; uniform sampler2D radiance,mask;\n"
        "uniform float invFar;\n"
        "flat in float closed;\n"
        "void main() {\n"
        "    if (texture(mask,uv.xy).r<0.5) { discard; }\n"
        // Each hemicube projects along its own axis. Preserve that face's
        // original far plane for radiance, but let distant depth cover sky.
        "    if (gl_FragCoord.w<=invFar) { frag=vec4(0.0,0.0,0.0,1.0); return; }\n"
        "    float valid=(closed<0.5 || gl_FrontFacing) ? 1.0 : 0.0;\n"
        "    frag=vec4(texture(radiance,uv.zw).rgb*valid,valid);\n"
        "}");
    if (!program) {
        throw std::runtime_error("Cannot compile transport shader");
    }
    glUseProgram(program);
    glUniform1i(glGetUniformLocation(program,"radiance"),0);
    glUniform1f(glGetUniformLocation(program,"invFar"),1.f/s.farPlane);
    glUniform1i(glGetUniformLocation(program,"mask"),1);
    for (size_t index=0;index<s.meshes.size();index++) {
        auto &gpu=resources[index];
        auto &m=s.meshes[index];
        glGenVertexArrays(1,&gpu.vao);
        glBindVertexArray(gpu.vao);
        unsigned buffers[3];
        glGenBuffers(3,buffers);
        glBindBuffer(0x8892,buffers[0]);
        glBufferData(0x8892,m.vertices.size()*sizeof(Vertex),m.vertices.data(),0x88E4);
        glBindBuffer(0x8893,buffers[1]);
        glBufferData(0x8893,m.indices.size()*sizeof(int),m.indices.data(),0x88E4);
        auto a=glGetAttribLocation(program,"position"),b=glGetAttribLocation(program,"coords");
        glEnableVertexAttribArray(a);
        glVertexAttribPointer(a,3,GL_FLOAT,0,sizeof(Vertex),nullptr);
        glEnableVertexAttribArray(b);
        glVertexAttribPointer(b,4,GL_FLOAT,0,sizeof(Vertex),(void*)offsetof(Vertex,u));
        auto solid=glGetAttribLocation(program,"solid");
        const auto &flags=m.solid;
        glBindBuffer(0x8892,buffers[2]);
        glBufferData(0x8892,flags.size(),flags.data(),0x88E4);
        glEnableVertexAttribArray(solid);
        glVertexAttribPointer(solid,1,GL_UNSIGNED_BYTE,0,0,nullptr);
        gpu.mask=masks.get(s,m.mat);
    }
    glBindVertexArray(0);
    return program;
}

// Compute the six clip planes once per hemicube sub-view, not per source.
class SourceFrustum {
    struct Plane {
        V n,absolute;
        float offset;
    };
    Plane planes[6];

public:
    SourceFrustum(const float *v,const float *p) {
        int index=0;
        for (int row=0;row<3;row++) {
            for (float sign:{-1.f,1.f}) {
                float plane[4]={};
                for (int j=0;j<4;j++) {
                    for (int k=0;k<4;k++) {
                        plane[j]+=(p[4*k+3]+p[4*k+row]*sign)*v[j*4+k];
                    }
                }
                V n{plane[0],plane[1],plane[2]};
                planes[index++]={n,{fabsf(n.x),fabsf(n.y),fabsf(n.z)},plane[3]};
            }
        }
    }

    bool visible(const Box &box) const {
        V c=(box.lo+box.hi)*.5f,e=(box.hi-box.lo)*.5f;
        for (const auto &plane:planes) {
            if (plane.n.dot(c)+plane.offset+plane.absolute.dot(e)<0) {
                return false;
            }
        }
        return true;
    }
};

// Integrate the environment in the same visibility samples as the meshes.
// The four side views have off-center frusta, so a symmetric ray is incorrect.
struct SkyProgram {
    unsigned program=0;
    int view=-1;
    int projection=-1;

    void create(const Scene &scene) {
        program=lm_LoadProgram(
            "#version 150\n"
            "uniform mat4 view, proj;\n"
            "out vec3 ray;\n"
            "void main() {\n"
            "    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);\n"
            "    vec2 xy = (p + proj[2].xy) / vec2(proj[0].x, proj[1].y);\n"
            "    ray = transpose(mat3(view)) * vec3(xy, -1.0);\n"
            "    gl_Position = vec4(p, 0.0, 1.0);\n"
            "}",
            "#version 150\n"
            "uniform vec3 sky[9];\n"
            "in vec3 ray;\n"
            "out vec4 frag;\n"
            "void main() {\n"
            "    vec3 d = normalize(ray);\n"
            "    vec3 radiance = sky[0] + sky[1]*d.y + sky[2]*d.z + sky[3]*d.x\n"
            "        + sky[4]*(d.x*d.y) + sky[5]*(d.y*d.z) + sky[6]*(3.0*d.z*d.z-1.0)\n"
            "        + sky[7]*(d.x*d.z) + sky[8]*(d.x*d.x-d.y*d.y);\n"
            "    frag = vec4(max(radiance, vec3(0.0)), 1.0);\n"
            "}");
        if (!program) {
            throw std::runtime_error("Cannot compile environment integration shader");
        }
        view=glGetUniformLocation(program,"view");
        projection=glGetUniformLocation(program,"proj");
        glUseProgram(program);
        glUniform3fv(glGetUniformLocation(program,"sky[0]"),9,&scene.sky[0].x);
    }

    void draw(unsigned vao,const float *v,const float *p) const {
        // Fill just this sub-view. Subsequent opaque fragments overwrite the sky.
        glDisable(GL_DEPTH_TEST);
        glUseProgram(program);
        glUniformMatrix4fv(view,1,0,v);
        glUniformMatrix4fv(projection,1,0,p);
        glBindVertexArray(vao);
        glDrawArrays(4,0,3);
    }
};

static void hemicubes(Scene &s,MeshData &m,lm_context *ctx,unsigned prog,const std::vector<GlMesh> &resources,
                      std::vector<Pixel> &result,const Stage &stage,const SkyProgram *sky) {
    receiver=&m;
    m.rejected.resize(m.texels.size());
    glDisable(0x0B44); // GL_CULL_FACE: back faces must write depth and zero validity.
    // The library jitters its quadrature. Keep the sequence independent of export order.
    jitterState=1;
    lmSetTargetLightmap(ctx,&result[0].rgb.x,m.size,m.size,4);
    auto &v=m.vertices[0];
    lmSetGeometry(ctx,nullptr,LM_FLOAT,&v.p,sizeof(Vertex),LM_FLOAT,&v.n,sizeof(Vertex),
                  LM_FLOAT,&v.s,sizeof(Vertex),int(m.indices.size()),LM_UNSIGNED_INT,m.indices.data());
    int vp[4],last=0;
    float view[16],proj[16];
    int uView=glGetUniformLocation(prog,"view"),uProjection=glGetUniformLocation(prog,"proj");
    while (lmBegin(ctx,vp,view,proj)) {
        int percent=int(lmProgress(ctx)*90);
        if (percent>last) {
            stage.report(percent);
            last=percent;
        }
        glViewport(vp[0],vp[1],vp[2],vp[3]);
        if (sky) {
            sky->draw(resources.front().vao,view,proj);
        }
        glEnable(GL_DEPTH_TEST);
        glUseProgram(prog);
        glUniformMatrix4fv(uView,1,0,view);
        glUniformMatrix4fv(uProjection,1,0,proj);
        SourceFrustum frustum(view,proj);
        unsigned boundMask=0;
        for (size_t j=0;j<s.meshes.size();j++) {
            auto &source=s.meshes[j];
            auto &gpu=resources[j];
            if (!frustum.visible(source.box)) {
                continue;
            }
            if (boundMask!=gpu.mask) {
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D,gpu.mask);
                glActiveTexture(GL_TEXTURE0);
                boundMask=gpu.mask;
            }
            glBindTexture(GL_TEXTURE_2D,gpu.image);
            glBindVertexArray(gpu.vao);
            glDrawElements(4,int(source.indices.size()),GL_UNSIGNED_INT,nullptr);
        }
        glBindVertexArray(0);
        glActiveTexture(GL_TEXTURE0);
        lmEnd(ctx);
    }
    if (glGetError()) {
        throw std::runtime_error("OpenGL integration failed");
    }
}

// A boundary may separate islands which happen to be next to each other
// in texture space. Require shared topology, similar normals and irradiance.
static bool connected(const MeshData &m,int a,int b) {
    if (a==b) {
        return true;
    }
    for (int i=0;i<3;i++) {
        for (int j=0;j<3;j++) {
            if (m.indices[a+i]==m.indices[b+j]) {
                return true;
            }
        }
    }
    return false;
}

static void reconstruct(const Scene &scene,MeshData &m,std::vector<Pixel> &scratch,bool cpu) {
    const bool soften=!cpu && (scene.flags&SOFTEN_GL) && !(scene.flags&AO);
    // GPU BVH uses the same stochastic estimator as CPU BVH. Keep its
    // low-ray denoising, or apply the requested GL surface softening once.
    const bool filterEnergy=cpu || (scene.flags&GPU_BVH);
    const bool denoise=scene.rays<1024;
    if (!soften && (!denoise || (!filterEnergy && m.gradient.empty()))) {
        return;
    }
    // Reuse completed bounce buffers. Optional GL smoothing affects the
    // final irradiance only, independently of the CPU ray count.
    int n=m.size;
    for (int i=0;i<n*n;i++) {
        if (m.total[i].a>0) {
            m.source[i]={scene.surface(m,m.texels[i]).n,m.total[i].rgb.luma()};
        }
    }
    const float contrast=std::clamp(3.f/sqrtf(float(scene.rays)),.08f,.5f);
    auto filter=[&](std::vector<Pixel> &field,int step,float range,bool preserveCoverage) {
        for (int i=0;i<n*n;i++) {
            if (!m.total[i].a) {
                scratch[i]={};
                continue;
            }
            int x=i%n;
            int y=i/n;
            Pixel center=m.source[i];
            Pixel value{};
            float sum=0;
            constexpr float kernel[]={1,4,6,4,1};
            for (int dy=-2;dy<=2;dy++) {
                int v=y+dy*step;
                if (v<0 || v>=n) {
                    continue;
                }
                for (int dx=-2;dx<=2;dx++) {
                    int u=x+dx*step;
                    int j=v*n+u;
                    if (u<0 || u>=n || !m.total[j].a
                            || !connected(m,m.texels[i].face,m.texels[j].face)) {
                        continue;
                    }
                    Pixel neighbor=m.source[j];
                    float alignment=std::clamp(32.f*center.rgb.dot(neighbor.rgb)-31.f,0.f,1.f);
                    float delta=(center.a-neighbor.a)/(range*std::max(.0001f,center.a+neighbor.a));
                    float w=kernel[dx+2]*kernel[dy+2]*alignment/(1+delta*delta);
                    value=value+field[j]*w;
                    sum+=w;
                }
            }
            scratch[i]=sum>0 ? value*(1.f/sum) : field[i];
            if (preserveCoverage) {
                // Alpha is coverage, not radiance. Keep its exact bit pattern.
                scratch[i].a=field[i].a;
            }
        }
        field.swap(scratch);
    };
    for (int step:{1,2}) {
        if (soften) {
            filter(m.total,step,.375f,true);
        }
        if (denoise && (step==1 || scene.rays<256)) {
            if (filterEnergy && !soften) {
                // Keep GL coverage exact. Contact fill uses it to normalize
                // both energy and moments. Preserve the CPU reference path.
                filter(m.total,step,contrast,!cpu);
            }
            if (!m.gradient.empty()) {
                filter(m.gradient,step,contrast,false);
            }
        }
    }
}

// Reconstruct only rejected receivers. Propagate one ring at a time so
// traversal order cannot smear one side of a contact into the other.
// Vertex indices retain UV seams, unlike the welded topology used for GL.
static void fillContacts(MeshData &m) {
    if (m.rejected.empty()) {
        return;
    }
    int n=m.size;
    auto neighbors=[&](int i,auto visit) {
        for (int j:{i-1,i+1,i-n,i+n}) {
            if (j<0 || j>=n*n || std::abs(i%n-j%n)>1 || m.texels[j].face<0) {
                continue;
            }
            if (connected(m,m.texels[i].face,m.texels[j].face)) {
                visit(j);
            }
        }
    };
    std::vector<int> pending;
    for (int i=0;i<n*n;i++) {
        if (!m.rejected[i]) {
            continue;
        }
        neighbors(i,[&](int j) {
            if (m.total[j].a>0 && m.rejected[i]==1) {
                pending.push_back(i);
                m.rejected[i]=2;
            }
        });
    }
    size_t first=0;
    while (first<pending.size()) {
        size_t end=pending.size();
        for (size_t k=first;k<end;k++) {
            int i=pending[k];
            Pixel total{};
            Pixel gradient{};
            neighbors(i,[&](int j) {
                if (m.total[j].a>0) {
                    total=total+m.total[j];
                    if (!m.gradient.empty()) {
                        gradient=gradient+m.gradient[j];
                    }
                } else if (m.rejected[j]==1) {
                    pending.push_back(j);
                    m.rejected[j]=2;
                }
            });
            // Each queued texel has a source in a completed ring.
            float scale=1.f/total.a;
            m.total[i]={total.rgb*scale,0};
            if (!m.gradient.empty()) {
                m.gradient[i]=gradient*scale;
            }
        }
        for (;first<end;first++) {
            m.total[pending[first]].a=1;
        }
    }
}

#include "GlBvh.h"

static void bake(Scene &s) {
    bool gpuBvh=s.flags&GPU_BVH;
    bool gl=s.flags&OPEN_GL,ao=s.flags&AO;
    bool varyingSky=false;
    for (int i=1;i<9;i++) {
        varyingSky|=s.sky[i].length()>1e-8f;
    }
    int count=ao || !(s.flags&INDIRECT) ? 1 : s.bounces;
    int size=int(s.meshes.size());
    Hierarchy tree(s);

    for (int j=0;j<size;j++) {
        auto &m=s.meshes[j];
        Stage stage{"Lighting",1,1,j+1,size};
        stage.report(0);
        if (gl) {
            m.solid=solidVertices(m);
        }
        rasterize(m);
        if (s.flags&DIRECTIONAL) {
            m.gradient.resize(m.texels.size());
        }
        parallel(int(m.texels.size()),16,stage,0,[&](int i) {
            auto &q=m.texels[i];
            if (q.face<0) {
                return;
            }
            Surface p=s.surface(m,q);
            if (p.opacity<m.mat.cutoff) {
                return;
            }
            V radiance{};
            if (!ao && (s.flags&INDIRECT)) {
                radiance=p.albedo*direct(s,tree,p)*(1/pi);
                if (s.flags&EMISSION) {
                    radiance=radiance+p.emissive;
                }
            }
            m.source[i]={radiance,1};
        });
    }
    const int lanes=gl && (s.flags&DUAL_GL) && size>1 ? 2 : 1;
    const int cpuLimit=std::max(1,int(std::thread::hardware_concurrency())/lanes);
    std::vector<std::vector<Pixel>> next(size);
    std::atomic<int> cursor{lanes};
    std::mutex gate;
    std::condition_variable finished;
    std::exception_ptr failure;
    int arrived=0, generation=0;
    auto integrate=[&](int lane) {
        try {
            unsigned program=0;
            SkyProgram sky;
            CoverageMasks masks;
            GlBvh gpu;
            std::vector<GlMesh> resources(size);
            if (gl) {
                loadGl();
                activeScene=&s;
                if (gpuBvh) {
                    gpu.create(s,tree);
                } else {
                    program=createProgram(s,resources,masks);
                    if (!ao && (s.flags&SKY) && varyingSky) {
                        sky.create(s);
                    }
                }
            }
            for (int pass=0;pass<count;pass++) {
                lm_context *ctx=nullptr;
                if (gpuBvh) {
                    gpu.beginBounce(s,pass);
                } else if (gl) {
                    V clear=ao ? V{1,1,1} : pass==0 && (s.flags&SKY) && !varyingSky ? s.sky[0]:V{};
                    ctx=lmCreate(s.hemi,s.nearPlane,s.gatherLimit(pass),clear.x,clear.y,clear.z,s.interpolation,s.threshold,0);
                    if (!ctx) {
                        throw std::runtime_error("OpenGL lightmapper initialization failed");
                    }
                    lmSetHemisphereWeights(ctx,[](float cosine,void*){return 2*pi*cosine;},nullptr);
                    for (int j=0;j<size;j++) {
                        const auto &m=s.meshes[j];
                        resources[j].image=image(m.size,m.size,m.source.data());
                    }
                }
                // Reserve one mesh for each lane. Pull the rest dynamically.
                for (int j=lane;j<size;j=cursor.fetch_add(1)) {
                    auto &m=s.meshes[j];
                    auto &result=next[j];
                    result.assign(m.texels.size(),Pixel{});
                    Stage stage{ao ? "AO":"Bounce",pass+1,count,j+1,size};
                    stage.report(0);
                    if (gpuBvh) {
                        gpu.gather(s,m,result,stage);
                    } else if (gl) {
                        const SkyProgram *background=pass==0 && sky.program ? &sky : nullptr;
                        hemicubes(s,m,ctx,program,resources,result,stage,background);
                    }
                    parallel(int(m.texels.size()),std::min(16/lanes,cpuLimit),stage,gl ? 90 : 0,[&](int i) {
                        if (gl && m.rejected[i]) {
                            m.total[i]={};
                            if (!m.gradient.empty()) {
                                m.gradient[i]={};
                            }
                            result[i]={};
                            return;
                        }
                        if (m.source[i].a==0) {
                            result[i]={};
                            return;
                        }
                        auto p=s.surface(m,m.texels[i]);
                        Pixel *gradient=m.gradient.empty() ? nullptr:&m.gradient[i];
                        V energy=result[i].rgb;
                        bool captured=gl && result[i].a>0;
                        if (!gpuBvh && (!captured || gradient)) {
                            V estimate=gather(s,tree,p,pass,gradient,i);
                            if (!captured) {
                                energy=estimate;
                            }
                        }
                        m.total[i]={m.total[i].rgb+energy,1};
                        result[i]={p.albedo*energy*(1/pi),1};
                    });
                }
                if (ctx) {
                    for (auto &gpu:resources) {
                        glDeleteTextures(1,&gpu.image);
                    }
                    lmDestroy(ctx);
                }
                // Every GL readback and CPU gather must finish before any source
                // changes. The last lane publishes the whole next bounce.
                std::unique_lock<std::mutex> lock(gate);
                if (failure) {
                    return;
                }
                if (++arrived==lanes) {
                    for (int j=0;j<size;j++) {
                        s.meshes[j].source.swap(next[j]);
                    }
                    arrived=0;
                    cursor=lanes;
                    generation++;
                    finished.notify_all();
                } else {
                    finished.wait(lock,[&] { return generation>pass || failure; });
                    if (failure) {
                        return;
                    }
                }
            }
            if (sky.program) {
                glDeleteProgram(sky.program);
            }
        } catch (...) {
            std::lock_guard<std::mutex> lock(gate);
            if (!failure) {
                failure=std::current_exception();
            }
            cursor=size;
            finished.notify_all();
        }
    };
    std::thread second;
    if (lanes==2) {
        second=std::thread(integrate,1);
    }
    integrate(0);
    if (second.joinable()) {
        second.join();
    }
    if (failure) {
        std::rethrow_exception(failure);
    }

    FILE *out=fopen("samples.dat","wb");
    if (!out) {
        throw std::runtime_error("Cannot create output file");
    }
    for (int j=0;j<size;j++) {
        auto &m=s.meshes[j];
        reconstruct(s,m,next[j],!gl);
        fillContacts(m);
        for (size_t i=0;i<m.gradient.size();i++) {
            auto &g=m.gradient[i];
            V slope=g.rgb*(1/std::max(.00001f,g.a));
            slope=slope*std::min(1.f,3.f/std::max(.00001f,slope.length()));
            g={slope,m.texels[i].face<0 ? 0.f : slope.dot(s.surface(m,m.texels[i]).n)};
        }
        for (auto data:{&m.total,&m.gradient}) {
            if (!data->empty() && fwrite(data->data(),sizeof(Pixel),data->size(),out)!=data->size()) {
                throw std::runtime_error("Cannot write lightmap");
            }
        }
    }
    if (fclose(out)!=0) {
        throw std::runtime_error("Lightmap flush failed");
    }
}

// C ABI for the private companion executable. Never load into the editor JVM.
#ifdef _WIN32
#define LM_EXPORT __declspec(dllexport)
#else
#define LM_EXPORT __attribute__((visibility("default")))
#endif
extern "C" LM_EXPORT int jme_lightmapper_run(int check) {
    try {
        if (check) {
            loadGl();
            return 0;
        }
        Scene scene;
        scene.load();
        bake(scene);
        return 0;
    } catch (const std::exception &e) {
        fprintf(stderr,"Lightmapper: %s\n",e.what());
        return 1;
    }
}
