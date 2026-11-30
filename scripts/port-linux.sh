#!/usr/bin/env bash
# Alvo Linux do Recompendium: scripts/port-linux.sh <nome> <disco>
# Roda DEPOIS do scripts/port.sh do mesmo <nome> (reusa o projeto do jogo, o C gerado, o framework e o disco).
# Gera build/linux-<nome>/<nome>.tar.gz (x86_64 nativo, disco dentro): só da instância do dono, nunca publicar.
# RC_LINUX_WORK: outro disco para objetos e staging (o C gerado continua no projeto do jogo).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd -P)"
NAME="${1:?uso: port-linux.sh <nome> <disco>}"
WORK="$ROOT/games"
OUT="$ROOT/build/linux-$NAME"
ENVF="$WORK/$NAME.android-env"   # o port.sh grava o caminho do projeto, do framework e do disco aqui
[ -f "$ENVF" ] || { echo "erro: rode scripts/port.sh $NAME antes (falta $ENVF)" >&2; exit 1; }
# shellcheck disable=SC1090
source "$ENVF"
AW="${RC_LINUX_WORK:-$WORK}"

echo "== [1/2] compilando para x86_64"
B="$AW/build-linux-$NAME"
rm -rf "$B"
cmake -S "$GAME" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DPSX_RECOMP_UI=OFF -DPSX_NETPLAY=OFF -DPSX_REWIND=OFF -DPSX_ENABLE_VULKAN=OFF \
    $( [ "$GENERIC" = 1 ] && echo -DPSX_NATIVE_CPU_SPANS=OFF ) \
    > "$WORK/$NAME-linux-configure.log" 2>&1 || { tail -5 "$WORK/$NAME-linux-configure.log" >&2; exit 1; }
cmake --build "$B" --target psx-runtime -- -j"${JOBS:-$(nproc)}" > "$WORK/$NAME-linux-build.log" 2>&1 \
  || { grep -m5 -E "error" "$WORK/$NAME-linux-build.log" >&2; exit 1; }

echo "== [2/2] pacote"
G="$OUT/$NAME"
rm -rf "$OUT"; mkdir -p "$G/disc" "$G/lib"
# o alvo psx-runtime sai com o nome do projeto do jogo (OUTPUT_NAME)
EXE="$(find "$B" -maxdepth 1 -type f -executable -name "$(basename "$GAME")" | head -1)"
[ -n "$EXE" ] || EXE="$(find "$B" -maxdepth 1 -type f -executable -size +1M | head -1)"
strip -o "$G/psx-runtime" "$EXE"
# SDL3 e libcrypto vão junto: a distro pode não ter o SDL3, e o Arch já passou pro OpenSSL 4
ldd "$EXE" | awk '/libSDL3|libcrypto/ {print $3}' | xargs -r cp -L -t "$G/lib/"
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
printf '#!/bin/sh\ncd "$(dirname "$0")" && LD_LIBRARY_PATH="$PWD/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" exec ./psx-runtime --game game.toml --disc disc/game.cue --no-launcher "$@"\n' > "$G/$NAME"
chmod +x "$G/$NAME"
tar -C "$OUT" -czf "$OUT/$NAME.tar.gz" "$NAME"
rm -rf "$B" "$G"
echo "   $OUT/$NAME.tar.gz ($(du -h "$OUT/$NAME.tar.gz" | cut -f1))"
