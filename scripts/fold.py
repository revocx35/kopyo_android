#!/usr/bin/env python3
"""The app on an emulated folding phone: opened, half open on a table, and closed in the middle of a film.

Setup like e2e.py, with a folding device:  AVD=kopyo_fold scripts/emulator.sh start  (AGENTS.md says how to make one)
  scripts/fold.py [apk]        --signed-in: use the app as it is there
Pictures land in build/fold/. Look at them: this script only checks what can be measured.
"""
import re
import sys
import time

import e2e
from e2e import PKG, alive, clock, controls, find, look, media, middle, plays, shell, shot, step, tap

CLOSED, HALF, OPENED = "0", "1", "2"


def fold(state, turned=False):
    """turned: a quarter turn, so that the bend lies flat like that of a laptop."""
    shell("cmd", "device_state", "state", state)
    shell("wm", "user-rotation", "lock", "1" if turned else "0")
    time.sleep(4)
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    time.sleep(2)
    alive()


def left(pattern):
    return int(re.search(r"\d+", find(pattern).get("bounds")).group())


def main(apk):
    e2e.OUT = e2e.OUT.replace("e2e", "fold")
    e2e.os.makedirs(e2e.OUT, exist_ok=True)
    shell("settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
    e2e.adb("logcat", "-b", "crash", "-c", check=False)
    api = e2e.Api()
    film = next(t for t in api("/api/library")["titles"] if t["title"].startswith("Big Buck"))
    api("/api/watched", {"key": film["key"], "watched": False})      # it is short: going on from the last run would reach its end
    fold(OPENED)
    if "--signed-in" not in sys.argv:
        e2e.sign_in(apk)
    else:
        shell("am", "force-stop", PKG)
        shell("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    assert abs(left("Home") - left("Discover")) < 40, "opened, the tabs belong at the side, one below the other"
    tap("Shows")
    tap("Pioneer One.*")
    assert left("1\\. .*") > left("Play.*") + 300, "opened, the episodes belong beside the title"
    time.sleep(3)
    shot("show-opened")
    tap("Movies")
    tap("Big Buck Bunny.*")
    find("Play|Continue")
    time.sleep(3)
    shot("title-opened")
    tap("Play|Continue")
    plays()
    shot("player-opened")
    step("opened: tabs at the side, plays")

    fold(HALF, turned=True)
    media("PAUSE")
    n = find("Subtitles", timeout=15)
    shot("player-table")
    _, height = e2e.size()
    assert middle(n)[1] > height / 2, "on a table, the controls belong on the lower half"
    media("PLAY")
    at = plays()
    step("half open on a table: controls on the lower half, plays")

    fold(CLOSED)
    media("PLAY")
    assert clock() >= at, "closing the phone lost the place"
    plays()
    controls()
    shot("player-closed")
    step("closed in the middle of the film, same place")
    shell("input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)
    shell("wm", "user-rotation", "lock", "0")      # Android remembers a lock for every position of the fold
    time.sleep(3)
    if look("Back") is not None:
        tap("Back")
    shot("closed")
    assert abs(left("Movies") - left("Discover")) > 100, "closed, the tabs belong at the bottom"
    tap("Home")
    time.sleep(2)
    shot("home-closed")
    fold(OPENED)
    shot("home-opened-again")
    find("Movies")
    step("opened again. All good.")


if __name__ == "__main__":
    main(next((a for a in sys.argv[1:] if not a.startswith("--")), "app/build/outputs/apk/release/app-release.apk"))
