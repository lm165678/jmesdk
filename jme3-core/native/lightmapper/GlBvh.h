// GPU gather for the offline SDK worker. Keep the scene in read-only texture
// buffers during a bounce. GL 3.2 supports this path without compute shaders.
#pragma once

static const char *bvhVertex=R"GLSL(#version 150
void main() {
    vec2 p=vec2(gl_VertexID==1 ? 3.0 : -1.0,gl_VertexID==2 ? 3.0 : -1.0);
    gl_Position=vec4(p,0.0,1.0);
}
)GLSL";

static const char *bvhFragment=R"GLSL(#version 150
uniform samplerBuffer nodes,triangles,materials,alphaTexels,queries;
uniform samplerBuffer sources[11];
uniform int pageSize;
uniform int nodeCount,rayCount,passIndex,queryCount,useSky,ao,withMoment;
uniform float nearPlane,farPlane,skyLimit;
uniform vec3 sky[9];
out vec4 irradiance;
out vec4 moment;

const float PI=3.141592653589793;

float shiftSample(uint key) {
    key^=key>>16u;
    key*=0x7feb352du;
    key^=key>>15u;
    key*=0x846ca68bu;
    key^=key>>16u;
    return float(key>>8u)*(1.0/16777216.0);
}

vec3 environment(vec3 d) {
    return max(sky[0]+sky[1]*d.y+sky[2]*d.z+sky[3]*d.x+
        sky[4]*(d.x*d.y)+sky[5]*(d.y*d.z)+sky[6]*(3.0*d.z*d.z-1.0)+
        sky[7]*(d.x*d.z)+sky[8]*(d.x*d.x-d.y*d.y),vec3(0.0));
}

int coord(int p,int extent) {
    if (extent>0) {
        return clamp(p,0,extent-1);
    }
    int width=-extent;
    return p-int(floor(float(p)/float(width)))*width;
}

float alphaAt(int index,ivec2 size,ivec2 p) {
    int at=index+coord(p.y,size.y)*abs(size.x)+coord(p.x,size.x);
    return texelFetch(alphaTexels,at).r;
}

// Signed dimensions carry the per-axis repeat flags. Preserve the CPU
// integrator's bilinear opacity test and per-material cutoff.
bool covered(int mesh,vec2 uv) {
    vec4 a=texelFetch(materials,2*mesh+1);
    vec4 m=texelFetch(materials,2*mesh);
    if (a.y==0.0) {
        return m.z>=m.w;
    }
    ivec2 size=ivec2(a.yz);
    vec2 p=uv*abs(a.yz)-0.5;
    ivec2 i=ivec2(floor(p));
    vec2 f=fract(p);
    int base=int(a.x)+int(a.w)*4096;
    float top=mix(alphaAt(base,size,i),alphaAt(base,size,i+ivec2(1,0)),f.x);
    float bottom=mix(alphaAt(base,size,i+ivec2(0,1)),alphaAt(base,size,i+ivec2(1,1)),f.x);
    return m.z*mix(top,bottom,f.y)>=m.w;
}

// GLSL 1.50 requires constant sampler indices. Each page is a contiguous
// slice of the preceding bounce, including meshes spanning page boundaries.
vec3 readSource(int address) {
    int page=address/pageSize;
    int i=address-page*pageSize;
    switch (page) {
        case 0: return texelFetch(sources[0],i).rgb;
        case 1: return texelFetch(sources[1],i).rgb;
        case 2: return texelFetch(sources[2],i).rgb;
        case 3: return texelFetch(sources[3],i).rgb;
        case 4: return texelFetch(sources[4],i).rgb;
        case 5: return texelFetch(sources[5],i).rgb;
        case 6: return texelFetch(sources[6],i).rgb;
        case 7: return texelFetch(sources[7],i).rgb;
        case 8: return texelFetch(sources[8],i).rgb;
        case 9: return texelFetch(sources[9],i).rgb;
        default: return texelFetch(sources[10],i).rgb;
    }
}

