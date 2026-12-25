#!/usr/bin/env bash
# Headless Android emulator for testing release (R8) builds. Needs /dev/kvm in the container.
#   scripts/emulator.sh setup   -> install emulator + API 37 image, create the AVD ($AVD, default npm_test; AVD=npm_test reuses another app's) (once)
#   scripts/emulator.sh start   -> boot headless and wait until Android is ready
#   scripts/emulator.sh stop    -> shut it down
# From inside the emulator, the container's localhost is 10.0.2.2 (the test Kopyo: https://10.0.2.2:18560).
set -euo pipefail

SDK="${ANDROID_HOME:-/opt/android-sdk}"
IMAGE="system-images;android-37.0;google_apis;x86_64"
AVD="${AVD:-npm_test}"
ADB="$SDK/platform-tools/adb"
LOG="${TMPDIR:-/tmp}/kopyo-emulator.log"

running() { ps -eo comm= | grep -q '^qemu-system-x86'; }

case "${1:-start}" in
  setup)
    yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" emulator "$IMAGE" >/dev/null
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -k "$IMAGE" -d pixel_6 --force >/dev/null
    cfg="$HOME/.android/avd/$AVD.avd/config.ini"
    sed -i '/^hw.ramSize=/d; /^hw.cpu.ncore=/d; /^disk.dataPartition.size=/d' "$cfg"
    printf 'hw.ramSize=3072\nhw.cpu.ncore=2\ndisk.dataPartition.size=3G\n' >> "$cfg"
    echo "AVD $AVD ready"
    ;;
  start)
    [ -r /dev/kvm ] || { echo "/dev/kvm missing: pass it into the container first" >&2; exit 1; }
    if ! running; then
      # An emulator next to a Gradle build once used up all memory here and froze the machine.
      if pgrep -f GradleDaemon >/dev/null; then echo "a Gradle daemon is running: ./gradlew --stop first, and do not build while the emulator is up" >&2; exit 1; fi
      [ "$(awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo)" -ge 7000 ] || { echo "less than 7 GB of memory available, not starting" >&2; exit 1; }
      nohup "$SDK/emulator/emulator" -avd "$AVD" -no-window -no-audio -no-boot-anim -no-snapshot \
        -gpu swiftshader_indirect >"$LOG" 2>&1 &
    fi
    "$ADB" wait-for-device
    for _ in $(seq 1 120); do
      [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { echo "emulator ready ($("$ADB" shell getprop ro.build.version.release | tr -d '\r'))"; exit 0; }
      sleep 3
    done
    echo "emulator did not finish booting; see $LOG" >&2
    exit 1
    ;;
  stop)
    "$ADB" emu kill >/dev/null 2>&1 || true
    echo stopped
    ;;
  *)
    echo "usage: $0 [setup|start|stop]" >&2
    exit 2
    ;;
esac
