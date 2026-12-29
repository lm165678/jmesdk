// Offscreen GL 3.2 in a disposable worker. No SDK context or shared GL state.
#pragma once
#include <cstddef>
#include <cstdio>
#include <cstdlib>
#include <cmath>
#include <cstring>
#include <stdexcept>
#include <string>
using std::isfinite;
#ifdef _WIN32
#define NOMINMAX
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static thread_local HMODULE glLib;
static void* glSymbol(const char* name) {
    auto p = wglGetProcAddress(name);
    return (void*)(p ? p : GetProcAddress(glLib, name));
}
static void openContext() {
    glLib = LoadLibraryExA("opengl32.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32);
    HWND win = CreateWindowA("STATIC", "Lightmapper", WS_POPUP, 0, 0, 1, 1, nullptr, nullptr, nullptr, nullptr);
    if (!win) throw std::runtime_error("Cannot create hidden GL window");
    HDC dc = GetDC(win);
    PIXELFORMATDESCRIPTOR pf = {};
    pf.nSize = sizeof(pf);
    pf.nVersion = 1;
    pf.dwFlags = PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL;
    pf.iPixelType = PFD_TYPE_RGBA;
    pf.cColorBits = 24;
    int format = ChoosePixelFormat(dc, &pf);
    if (!format || !SetPixelFormat(dc,format,&pf) || !wglMakeCurrent(dc,wglCreateContext(dc)))
        throw std::runtime_error("WGL context unavailable");
}
#else
#include <dlfcn.h>
static thread_local void* glLib;
#ifdef __APPLE__
static void* glSymbol(const char* name) {
    return dlsym(glLib,name);
}
static void openContext() {
    glLib = dlopen("/System/Library/Frameworks/OpenGL.framework/OpenGL", RTLD_NOW);
    int attributes[] = {99,0x3200,73,0};
    void *pf=nullptr, *ctx=nullptr;
    int count=0;
    auto choose = (int(*)(int*,void**,int*))glSymbol("CGLChoosePixelFormat");
    auto create = (int(*)(void*,void*,void**))glSymbol("CGLCreateContext");
    auto current = (int(*)(void*))glSymbol("CGLSetCurrentContext");
    if (!choose || !create || !current || choose(attributes,&pf,&count) || !count ||
        create(pf,nullptr,&ctx) || current(ctx)) throw std::runtime_error("CGL 3.2 unavailable");
}
#else
static thread_local void* (*eglProc)(const char*);
static void* glSymbol(const char* name) {
    return eglProc(name);
}
static void openContext() {
    glLib = dlopen("libEGL.so.1", RTLD_NOW);
    if (!glLib) throw std::runtime_error("libEGL.so.1 unavailable");
    eglProc = (void*(*)(const char*))dlsym(glLib,"eglGetProcAddress");
    if (!eglProc) throw std::runtime_error("No EGL loader");
    auto display=(void*(*)(void*))dlsym(glLib,"eglGetDisplay");
    auto init=(int(*)(void*,int*,int*))dlsym(glLib,"eglInitialize");
    auto bind=(int(*)(int))dlsym(glLib,"eglBindAPI");
    auto choose=(int(*)(void*,const int*,void**,int,int*))dlsym(glLib,"eglChooseConfig");
    auto ctx=(void*(*)(void*,void*,void*,const int*))dlsym(glLib,"eglCreateContext");
    auto surface=(void*(*)(void*,void*,const int*))dlsym(glLib,"eglCreatePbufferSurface");
    auto make=(int(*)(void*,void*,void*,void*))dlsym(glLib,"eglMakeCurrent");
    void *d=display(nullptr), *conf=nullptr;
    int n=0;
    if (!init(d,nullptr,nullptr)) {
        auto platform=(void*(*)(unsigned,void*,const int*))eglProc("eglGetPlatformDisplayEXT");
        if (!platform || !init(d=platform(0x31DD,nullptr,nullptr),nullptr,nullptr))
            throw std::runtime_error("EGL display unavailable");
    }
    int config[]={0x3033,1,0x3040,8,0x3038}, size[]={0x3057,1,0x3056,1,0x3038};
    if (!bind(0x30A2) || !choose(d,config,&conf,1,&n) || !n) throw std::runtime_error("No EGL GL config");
    void *p=surface(d,conf,size), *c=ctx(d,conf,nullptr,nullptr);
    if (!p || !c || !make(d,p,p,c)) throw std::runtime_error("EGL GL context unavailable");
}
#endif
#endif

using GLint=int;
using GLuint=unsigned;
using GLenum=unsigned;
enum : unsigned {
    GL_TEXTURE_BUFFER=0x8C2A, GL_MAX_TEXTURE_BUFFER_SIZE=0x8C2B, GL_R32F=0x822E,
    GL_STATIC_DRAW=0x88E4, GL_DYNAMIC_DRAW=0x88E8,
    GL_RED=0x1903, GL_R8=0x8229,
    GL_TEXTURE_2D=0xDE1, GL_RGB=0x1907, GL_RGBA=0x1908, GL_RG=0x8227,
    GL_RG32F=0x8230, GL_RGBA32F=0x8814, GL_FLOAT=0x1406, GL_UNSIGNED_BYTE=0x1401,
    GL_UNSIGNED_SHORT=0x1403, GL_UNSIGNED_INT=0x1405, GL_TEXTURE0=0x84C0, GL_TEXTURE1=0x84C1,
    GL_CLAMP_TO_EDGE=0x812F, GL_REPEAT=0x2901, GL_NEAREST=0x2600, GL_TEXTURE_WRAP_S=0x2802,
    GL_TEXTURE_WRAP_T=0x2803, GL_TEXTURE_MIN_FILTER=0x2801, GL_TEXTURE_MAG_FILTER=0x2800,
    GL_FRAMEBUFFER=0x8D40, GL_READ_FRAMEBUFFER=0x8CA8, GL_DRAW_FRAMEBUFFER=0x8CA9,
    GL_RENDERBUFFER=0x8D41, GL_FRAMEBUFFER_COMPLETE=0x8CD5, GL_COLOR_ATTACHMENT0=0x8CE0,
    GL_DEPTH_ATTACHMENT=0x8D00, GL_DEPTH_COMPONENT24=0x81A6, GL_PIXEL_PACK_BUFFER=0x88EB,
    GL_DEPTH_TEST=0xB71, GL_COLOR_BUFFER_BIT=0x4000, GL_DEPTH_BUFFER_BIT=0x100,
    GL_VERTEX_SHADER=0x8B31, GL_FRAGMENT_SHADER=0x8B30, GL_COMPILE_STATUS=0x8B81,
    GL_LINK_STATUS=0x8B82, GL_INFO_LOG_LENGTH=0x8B84, GL_TRIANGLE_STRIP=5
};
#define GL_LIST(F) \
 F(void,GetIntegerv,unsigned,int*) F(void,TexBuffer,unsigned,unsigned,unsigned) \
 F(void,BufferSubData,unsigned,ptrdiff_t,ptrdiff_t,const void*) F(void,DeleteBuffers,int,const unsigned*) \
 F(void,DrawBuffers,int,const unsigned*) F(int,GetFragDataLocation,unsigned,const char*) F(void,Uniform1f,int,float) \
 F(void,ActiveTexture,unsigned) F(void,AttachShader,unsigned,unsigned) \
 F(void,BindBuffer,unsigned,unsigned) F(void,BindFramebuffer,unsigned,unsigned) \
 F(void,BindRenderbuffer,unsigned,unsigned) F(void,BindTexture,unsigned,unsigned) F(void,BindVertexArray,unsigned) \
 F(unsigned,CheckFramebufferStatus,unsigned) F(void,Clear,unsigned) F(void,ClearColor,float,float,float,float) \
 F(void,CompileShader,unsigned) F(void,CopyTexSubImage2D,unsigned,int,int,int,int,int,int,int) \
 F(unsigned,CreateProgram,void) F(unsigned,CreateShader,unsigned) F(void,DeleteFramebuffers,int,const unsigned*) \
 F(void,DeleteProgram,unsigned) F(void,DeleteRenderbuffers,int,const unsigned*) F(void,DeleteShader,unsigned) \
 F(void,DeleteTextures,int,const unsigned*) F(void,DeleteVertexArrays,int,const unsigned*) F(void,Disable,unsigned) \
 F(void,DrawArrays,unsigned,int,int) F(void,Enable,unsigned) F(void,FramebufferRenderbuffer,unsigned,unsigned,unsigned,unsigned) \
 F(void,FramebufferTexture2D,unsigned,unsigned,unsigned,unsigned,int) F(void,GenFramebuffers,int,unsigned*) \
 F(void,GenRenderbuffers,int,unsigned*) F(void,GenTextures,int,unsigned*) F(void,GenVertexArrays,int,unsigned*) \
 F(void,GetProgramInfoLog,unsigned,int,int*,char*) F(void,GetProgramiv,unsigned,unsigned,int*) \
 F(void,GetShaderInfoLog,unsigned,int,int*,char*) F(void,GetShaderiv,unsigned,unsigned,int*) \
 F(void,GetTexImage,unsigned,int,unsigned,unsigned,void*) F(int,GetUniformLocation,unsigned,const char*) \
 F(void,LinkProgram,unsigned) F(void,ReadBuffer,unsigned) F(void,ReadPixels,int,int,int,int,unsigned,unsigned,void*) \
 F(void,RenderbufferStorage,unsigned,unsigned,int,int) F(void,ShaderSource,unsigned,int,const char* const*,const int*) \
 F(void,TexImage2D,unsigned,int,int,int,int,int,unsigned,unsigned,const void*) F(void,TexParameteri,unsigned,unsigned,int) \
 F(void,Uniform3fv,int,int,const float*) F(void,Uniform1i,int,int) F(void,UseProgram,unsigned) F(void,Viewport,int,int,int,int) \
 F(void,UniformMatrix4fv,int,int,unsigned char,const float*) F(void,GenBuffers,int,unsigned*) \
 F(void,BufferData,unsigned,ptrdiff_t,const void*,unsigned) F(void,EnableVertexAttribArray,unsigned) \
 F(void,VertexAttribPointer,unsigned,int,unsigned,unsigned char,int,const void*) F(int,GetAttribLocation,unsigned,const char*) \
 F(void,DrawElements,unsigned,int,unsigned,const void*) F(const unsigned char*,GetString,unsigned) F(unsigned,GetError,void)
#define GL_DECLARE(type,name,...) static thread_local type (*gl##name)(__VA_ARGS__);
GL_LIST(GL_DECLARE)
static void loadGl() {
    openContext();
#define GL_BIND(type,name,...) gl##name = (decltype(gl##name))glSymbol("gl" #name); if (!gl##name) throw std::runtime_error("Missing gl" #name);
    GL_LIST(GL_BIND)
    fprintf(stderr,"GL %s, %s\n", glGetString(0x1F01),glGetString(0x1F02));
}
#define LIGHTMAPPER_IMPLEMENTATION
#include "lightmapper.h"