// A preorder BVH uses one escape index per inner node. No per-ray stack
// or fixed visit count can truncate large scenes.
vec4 traceScene(vec3 origin,vec3 direction) {
    vec3 inv=mix(1.0/direction,vec3(1e24),lessThan(abs(direction),vec3(1e-24)));
    // A distant wall still occludes sky, but contributes no local bounce.
    float limit=(passIndex==0 && useSky!=0 && ao==0) ? skyLimit : farPlane;
    int hit=-1;
    vec2 bary=vec2(0.0);
    bool invalid=false;
    int node=0;
    while (node<nodeCount) {
        vec4 lo=texelFetch(nodes,2*node);
        vec4 hi=texelFetch(nodes,2*node+1);
        vec3 a=(lo.xyz-origin)*inv;
        vec3 b=(hi.xyz-origin)*inv;
        vec3 tmin=min(a,b);
        vec3 tmax=max(a,b);
        bool inside=max(max(tmin.x,tmin.y),max(tmin.z,0.0))
                 <=min(min(tmax.x,tmax.y),min(tmax.z,limit));
        if (lo.w<0.0) {
            node=inside ? node+1 : int(hi.w);
            continue;
        }
        node++;
        if (!inside) {
            continue;
        }
        int first=int(lo.w);
        int end=first+int(hi.w);
        for (int i=first;i<end;i++) {
            int j=6*i;
            vec4 v=texelFetch(triangles,j);
            vec4 edge=texelFetch(triangles,j+1);
            vec4 other=texelFetch(triangles,j+2);
            vec3 h=cross(direction,other.xyz);
            float det=dot(edge.xyz,h);
            if (abs(det)<1e-10) {
                continue;
            }
            vec3 r=origin-v.xyz;
            float u=dot(r,h)/det;
            if (u<0.0 || u>1.0) {
                continue;
            }
            vec3 q=cross(r,edge.xyz);
            float t=dot(direction,q)/det;
            float d=dot(other.xyz,q)/det;
            if (t<0.0 || t+u>1.0 || d<=nearPlane*0.1 || d>=limit) {
                continue;
            }
            if (other.w>0.0) {
                vec2 uv=texelFetch(triangles,j+3).xy*(1.0-u-t)
                       +texelFetch(triangles,j+4).xy*u+texelFetch(triangles,j+5).xy*t;
                if (!covered(int(v.w),uv)) {
                    continue;
                }
            }
            limit=d;
            hit=j;
            invalid=edge.w>0.0 && det<0.0;
            bary=vec2(u,t);
        }
    }
    if (hit<0) {
        vec3 color=vec3(0.0);
        if (ao!=0) {
            color=vec3(1.0);
        } else if (passIndex==0 && useSky!=0) {
            color=environment(direction);
        }
        return vec4(color,1.0);
    }
    if (limit>=farPlane) {
        return vec4(0.0,0.0,0.0,1.0);
    }
    if (invalid) {
        return vec4(0.0);
    }
    if (ao!=0) {
        return vec4(0.0,0.0,0.0,1.0);
    }
    int mesh=int(texelFetch(triangles,hit).w);
    vec4 m=texelFetch(materials,2*mesh);
    vec2 uv=texelFetch(triangles,hit+3).zw*(1.0-bary.x-bary.y)
           +texelFetch(triangles,hit+4).zw*bary.x+texelFetch(triangles,hit+5).zw*bary.y;
    ivec2 xy=clamp(ivec2(uv*m.y),ivec2(0),ivec2(int(m.y)-1));
    // All lightmap sizes are powers of two >=64. Offsets are in 4096-pixel blocks.
    int address=int(m.x)*4096+xy.y*int(m.y)+xy.x;
    return vec4(readSource(address),1.0);
}

void main() {
    int i=int(gl_FragCoord.y)*128+int(gl_FragCoord.x);
    if (i>=queryCount) {
        discard;
    }
    vec4 origin=texelFetch(queries,i*2);
    vec3 n=texelFetch(queries,i*2+1).xyz;
    vec3 axis=abs(n.y)<0.9 ? vec3(0,1,0) : vec3(1,0,0);
    vec3 t=normalize(cross(n,axis));
    vec3 b=cross(n,t);
    uint key=uint(origin.w)+uint(passIndex)*0x9e3779b9u;
    float rotation=2.0*PI*shiftSample(key);
    float radial=shiftSample(key^0xb5297a4du);
    vec4 sum=vec4(0.0);
    moment=vec4(0.0);
    for (int k=0;k<rayCount;k++) {
        float r2=(float(k)+radial)/float(rayCount);
        float r=sqrt(r2);
        float z=sqrt(1.0-r2);
        float angle=float(k)*2.39996323+rotation;
        vec3 tangent=t*(cos(angle)*r)+b*(sin(angle)*r);
        vec4 incoming=traceScene(origin.xyz,tangent+n*z);
        sum+=incoming;
        if (withMoment!=0) {
            float lum=dot(incoming.rgb,vec3(0.2126,0.7152,0.0722));
            moment+=vec4(tangent*(lum/max(0.1,z)),lum);
        }
    }
    if (10.0*sum.a<=9.0*float(rayCount)) {
        irradiance=vec4(0.0);
        moment=vec4(0.0);
    } else {
        irradiance=vec4(sum.rgb*(PI/sum.a),1.0);
    }
}
)GLSL";

