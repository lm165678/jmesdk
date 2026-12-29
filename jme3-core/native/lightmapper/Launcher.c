// Load only the companion library extracted next to this process.
#include <stdio.h>
#include <string.h>
#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <dlfcn.h>
#include <stdlib.h>
#include <limits.h>
#endif

typedef int (*Run)(int);
int main(int argc, char **argv) {
#ifdef _WIN32
    wchar_t path[32768];
    DWORD size = GetModuleFileNameW(NULL, path, 32768);
    if (!size || size > 32730 || !wcsrchr(path, L'\\')) {
        return 2;
    }
    wcscpy(wcsrchr(path, L'\\') + 1, L"jme-lightmapper.dll");
    HMODULE module = LoadLibraryExW(path, NULL, LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_SYSTEM32);
    Run run = module ? (Run)GetProcAddress(module, "jme_lightmapper_run") : NULL;
#else
    char path[PATH_MAX];
    if (!realpath(argv[0], path) || strlen(path) + 32 >= sizeof(path)) {
        return 2;
    }
#ifdef __APPLE__
    strcpy(strrchr(path, '/') + 1, "libjme-lightmapper.dylib");
#else
    strcpy(strrchr(path, '/') + 1, "libjme-lightmapper.so");
#endif
    void *module = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    Run run = module ? (Run)dlsym(module, "jme_lightmapper_run") : NULL;
    if (!run) {
        fprintf(stderr, "%s\n", dlerror());
    }
#endif
    if (!run) {
        fprintf(stderr, "Cannot load the SDK lightmapper companion library.\n");
        return 2;
    }
    return run(argc == 2 && strcmp(argv[1], "--check") == 0);
}
