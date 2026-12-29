// Private SDK worker protocol. All supported targets are little endian.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <stdexcept>
#include <thread>
#include <atomic>
#include <vector>
#include <limits>
#include <utility>
#include <memory>

constexpr float pi = 3.14159265359f;
struct V {
    float x=0, y=0, z=0;
    float axis(int a) const { return a==0 ? x : a==1 ? y : z; }
    V operator+(V b) const { return {x+b.x,y+b.y,z+b.z}; }
    V operator-(V b) const { return {x-b.x,y-b.y,z-b.z}; }
    V operator*(V b) const { return {x*b.x,y*b.y,z*b.z}; }
    V operator*(float a) const { return {x*a,y*a,z*a}; }
    float dot(V b) const { return x*b.x+y*b.y+z*b.z; }
    V cross(V b) const { return {y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x}; }
    float length() const { return sqrtf(dot(*this)); }
    V unit() const { return *this*(1/std::max(1e-15f,length())); }
    float luma() const { return dot({.2126f,.7152f,.0722f}); }
    V positive() const { return {std::max(0.f,x),std::max(0.f,y),std::max(0.f,z)}; }
};
struct Pixel {
    V rgb;
    float a=0;
    Pixel operator+(Pixel p) const { return {rgb+p.rgb,a+p.a}; }
    Pixel operator*(float k) const { return {rgb*k,a*k}; }
};
struct Vertex {
    V p,n,t;
    float hand,u,v,s,tv;
};
struct Surface {
    V p,n,geometric,albedo,emissive;
    float opacity;
};
struct Box {
    V lo{1e30f,1e30f,1e30f},hi{-1e30f,-1e30f,-1e30f};
    void grow(V p) {
        lo={std::min(lo.x,p.x),std::min(lo.y,p.y),std::min(lo.z,p.z)};
        hi={std::max(hi.x,p.x),std::max(hi.y,p.y),std::max(hi.z,p.z)};
    }
    bool intersects(V p,V inv,float limit) const {
        V a=(lo-p)*inv,b=(hi-p)*inv;
        return std::max({0.f,std::min(a.x,b.x),std::min(a.y,b.y),std::min(a.z,b.z)})
            <=std::min({limit,std::max(a.x,b.x),std::max(a.y,b.y),std::max(a.z,b.z)});
    }
};
struct Input {
    FILE *in=fopen("scene.bin","rb");
    template<class T> void read(T *p,size_t count=1) {
        if (!in || fread(p,sizeof(T),count,in)!=count) {
            throw std::runtime_error("Truncated scene snapshot");
        }
    }
    template<class T> T value() {
        T data;
        read(&data);
        return data;
    }
    int number(int minimum,int maximum) {
        int n=value<int>();
        if (n<minimum || n>maximum) {
            throw std::runtime_error("Out of range scene field");
        }
        return n;
    }
    ~Input() {
        if (in) {
            fclose(in);
        }
    }
};
struct Texture {
    int w,h,wrap;
    std::vector<Pixel> data;
    Pixel at(int x,int y) const {
        x=wrap&1 ? (x%w+w)%w : std::clamp(x,0,w-1);
        y=wrap&2 ? (y%h+h)%h : std::clamp(y,0,h-1);
        return data[y*w+x];
    }
    Pixel sample(float u,float v) const {
        float x=u*w-.5f,y=v*h-.5f;
        int ix=int(floorf(x)),iy=int(floorf(y));
        float a=x-ix,b=y-iy;
        return (at(ix,iy)*(1-a)+at(ix+1,iy)*a)*(1-b)
              +(at(ix,iy+1)*(1-a)+at(ix+1,iy+1)*a)*b;
    }
};
struct Material {
    Pixel base;
    V emissive;
    float metallic,roughness,cutoff,normalScale,normalType,emissivePower;
    int baseMap,normalMap,emissiveMap,mrMap,metalMap;
};
struct Light {
    int type;
    V p,dir,color;
    float range,inner,outer;
    int castShadow;
};
struct Texel {
    int face=-1;
    float u=0,v=0,area=0;
};
struct MeshData {
    int size;
    Material mat;
    std::vector<Vertex> vertices;
    std::vector<int> indices;
    Box box;
    std::vector<Texel> texels;
    std::vector<Pixel> source,total,gradient;
    std::vector<uint8_t> solid,rejected;
    const Vertex &vertex(int face,int i) const {
        return vertices[indices[face+i]];
    }
};
enum { OPEN_GL=1, AO=2, DIRECTIONAL=4, SKY=8, INDIRECT=16, EMISSION=32, DUAL_GL=64, SOFTEN_GL=128, GPU_BVH=256 };
struct Scene {
    int flags,hemi,bounces,interpolation,rays;
    float threshold,nearPlane,farPlane,skyLimit;
    // Only the first gather can see the sky. AO and later bounces keep
    // their configured range, including when Sky lighting is enabled.
    float gatherLimit(int pass) const {
        return pass==0 && (flags&SKY) && !(flags&AO) ? skyLimit : farPlane;
    }
    V sky[9];
    std::vector<Texture> textures;
    std::vector<Light> lights;
    std::vector<MeshData> meshes;
    void load() {
        Input in;
        in.number(0x52414433,0x52414433);
        flags=in.number(0,511);
        if ((flags&GPU_BVH) && (!(flags&OPEN_GL) || (flags&DUAL_GL))) {
            throw std::runtime_error("OpenGL BVH requires a single GL context");
        }
        hemi=in.number(16,512);
        bounces=in.number(1,16);
        interpolation=in.number(0,8);
        rays=in.number(1,8192);
        threshold=in.value<float>();
        nearPlane=in.value<float>();
        farPlane=in.value<float>();
        if ((hemi&(hemi-1)) || !(nearPlane>0 && farPlane>nearPlane && threshold>=0)) {
            throw std::runtime_error("Invalid sampling settings");
        }
        in.read(sky,9);
        textures.resize(in.number(0,65536));
        for (auto &texture:textures) {
            texture.w=in.number(1,16384);
            texture.h=in.number(1,16384);
            texture.wrap=in.number(0,3);
            texture.data.resize(texture.w*texture.h);
            in.read(texture.data.data(),texture.data.size());
        }
        lights.resize(in.number(0,65536));
        in.read(lights.data(),lights.size());
        Box bounds;
        meshes.resize(in.number(1,100000));
        for (auto &m:meshes) {
            m.size=in.number(64,4096);
            in.read(&m.mat);
            for (int id:{m.mat.baseMap,m.mat.normalMap,m.mat.emissiveMap,m.mat.mrMap,m.mat.metalMap}) {
                if (id < -1 || id>=int(textures.size())) {
                    throw std::runtime_error("Bad material reference");
                }
            }
            m.vertices.resize(in.number(3,32000000));
            m.indices.resize(in.number(3,96000000));
            in.read(m.vertices.data(),m.vertices.size());
            in.read(m.indices.data(),m.indices.size());
            for (auto &v:m.vertices) {
                m.box.grow(v.p);
            }
            bounds.grow(m.box.lo);
            bounds.grow(m.box.hi);
            for (int i:m.indices) {
                if (i<0 || i>=int(m.vertices.size()) || m.indices.size()%3) {
                    throw std::runtime_error("Bad triangle");
                }
            }
        }
        // A finite transport cutoff is not an opening to the sky. The
        // diagonal covers every pair of static surfaces, plus ray bias.
        skyLimit=std::max(farPlane,(bounds.hi-bounds.lo).length()*1.0001f+2*nearPlane);
    }
    Surface surface(const MeshData &m,const Texel &q) const {
        auto &a=m.vertex(q.face,0),&b=m.vertex(q.face,1),&c=m.vertex(q.face,2);
        float x=1-q.u-q.v,y=q.u,z=q.v;
        float u=a.u*x+b.u*y+c.u*z,v=a.v*x+b.v*y+c.v*z;
        auto &mat=m.mat;
        Pixel base=mat.base;
        if (mat.baseMap>=0) {
            auto k=textures[mat.baseMap].sample(u,v);
            base={base.rgb*k.rgb,base.a*k.a};
        }
        V e=mat.emissive;
        if (mat.emissiveMap>=0) {
            auto k=textures[mat.emissiveMap].sample(u,v);
            e=e*k.rgb*powf(std::max(k.a,0.f),mat.emissivePower);
        }
        float metal=mat.metallic;
        if (mat.mrMap>=0) {
            metal*=textures[mat.mrMap].sample(u,v).rgb.z;
        } else if (mat.metalMap>=0) {
            metal*=textures[mat.metalMap].sample(u,v).rgb.x;
        }
        V n=(a.n*x+b.n*y+c.n*z).unit(),g=n;
        if (mat.normalMap>=0) {
            V t=a.t*x+b.t*y+c.t*z;
            t=(t-n*n.dot(t)).unit();
            V local=textures[mat.normalMap].sample(u,v).rgb*2-V{1,1,1};
            if (t.dot(t)>.5f) {
                n=(t*(local.x*mat.normalScale)+n.cross(t)*(a.hand*mat.normalType*local.y*mat.normalScale)+n*local.z).unit();
            }
        }
        return {a.p*x+b.p*y+c.p*z,n,g,base.rgb*(1-std::clamp(metal,0.f,1.f)),e,base.a};
    }
    V environment(V d) const {
        float x=d.x,y=d.y,z=d.z;
        return (sky[0]+sky[1]*y+sky[2]*z+sky[3]*x+sky[4]*(x*y)+sky[5]*(y*z)
                +sky[6]*(3*z*z-1)+sky[7]*(x*z)+sky[8]*(x*x-y*y)).positive();
    }
};
struct Triangle {
    int mesh,face;
    V center;
};
struct Branch {
    Box box;
    int first=0,count=0,left=-1,right=-1;
};
struct Hierarchy {
    Scene &scene;
    std::vector<Branch> nodes;
    std::vector<Triangle> triangles;
    explicit Hierarchy(Scene &s):scene(s) {
        for (int j=0;j<int(s.meshes.size());++j) {
            auto &m=s.meshes[j];
            for (int i=0;i<int(m.indices.size());i+=3) {
                triangles.push_back({j,i,(m.vertex(i,0).p+m.vertex(i,1).p+m.vertex(i,2).p)*(1.f/3)});
            }
        }
        build(0,int(triangles.size()));
    }
    int build(int start,int end) {
        int index=int(nodes.size());
        nodes.emplace_back();
        Branch b;
        Box centers;
        for (int i=start;i<end;i++) {
            auto &f=triangles[i];
            centers.grow(f.center);
            for (int k=0;k<3;k++) {
                b.box.grow(scene.meshes[f.mesh].vertex(f.face,k).p);
            }
        }
        if (end-start<=6) {
            b.first=start;
            b.count=end-start;
        } else {
            V d=centers.hi-centers.lo;
            int axis=d.x>d.y ? 0:1;
            if (d.z>d.axis(axis)) {
                axis=2;
            }
            int mid=(start+end)/2;
            std::nth_element(triangles.begin()+start,triangles.begin()+mid,triangles.begin()+end,
                [axis](auto &a,auto &b){return a.center.axis(axis)<b.center.axis(axis);});
            b.left=build(start,mid);
            b.right=build(mid,end);
        }
        nodes[index]=b;
        return index;
    }
    bool trace(V p,V dir,float limit,V *radiance=nullptr) const {
        auto inverse=[](float a){return fabsf(a)<1e-24f ? 1e24f : 1/a;};
        V inv{inverse(dir.x),inverse(dir.y),inverse(dir.z)};
        int stack[64]={},top=1;
        bool hit=false;
        while (top) {
            auto &b=nodes[stack[--top]];
            if (!b.box.intersects(p,inv,limit)) {
                continue;
            }
            if (!b.count) {
                stack[top++]=b.left;
                stack[top++]=b.right;
                continue;
            }
            for (int i=b.first;i<b.first+b.count;i++) {
                auto &f=triangles[i];
                auto &m=scene.meshes[f.mesh];
                auto &a=m.vertex(f.face,0),&v=m.vertex(f.face,1),&w=m.vertex(f.face,2);
                V e=v.p-a.p,g=w.p-a.p,h=dir.cross(g);
                float det=e.dot(h);
                if (fabsf(det)<1e-10f) {
                    continue;
                }
                V r=p-a.p;
                float u=r.dot(h)/det;
                if (u<0 || u>1) {
                    continue;
                }
                V q=r.cross(e);
                float t=dir.dot(q)/det,d=g.dot(q)/det;
                if (t<0 || t+u>1 || d<=scene.nearPlane*.1f || d>=limit) {
                    continue;
                }
                if (m.mat.cutoff>0 && scene.surface(m,{f.face,u,t}).opacity<m.mat.cutoff) {
                    continue;
                }
                if (!radiance) {
                    return true;
                }
                hit=true;
                limit=d;
                int x=std::clamp(int((a.s*(1-u-t)+v.s*u+w.s*t)*m.size),0,m.size-1);
                int y=std::clamp(int((a.tv*(1-u-t)+v.tv*u+w.tv*t)*m.size),0,m.size-1);
                // Beyond the transport radius an opaque hit only blocks sky.
                *radiance=d<scene.farPlane ? m.source[y*m.size+x].rgb : V{};
            }
        }
        return hit;
    }
};
