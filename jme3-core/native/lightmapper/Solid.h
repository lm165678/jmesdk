#pragma once
#include "Scene.h"
#include <array>
#include <map>
#include <unordered_map>

// A single exported geometry can contain both closed props and two-sided
// sheets. Weld positions only for classification, never for UV filtering.
static std::vector<uint8_t> solidVertices(const MeshData &m) {
    std::vector<uint8_t> solid(m.vertices.size());
    if (m.mat.cutoff>0 && m.mat.baseMap>=0) {
        return solid;
    }
    std::vector<int> welded(m.vertices.size());
    {
        std::map<std::array<float,3>,int> positions;
        for (int i=0;i<int(m.vertices.size());i++) {
            V p=m.vertices[i].p;
            auto entry=positions.emplace(std::array<float,3>{p.x,p.y,p.z},i);
            welded[i]=entry.first->second;
        }
    }
    std::vector<int> parent=welded;
    auto root=[&](int i) {
        while (parent[i]!=i) {
            parent[i]=parent[parent[i]];
            i=parent[i];
        }
        return i;
    };
    struct Edge {
        int count=0;
        int balance=0;
    };
    std::unordered_map<uint64_t,Edge> edges;
    for (int f=0;f<int(m.indices.size());f+=3) {
        for (int k=0;k<3;k++) {
            int a=welded[m.indices[f+k]];
            int b=welded[m.indices[f+(k+1)%3]];
            int ra=root(a);
            int rb=root(b);
            parent[ra]=rb;
            uint64_t key=(uint64_t(std::min(a,b))<<32)|uint32_t(std::max(a,b));
            auto &edge=edges[key];
            edge.count++;
            edge.balance+=a<b ? 1 : -1;
        }
    }
    std::vector<uint8_t> open(m.vertices.size());
    for (const auto &entry:edges) {
        if (entry.second.count!=2 || entry.second.balance!=0) {
            open[root(int(entry.first>>32))]=1;
        }
    }
    // An inward-facing closed room must still receive interior light.
    std::vector<double> volume(m.vertices.size());
    for (int f=0;f<int(m.indices.size());f+=3) {
        int id=root(m.indices[f]);
        V origin=m.vertices[id].p;
        V a=m.vertex(f,0).p-origin;
        V b=m.vertex(f,1).p-origin;
        V c=m.vertex(f,2).p-origin;
        volume[id]+=a.dot(b.cross(c));
    }
    for (int i=0;i<int(m.vertices.size());i++) {
        int id=root(i);
        solid[i]=!open[id] && volume[id]>0;
    }
    return solid;
}
