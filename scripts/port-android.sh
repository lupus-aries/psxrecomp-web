#!/usr/bin/env bash
# Alvo Android do Recompendium: scripts/port-android.sh <nome> <disco>
# Roda DEPOIS do scripts/port.sh do mesmo <nome> (reusa o projeto do jogo, o C gerado, o framework e o disco).
# Gera build/android-<nome>/<nome>.apk (ARM64 nativo, disco dentro): só da instância do dono, nunca publicar.
# Requer: ANDROID_HOME (SDK com NDK 27.1.12297006), JAVA_HOME (JDK 17+), gradle 8.11+ no PATH.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd -P)"
NAME="${1:?uso: port-android.sh <nome> <disco>}"
WORK="$ROOT/games"
OUT="$ROOT/build/android-$NAME"
ENVF="$WORK/$NAME.android-env"
[ -f "$ENVF" ] || { echo "erro: rode scripts/port.sh $NAME antes (falta $ENVF)" >&2; exit 1; }
# shellcheck disable=SC1090
source "$ENVF"
NDK="${ANDROID_NDK:-$ANDROID_HOME/ndk/27.1.12297006}"
[ -f "$NDK/build/cmake/android.toolchain.cmake" ] || { echo "erro: NDK 27.1 não encontrado em $NDK" >&2; exit 1; }
N=4
step() { echo "== [$1/$N] $2"; }

step 1 "framework + Android glue"
python3 "$ROOT/scripts/android/apply_android.py" "$FW" "$ROOT"

step 2 "compilando para ARM64 (C -> libmain.so)"
# PSX_ANDROID_WORK: outro disco para objetos e staging (o C gerado continua no projeto do jogo)
AW="${PSX_ANDROID_WORK:-$WORK}"
B="$AW/build-android-$(basename "$GAME")"
STAMP="$(cd "$FW" && pwd -P)|$(sha256sum "$ROOT/scripts/android/apply_android.py" "$ROOT/runtime/src/psx_android_platform.c" | sha256sum | cut -c1-16)"
[ "$(cat "$B/.psx-android-root" 2>/dev/null)" = "$STAMP" ] || rm -rf "$B"
mkdir -p "$B"; echo "$STAMP" > "$B/.psx-android-root"
cmake -S "$GAME" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared \
    -DPSX_RECOMP_UI=OFF -DPSX_NETPLAY=OFF -DPSX_REWIND=OFF -DPSX_ENABLE_VULKAN=OFF \
    $( [ "$GENERIC" = 1 ] && echo -DPSX_NATIVE_CPU_SPANS=OFF ) \
    > "$WORK/$NAME-android-configure.log" 2>&1 || { tail -5 "$WORK/$NAME-android-configure.log" >&2; exit 1; }
cmake --build "$B" --target psx-runtime -- -j"${JOBS:-$(nproc)}" > "$WORK/$NAME-android-build.log" 2>&1 \
  || { grep -m5 -E "error" "$WORK/$NAME-android-build.log" >&2; exit 1; }

step 3 "arquivos do jogo"
STAGE="$AW/android-stage-$NAME"
rm -rf "$STAGE"; mkdir -p "$STAGE/jni/arm64-v8a" "$STAGE/assets/game/disc"
LLVM="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
"$LLVM/bin/llvm-strip" -o "$STAGE/jni/arm64-v8a/libmain.so" "$B/libmain.so"
cp "$LLVM/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$STAGE/jni/arm64-v8a/"
G="$STAGE/assets/game"
for d in bios mods assets; do [ -d "$B/$d" ] && cp -r "$B/$d" "$G/"; done
cp "$GAME/game.toml" "$G/"
[ -f "$B/game_options.toml" ] && cp "$B/game_options.toml" "$G/"
GAME_EXE="$(python3 -c 'import sys,tomllib;print(tomllib.load(open(sys.argv[1],"rb"))["game"]["exe"])' "$GAME/game.toml")"
mkdir -p "$G/$(dirname "$GAME_EXE")"; cp "$GAME/$GAME_EXE" "$G/$GAME_EXE"
cp "$DISC"/* "$G/disc/"
FIRST_BIN="$G/disc/$(grep -o 'FILE "[^"]*"' "$G/disc/game.cue" | head -1 | sed 's/^FILE "//; s/"$//')"
sha256sum "$FIRST_BIN" | cut -d' ' -f1 > "$FIRST_BIN.sha256"
# mesmos mods desligados que na web (diagnóstico, widescreen, PGXP)
python3 "$ROOT/scripts/web/mod_state.py" "$G/mods" "$(cat "$FIRST_BIN.sha256")" psx.enhancement.pgxp/pgxp

step 4 "APK"
TITLE="$(python3 -c 'import sys,tomllib;print(tomllib.load(open(sys.argv[1],"rb"))["game"]["name"])' "$GAME/game.toml")"
APPID="dev.recompendium.psx.$(echo "$NAME" | tr -c 'a-zA-Z0-9\n' '_' | tr 'A-Z' 'a-z' | sed 's/^\([0-9]\)/g\1/')"
APP="$STAGE/app"
cp -r "$ROOT/scripts/android/app" "$APP"
echo "sdk.dir=$ANDROID_HOME" > "$APP/local.properties"
gradle --no-daemon -q -p "$APP" :app:assembleRelease \
  -PpsxAppId="$APPID" -PpsxTitle="$TITLE" \
  -PpsxSdlJava="$B/_deps/sdl3-src/android-project/app/src/main/java" \
  -PpsxJniLibs="$STAGE/jni" -PpsxAssets="$STAGE/assets" > "$WORK/$NAME-android-gradle.log" 2>&1 \
  || { grep -E "error|FAILED|What went wrong" -A3 "$WORK/$NAME-android-gradle.log" | tail -30 >&2; exit 1; }
rm -rf "$OUT"; mkdir -p "$OUT"
cp "$APP/app/build/outputs/apk/release/app-release.apk" "$OUT/$NAME.apk"
rm -rf "$STAGE"   # disco e libs copiados de novo a cada build
echo "   $OUT/$NAME.apk ($(du -h "$OUT/$NAME.apk" | cut -f1))"