// Each scene table is indexed by texel. Using samplerBuffer keeps the same
// shader usable on desktop GL 3.2, including the SDK's macOS CGL context.
class GlBvh {
    // Desktop GL 3.2 guarantees 16 fragment texture units. Reserve five
    // for static scene data and queries, and page the large bounce field.
    static constexpr int maxPages=11;
    enum Table { Nodes,Triangles,Materials,Alpha,Queries,Sources,TableCount=Sources+maxPages };
    int pageSize=0;
    static constexpr int width=128;
    static constexpr int capacity=width*width;
    unsigned buffers[TableCount]={};
    unsigned textures[TableCount]={};
    unsigned targets[2]={};
    unsigned program=0,framebuffer=0,vao=0;
    int limit=0;
    int batch=0;
    int energyOutput=0;
    std::vector<Pixel> queries,energy,moments;

    static void requireSize(const char *name,size_t count,size_t maximum) {
        if (count>maximum) {
            throw std::runtime_error(std::string("OpenGL BVH ")+name+" needs "
                    +std::to_string(count)+" texels, capacity "+std::to_string(maximum)
                    +". Select CPU BVH or OpenGL hemicube.");
        }
    }

    void table(int slot,const char *name,size_t count,const void *data) {
        requireSize(name,count,limit);
        bool scalar=slot==Alpha;
        glBindBuffer(GL_TEXTURE_BUFFER,buffers[slot]);
        glBufferData(GL_TEXTURE_BUFFER,count*(scalar ? sizeof(float) : sizeof(Pixel)),data,
                     data ? GL_STATIC_DRAW : GL_DYNAMIC_DRAW);
        glActiveTexture(GL_TEXTURE0+slot);
        glBindTexture(GL_TEXTURE_BUFFER,textures[slot]);
        glTexBuffer(GL_TEXTURE_BUFFER,scalar ? GL_R32F : GL_RGBA32F,buffers[slot]);
        glUniform1i(glGetUniformLocation(program,name),slot);
        check();
    }

    static void check() {
        if (glGetError()) {
            throw std::runtime_error("OpenGL BVH resource or draw failed. Try CPU BVH.");
        }
    }

    // Nodes are already stored in preorder by Hierarchy::build.
    static void packNode(const Hierarchy &tree,int index,int escape,std::vector<Pixel> &data) {
        const auto &node=tree.nodes[index];
        data[2*index]={node.box.lo,node.count ? float(node.first) : -1.f};
        data[2*index+1]={node.box.hi,float(node.count ? node.count : escape)};
        if (!node.count) {
            packNode(tree,node.left,node.right,data);
            packNode(tree,node.right,escape,data);
        }
    }

