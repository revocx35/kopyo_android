#!/usr/bin/env bash
# A real Kopyo to test against, on this machine, with made-up videos under the names of open films (so posters load).
#   eval "$(scripts/dev-kopyo.sh up)"   -> starts it, waits until the library is there, prints the KOPYO_IT_* variables
#   scripts/dev-kopyo.sh down           -> stops it and removes its data (the videos stay in build/dev/media)
# KOPYO_SRC: a checkout of the server with a .venv (default: ../kopyo). From an emulator this machine is 10.0.2.2.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC="$(cd "${KOPYO_SRC:-../kopyo}" && pwd)"
DEV="$PWD/build/dev"; MEDIA="$DEV/media"; DATA="$DEV/data"; PORT="${KOPYO_PORT:-18560}"
USER_NAME=tester; PASSWORD="only for tests here"
api() { curl -fsS --cacert "$DATA/ca-only.pem" -b "$DEV/jar" -c "$DEV/jar" -H "X-CSRF-Token: ${CSRF:-}" "https://127.0.0.1:$PORT$1" "${@:2}"; }

down() {
  if [ -f "$DEV/pid" ]; then kill "$(cat "$DEV/pid")" 2>/dev/null || true; sleep 1; fi
  rm -rf "$DATA" "$DEV/pid" "$DEV/jar"
}

video() { # path seconds size bitrate
  [ -f "$1" ] && return
  mkdir -p "$(dirname "$1")"
  local s="$DEV/s.srt"; : > "$s"
  for i in $(seq 0 $(($2 / 4 - 1))); do printf '%d\n%s --> %s\nLine %d\n\n' $((i + 1)) "$(date -u -d "@$((i * 4))" +%H:%M:%S),500" "$(date -u -d "@$((i * 4 + 3))" +%H:%M:%S),500" $((i + 1)) >> "$s"; done
  ffmpeg -v error -y -f lavfi -i "testsrc2=s=$3:r=24:d=$2" -f lavfi -i "sine=330:d=$2" -f lavfi -i "sine=550:d=$2" -i "$s" -map 0 -map 1 -map 2 -map 3 \
    -vf "noise=alls=12:allf=t,drawtext=text='%{pts\:hms}':fontsize=h/6:x=(w-tw)/2:y=(h-th)/2:fontcolor=white:box=1:boxcolor=black" \
    -c:v libx264 -preset ultrafast -b:v "$4" -maxrate "$4" -bufsize "$4" -g 96 -pix_fmt yuv420p -c:a aac -b:a 128k -c:s srt \
    -metadata:s:a:0 language=eng -metadata:s:a:1 language=tur -metadata:s:s:0 language=eng "$1.part.mkv" >&2
  mv "$1.part.mkv" "$1"
}

up() {
  down
  if (exec 3<>"/dev/tcp/127.0.0.1/$PORT") 2>/dev/null; then echo "port $PORT is taken; choose another with KOPYO_PORT" >&2; exit 1; fi
  mkdir -p "$DATA"
  video "$MEDIA/movies/Big Buck Bunny (2008) [tt1254207]/Big Buck Bunny (2008).mkv" 180 1920x1080 9M
  video "$MEDIA/movies/Sintel (2010) [tt1727587]/Sintel (2010).mkv" 60 1280x720 5M
  video "$MEDIA/movies/Tears of Steel (2012) [tt2285752]/Tears of Steel (2012).mkv" 60 1280x720 5M
  for e in 1 2 3; do video "$MEDIA/tv/Pioneer One/Season 01/Pioneer One S01E0$e.mkv" 60 1280x720 5M; done
  find "$MEDIA" -name '*.mkv' -exec touch -d '1 hour ago' {} +
  (cd "$SRC" && KOPYO_DATA_DIR="$DATA" KOPYO_MEDIA_ROOTS="$MEDIA" KOPYO_HTTPS_PORT="$PORT" KOPYO_INTERNAL_PORT=$((PORT + 1)) KOPYO_BIND=127.0.0.1 KOPYO_TLS_NAMES=10.0.2.2 \
    exec setsid nohup "$SRC/.venv/bin/python" -m kopyo > "$DEV/log" 2>&1 & echo $! > "$DEV/pid")
  for _ in $(seq 60); do curl -ksf "https://127.0.0.1:$PORT/ca.pem" -o "$DATA/ca-only.pem" && break; sleep 0.5; done
  api /api/setup --json "{\"username\":\"$USER_NAME\",\"password\":\"$PASSWORD\"}" >/dev/null
  CSRF="$(api /api/session | python3 -c 'import json,sys; print(json.load(sys.stdin)["csrf"])')"
  api /api/admin/libraries -X PUT --json "{\"libraries\":[{\"kind\":\"movies\",\"path\":\"$MEDIA/movies\"},{\"kind\":\"shows\",\"path\":\"$MEDIA/tv\"}]}" >/dev/null
  api /api/admin/library/scan -X POST >/dev/null 2>&1 || true
  for _ in $(seq 30); do [ "$(api /api/library | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["titles"]))')" -ge 4 ] && break; sleep 1; done
  echo "export KOPYO_IT_URL=https://127.0.0.1:$PORT KOPYO_IT_USER=$USER_NAME KOPYO_IT_PASSWORD='$PASSWORD' KOPYO_IT_CA='$DATA/ca-only.pem'"
}

case "${1:-}" in up) up ;; down) down; echo stopped >&2 ;; *) echo "usage: $0 up|down" >&2; exit 2 ;; esac
