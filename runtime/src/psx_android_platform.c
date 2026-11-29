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
    /* turns with the device (portrait or landscape; the manifest honours the rotation lock) */
    setenv("SDL_ORIENTATIONS", "LandscapeLeft LandscapeRight Portrait", 1);
    /* stderr/stdout go nowhere on Android: keep them in a log file next to the game */
    freopen("psx-runtime.log", "w", stderr);
    setvbuf(stderr, NULL, _IONBF, 0);
}

/*
 * Touch gamepad: the Java overlay (GameActivity.TouchPad) reports the whole pad
 * state on every change; it reaches the runtime as an SDL virtual gamepad, so the
 * game sees an ordinary DualShock (analog sticks included) and a real controller
 * keeps working next to it.
 */
#include <jni.h>
#include <SDL3/SDL.h>

static SDL_Joystick *s_touch_pad;

JNIEXPORT void JNICALL Java_dev_recompendium_psx_GameActivity_nativeSetPad(
        JNIEnv *env, jclass cls, jint buttons, jint lx, jint ly, jint rx, jint ry, jint lt, jint rt) {
    (void)env; (void)cls;
    if (!SDL_WasInit(SDL_INIT_JOYSTICK)) return; /* runtime not up yet */
    if (!s_touch_pad) {
        SDL_VirtualJoystickDesc desc;
        SDL_INIT_INTERFACE(&desc);
        desc.type = SDL_JOYSTICK_TYPE_GAMEPAD;
        desc.naxes = SDL_GAMEPAD_AXIS_COUNT;
        desc.nbuttons = SDL_GAMEPAD_BUTTON_COUNT;
        desc.button_mask = (1u << SDL_GAMEPAD_BUTTON_COUNT) - 1u;
        desc.axis_mask = (1u << SDL_GAMEPAD_AXIS_COUNT) - 1u;
        desc.name = "Touch DualShock";
        SDL_JoystickID id = SDL_AttachVirtualJoystick(&desc);
        if (!id || !(s_touch_pad = SDL_OpenJoystick(id))) return;
    }
    for (int b = 0; b < SDL_GAMEPAD_BUTTON_COUNT; ++b)
        SDL_SetJoystickVirtualButton(s_touch_pad, b, (buttons >> b) & 1);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_LEFTX, (Sint16)lx);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_LEFTY, (Sint16)ly);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_RIGHTX, (Sint16)rx);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_RIGHTY, (Sint16)ry);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_LEFT_TRIGGER, (Sint16)lt);
    SDL_SetJoystickVirtualAxis(s_touch_pad, SDL_GAMEPAD_AXIS_RIGHT_TRIGGER, (Sint16)rt);
}
