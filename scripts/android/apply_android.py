#!/usr/bin/env python3
"""Apply the Android host glue to a psxrecomp framework tree. Idempotent.

usage: apply_android.py <framework tree> <this fork's root>

Anchored like scripts/web/apply_web.py, and every change is guarded by
if(ANDROID), so the same tree keeps building for the desktop and the browser.
The runtime target becomes libmain.so (what SDL3's SDLActivity loads).
"""
import pathlib
import re
import shutil
import sys

FW = pathlib.Path(sys.argv[1])
ROOT = pathlib.Path(sys.argv[2])

shutil.copyfile(ROOT / 'runtime/src/psx_android_platform.c', FW / 'runtime/src/psx_android_platform.c')

TOP = '''if(ANDROID)
    # libmain.so is a shared object: every static piece linked into it must be PIC.
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    # the runtime target is declared as an executable (-fPIE): force real PIC (TLS models included)
    add_compile_options(-fPIC)
endif()
'''
SOURCES = '''if(ANDROID)
    # Bionic has no ucontext: HLE scheduler only, like the browser build.
    list(REMOVE_ITEM PSXRECOMP_RUNTIME_SOURCES ${PSXRECOMP_ROOT}/runtime/src/psx_fiber.c)
    list(APPEND PSXRECOMP_RUNTIME_SOURCES ${PSXRECOMP_ROOT}/runtime/src/psx_android_platform.c)
endif()
'''
TARGET = '''    if(ANDROID)
        target_compile_definitions(${target} PRIVATE PSX_ANDROID=1)
        # SDLActivity loads libmain.so; SDL_main.h renames main() to SDL_main().
        target_link_options(${target} PRIVATE -shared -Wl,-Bsymbolic -Wl,--no-undefined)
        target_link_libraries(${target} PRIVATE GLESv3 EGL android log)
        set_target_properties(${target} PROPERTIES OUTPUT_NAME main PREFIX lib SUFFIX .so)
    endif()
'''

path = FW / 'runtime/runtime.cmake'
text = path.read_text()
if 'psx_android_platform.c' not in text:
    m = re.search(r'^set\(PSX_SDL_BACKEND\b', text, re.M)
    if not m:
        sys.exit('android: anchor set(PSX_SDL_BACKEND) not found')
    text = text[:m.start()] + TOP + text[m.start():]
    # after the web block when present, else right after the source list
    m = re.search(r'^if\(EMSCRIPTEN\)\n    # Browser: no ucontext.*?^endif\(\)\n', text, re.M | re.S) \
        or re.search(r'^set\(PSXRECOMP_RUNTIME_SOURCES\b.*?^\)\n', text, re.M | re.S)
    if not m:
        sys.exit('android: runtime source list not found')
    text = text[:m.end()] + SOURCES + text[m.end():]
    m = re.search(r'^function\(psxrecomp_add_runtime_target target\)\n.*?^endfunction\(\)', text, re.M | re.S)
    if not m:
        sys.exit('android: psxrecomp_add_runtime_target not found')
    end = m.end() - len('endfunction()')
    text = text[:end] + TARGET + text[end:]
    path.write_text(text)
print('   android glue applied')