    void uploadScene(const Scene &s,const Hierarchy &tree) {
        // Node escape indices and triangle indices are exact float integers.
        if (tree.nodes.size()>16777216 || tree.triangles.size()>16777216) {
            throw std::runtime_error("Scene too large for OpenGL BVH indices. Select CPU BVH.");
        }
        requireSize("nodes",tree.nodes.size()*2,limit);
        requireSize("triangles",tree.triangles.size()*6,limit);
        requireSize("materials",s.meshes.size()*2,limit);
        std::vector<Pixel> data(tree.nodes.size()*2);
        packNode(tree,0,int(tree.nodes.size()),data);
        table(Nodes,"nodes",data.size(),data.data());
        data.resize(tree.triangles.size()*6);
        size_t at=0;
        for (const auto &tri:tree.triangles) {
            const auto &m=s.meshes[tri.mesh];
            const auto &a=m.vertex(tri.face,0);
            data[at++]={a.p,float(tri.mesh)};
            data[at++]={m.vertex(tri.face,1).p-a.p,float(m.solid[m.indices[tri.face]])};
            data[at++]={m.vertex(tri.face,2).p-a.p,m.mat.cutoff};
            for (int k=0;k<3;k++) {
                const auto &v=m.vertex(tri.face,k);
                data[at++]={{v.u,v.v,v.s},v.tv};
            }
        }
        table(Triangles,"triangles",data.size(),data.data());
        data.clear();
        std::vector<float> alpha;
        std::map<int,int> offsets;
        size_t pixels=0;
        for (const auto &m:s.meshes) {
            if (m.size%64!=0) {
                throw std::runtime_error("OpenGL BVH expects Lightmap sizes divisible by 64");
            }
            auto &mat=m.mat;
            data.push_back({{float(pixels/4096),float(m.size),mat.base.a},mat.cutoff});
            pixels+=m.source.size();

            Pixel description{};
            if (mat.cutoff>0 && mat.baseMap>=0) {
                const auto &tex=s.textures[mat.baseMap];
                auto entry=offsets.emplace(mat.baseMap,int(alpha.size()));
                if (entry.second) {
                    requireSize("alpha",alpha.size()+tex.data.size(),limit);
                    for (const auto &p:tex.data) {
                        alpha.push_back(p.a);
                    }
                }
                int offset=entry.first->second;
                description={{float(offset%4096),float(tex.wrap&1 ? -tex.w : tex.w),
                        float(tex.wrap&2 ? -tex.h : tex.h)},float(offset/4096)};
            }
            data.push_back(description);
        }
        if (alpha.empty()) {
            alpha.push_back(1);
        }
        table(Materials,"materials",data.size(),data.data());
        table(Alpha,"alphaTexels",alpha.size(),alpha.data());
        // Keep each allocation at or below 1 GiB, even on drivers with a
        // larger texel limit. Addresses stay exact signed 32-bit integers.
        pageSize=std::min(limit,1<<26);
        requireSize("bounce radiance",pixels,size_t(pageSize)*maxPages);
        glUniform1i(glGetUniformLocation(program,"pageSize"),pageSize);
        size_t remaining=pixels;
        for (int page=0;page<maxPages;page++) {
            std::string name="sources["+std::to_string(page)+"]";
            if (remaining) {
                size_t count=std::min(remaining,size_t(pageSize));
                table(Sources+page,name.c_str(),count,nullptr);
                remaining-=count;
            } else {
                glUniform1i(glGetUniformLocation(program,name.c_str()),Sources);
            }
        }
        fprintf(stderr,"GL BVH radiance: %zu texels, %zu pages, %d texels/page, GL limit %d\n",
                pixels,(pixels+pageSize-1)/pageSize,pageSize,limit);
        table(Queries,"queries",2*capacity,nullptr);
    }

