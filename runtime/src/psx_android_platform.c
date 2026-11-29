/*
 * Android host glue for psxrecomp (applied by scripts/android/apply_android.py).
 *
 * - Bionic has no ucontext (getcontext/makecontext/swapcontext), so like the
 *   browser build only the HLE scheduler is supported: fibers are identity stubs.
 * - The game files (game.toml, bios/, mods/, exe, disc/) are copied by the Java
 *   activity into the app's private files directory; the runtime opens them by
 *   relative path, so the working directory moves there when libmain.so loads.
 * - Desktop-GL-only entry points the GL renderer references are stubbed; the
 *   Android build presents through the software renderer.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "psx_fiber.h"

static int s_main_context;

psx_fiber_t psx_fiber_convert_thread(void) { return &s_main_context; }
psx_fiber_t psx_fiber_current(void) { return &s_main_context; }

psx_fiber_t psx_fiber_create(size_t stack_size, psx_fiber_entry entry, void *arg) {
    (void)stack_size; (void)entry; (void)arg;
    fprintf(stderr, "psxrecomp(android): legacy fiber scheduler unsupported; use the HLE scheduler\n");
    return NULL;
}

void psx_fiber_switch(psx_fiber_t target) {
    if (target != &s_main_context) {
        fprintf(stderr, "psxrecomp(android): fiber switch requested; aborting\n");
        abort();
    }
}

void psx_fiber_destroy(psx_fiber_t fiber) { (void)fiber; }

void glGetTexImage(unsigned target, int level, unsigned format, unsigned type, void *pixels) {
    (void)target; (void)level; (void)format; (void)type; (void)pixels;
}

void glGetTexLevelParameteriv(unsigned target, int level, unsigned pname, int *params) {
    (void)target; (void)level; (void)pname;
    if (params) *params = 0;
}

void glClearDepthf(float depth);
void glClearDepth(double depth) { glClearDepthf((float)depth); }

/* /data/data/<package>/files, with the package read from /proc/self/cmdline */
__attribute__((constructor)) static void psx_android_chdir_files(void) {
    char pkg[256] = {0};
    FILE *f = fopen("/proc/self/cmdline", "rb");
    if (!f) return;
    size_t n = fread(pkg, 1, sizeof pkg - 1, f);
    fclose(f);
    pkg[n] = 0;
    char *colon = strchr(pkg, ':'); /* ":service" process suffix */
    if (colon) *colon = 0;
    char dir[320];
    snprintf(dir, sizeof dir, "/data/data/%s/files", pkg);
    if (chdir(dir) != 0) fprintf(stderr, "psxrecomp(android): chdir %s failed\n", dir);
    /* the runtime asks for a resizable 4:3 window, which SDL turns into "any orientation" */
    setenv("SDL_ORIENTATIONS", "LandscapeLeft LandscapeRight", 1);
    /* stderr/stdout go nowhere on Android: keep them in a log file next to the game */
    freopen("psx-runtime.log", "w", stderr);
    setvbuf(stderr, NULL, _IONBF, 0);
}