    void draw(MeshData &m,std::vector<Pixel> &result) {
        int count=int(queries.size()/2);
        int rows=(count+width-1)/width;
        glBindBuffer(GL_TEXTURE_BUFFER,buffers[Queries]);
        glBufferSubData(GL_TEXTURE_BUFFER,0,queries.size()*sizeof(Pixel),queries.data());
        glUniform1i(glGetUniformLocation(program,"queryCount"),count);
        glViewport(0,0,width,rows);
        glDrawArrays(4,0,3);
        glReadBuffer(GL_COLOR_ATTACHMENT0+energyOutput);
        glReadPixels(0,0,width,rows,GL_RGBA,GL_FLOAT,energy.data());
        if (!m.gradient.empty()) {
            glReadBuffer(GL_COLOR_ATTACHMENT0+1-energyOutput);
            glReadPixels(0,0,width,rows,GL_RGBA,GL_FLOAT,moments.data());
        }
        check();
        for (int i=0;i<count;i++) {
            int pixel=int(queries[i*2].a);
            if (energy[i].a==0) {
                m.rejected[pixel]=1;
                continue;
            }
            result[pixel]=energy[i];
            if (!m.gradient.empty()) {
                m.gradient[pixel]=m.gradient[pixel]+moments[i];
            }
        }
        queries.clear();
    }

public:
    void create(const Scene &s,const Hierarchy &tree) {
        glGetIntegerv(GL_MAX_TEXTURE_BUFFER_SIZE,&limit);
        program=lm_LoadProgram(bvhVertex,bvhFragment);
        if (!program) {
            throw std::runtime_error("OpenGL BVH shader failed. Try CPU BVH.");
        }
        glUseProgram(program);
        glGenBuffers(TableCount,buffers);
        glGenTextures(TableCount,textures);
        uploadScene(s,tree);
        glUniform1i(glGetUniformLocation(program,"nodeCount"),int(tree.nodes.size()));
        glUniform1i(glGetUniformLocation(program,"rayCount"),s.rays);
        glUniform1i(glGetUniformLocation(program,"useSky"),(s.flags&SKY)!=0);
        glUniform1i(glGetUniformLocation(program,"ao"),(s.flags&AO)!=0);
        glUniform1i(glGetUniformLocation(program,"withMoment"),(s.flags&DIRECTIONAL)!=0);
        glUniform1f(glGetUniformLocation(program,"nearPlane"),s.nearPlane);
        glUniform1f(glGetUniformLocation(program,"farPlane"),s.farPlane);
        glUniform1f(glGetUniformLocation(program,"skyLimit"),s.skyLimit);
        glUniform3fv(glGetUniformLocation(program,"sky[0]"),9,&s.sky[0].x);
        glGenVertexArrays(1,&vao);
        glBindVertexArray(vao);
        glGenFramebuffers(1,&framebuffer);
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);
        glActiveTexture(GL_TEXTURE0);
        const unsigned attachments[]={GL_COLOR_ATTACHMENT0,GL_COLOR_ATTACHMENT0+1};
        for (int i=0;i<2;i++) {
            targets[i]=image(width,width,nullptr);
            glFramebufferTexture2D(GL_FRAMEBUFFER,attachments[i],GL_TEXTURE_2D,targets[i],0);
        }
        glDrawBuffers(2,attachments);
        energyOutput=glGetFragDataLocation(program,"irradiance");
        if (energyOutput<0 || energyOutput>1 ||
                glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE) {
            throw std::runtime_error("OpenGL BVH needs two floating-point color outputs");
        }
        glDisable(GL_DEPTH_TEST);
        // Bound a single dispatch and readback even at the largest ray count.
        batch=std::min(capacity,1048576/s.rays);
        queries.reserve(batch*2);
        energy.resize(capacity);
        moments.resize(capacity);
        check();
    }

    void beginBounce(const Scene &s,int pass) {
        glUniform1i(glGetUniformLocation(program,"passIndex"),pass);
        size_t address=0;
        for (const auto &m:s.meshes) {
            size_t first=0;
            while (first<m.source.size()) {
                size_t page=address/pageSize;
                size_t offset=address%pageSize;
                size_t count=std::min(m.source.size()-first,pageSize-offset);
                if (offset==0) {
                    glBindBuffer(GL_TEXTURE_BUFFER,buffers[Sources+page]);
                }
                glBufferSubData(GL_TEXTURE_BUFFER,offset*sizeof(Pixel),count*sizeof(Pixel),m.source.data()+first);
                first+=count;
                address+=count;
            }
        }
        check();
    }

    void gather(const Scene &s,MeshData &m,std::vector<Pixel> &result,const Stage &stage) {
        m.rejected.resize(m.texels.size());
        int previous=0;
        for (int i=0;i<int(m.texels.size());i++) {
            if (!m.source[i].a || m.rejected[i]) {
                continue;
            }
            const auto p=s.surface(m,m.texels[i]);
            queries.push_back({p.p+p.geometric*s.nearPlane,float(i)});
            queries.push_back({p.n,0});
            if (int(queries.size())==batch*2) {
                draw(m,result);
                int percent=int(90*size_t(i+1)/m.texels.size());
                if (percent>previous) {
                    stage.report(percent);
                    previous=percent;
                }
            }
        }
        if (!queries.empty()) {
            draw(m,result);
        }
    }

    ~GlBvh() {
        if (program) {
            glDeleteTextures(TableCount,textures);
            glDeleteBuffers(TableCount,buffers);
            glDeleteTextures(2,targets);
            glDeleteFramebuffers(1,&framebuffer);
            glDeleteVertexArrays(1,&vao);
            glDeleteProgram(program);
        }
    }
};
