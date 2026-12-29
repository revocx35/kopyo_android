#!/usr/bin/env python3
"""Uses a *release* APK on the emulator like a person would, against the real Kopyo of scripts/dev-kopyo.sh.

Signs in (Android's local network question, the certificate with its fingerprint), streams, jumps, downloads a film at a
lower resolution, turns the network off and plays the copy, turns it on again and checks that the server learned the
place, removes the download and signs out. Fails on a crash.

    eval "$(scripts/dev-kopyo.sh up)"; scripts/emulator.sh start; python3 scripts/e2e.py [app-release.apk]
--signed-in: use the app as it is there, for trying again. Screenshots: build/e2e/. Never build with Gradle while the emulator runs (AGENTS.md).
"""
import hashlib
import http.cookiejar
import json
import os
import re
import ssl
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET

PKG = "io.github.revocx35.kopyo"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
ADB = os.path.join(os.environ.get("ANDROID_HOME", "/opt/android-sdk"), "platform-tools", "adb")
URL = os.environ["KOPYO_IT_URL"]
USER, PASSWORD, CA = (os.environ[k] for k in ("KOPYO_IT_USER", "KOPYO_IT_PASSWORD", "KOPYO_IT_CA"))
APP_URL = URL.replace("127.0.0.1", "10.0.2.2").removeprefix("https://")
OUT = os.path.join(ROOT, "build", "e2e")
began = time.time()


def adb(*a, check=True):
    r = subprocess.run([ADB, *a], capture_output=True, text=True)
    if check and r.returncode:
        raise RuntimeError(f"adb {' '.join(a)}: {r.stderr}")
    return r.stdout


def shell(*a):
    return adb("shell", *a, check=False)


def step(t):
    print(f"[{time.time() - began:4.0f}s] {t}", flush=True)


def shot(name):
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        png = subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, check=True).stdout
        f.write(png[png.index(b"\x89PNG"):])              # with two screens a warning comes first


def alive():
    log = adb("logcat", "-b", "crash", "-d", check=False)
    if PKG in log:
        print(log[-5000:])
        raise AssertionError("the app crashed")


def nodes():
    out = adb("exec-out", "uiautomator", "dump", "/dev/tty", check=False)
    a, b = out.find("<?xml"), out.rfind("</hierarchy>")
    return list(ET.fromstring(out[a:b + 12]).iter("node")) if a >= 0 and b > 0 else []


def label(n):
    return (n.get("text") or "") + "|" + (n.get("content-desc") or "")


def look(pattern, all_nodes=None):
    return next((n for n in (all_nodes or nodes()) if any(re.fullmatch(pattern, n.get(k) or "") for k in ("text", "content-desc"))), None)


def find(pattern, timeout=20):
    end = time.time() + timeout
    while True:
        alive()
        all_nodes = nodes()
        n = look(pattern, all_nodes)
        if n is not None:
            return n
        # right after booting, Android's own parts are slow: not the app's fault
        if (slow := look("(?!Kopyo).* isn't responding", all_nodes)) is not None and (n := look("Wait", all_nodes)) is not None:
            print("   ", slow.get("text"))
            shell("input", "tap", *map(str, middle(n)))
        if time.time() > end:
            shot("FAILED")
            raise AssertionError(f"not on screen: {pattern}\nthere is: {[label(x) for x in all_nodes if label(x) != '|']}")
        time.sleep(0.5)


def size():
    """The screen as it is held now."""
    a, b, c, d = map(int, re.findall(r"\d+", nodes()[0].get("bounds")))
    return c - a, d - b


def middle(n):
    a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
    return (a + c) // 2, (b + d) // 2


def tap(pattern, **kw):
    x, y = middle(find(pattern, **kw))
    shell("input", "tap", str(x), str(y))
    time.sleep(0.6)


def tap_last(text):
    """The button in front, when the page behind has one of that name too."""
    find(text)
    for _ in range(10):
        if found := [n for n in nodes() if n.get("text") == text]:
            return shell("input", "tap", *map(str, middle(found[-1])))
        time.sleep(0.5)
    raise AssertionError(f"lost {text}")


def scroll_to(pattern, times=6):
    for _ in range(times):
        if look(pattern) is not None:
            return
        shell("input", "swipe", "540", "1700", "540", "900", "300")
        time.sleep(0.6)
    find(pattern, timeout=3)


def fill(index, value):
    fields = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
    x, y = middle(fields[index])
    shell("input", "tap", str(x), str(y))
    time.sleep(0.7)
    shell("input", "keyevent", "KEYCODE_MOVE_END", *["KEYCODE_DEL"] * 40)
    shell("input", "text", "'" + value.replace(" ", "%s") + "'")
    time.sleep(0.6)


def media(key):
    shell("input", "keyevent", f"KEYCODE_MEDIA_{key}")
    time.sleep(0.5)


def session():
    """(playing, place in seconds) as Android's media controls see it."""
    m = re.search(r"kopyo-player " + PKG + r".*?state=PlaybackState \{state=(\w+)\(\d+\), position=(\d+)", shell("dumpsys", "media_session"), re.S)
    return (m.group(1) == "PLAYING", int(m.group(2)) / 1000) if m else (False, -1.0)


def clock():
    """The place in the film. Pausing makes Android write down the exact one."""
    media("PAUSE")
    at = session()[1]
    media("PLAY")
    return at


def plays(at_least=2.0, timeout=40):
    end = time.time() + timeout
    while not session()[0]:
        alive()
        if time.time() > end:
            shot("FAILED")
            raise AssertionError("it does not start")
        time.sleep(0.5)
    first = clock()
    while time.time() < end:
        time.sleep(2)
        if (now := clock()) >= first + at_least:
            return now
    shot("FAILED")
    raise AssertionError(f"the picture stands still at {first} s")


def controls():
    """Pause and show the controls: a screen that never rests can't be read."""
    media("PAUSE")
    for _ in range(4):
        if look("Subtitles") is not None:
            return
        shell("input", "tap", "900", "250")
        time.sleep(0.7)


class Api:
    def __init__(self):
        self.o = urllib.request.build_opener(urllib.request.HTTPSHandler(context=ssl.create_default_context(cafile=CA)),
                                             urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.csrf = ""
        self("/api/login", {"username": USER, "password": PASSWORD})
        self.csrf = self("/api/session")["csrf"]

    def __call__(self, path, body=None):
        r = urllib.request.Request(URL + path, json.dumps(body).encode() if body is not None else None, {"Content-Type": "application/json", "X-CSRF-Token": self.csrf})
        with self.o.open(r, timeout=20) as f:
            return json.load(f)


def fingerprint():
    host, port = URL.removeprefix("https://").split(":")
    der = ssl.PEM_cert_to_DER_cert(ssl.get_server_certificate((host, int(port))))
    return ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest())


def sign_in(apk):
    adb("uninstall", PKG, check=False)
    adb("install", "-r", apk)
    step("installed")
    shell("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    find("Where is your Kopyo\\?", timeout=40)
    fill(0, APP_URL)
    tap("Continue")
    end = time.time() + 60
    while look("Is this your Kopyo\\?") is None and time.time() < end:
        if (n := look("Allow")) is not None:
            shell("input", "tap", *map(str, middle(n)))
        time.sleep(0.5)
    assert find("([0-9A-F]{2}:){31}[0-9A-F]{2}").get("text") == fingerprint(), "the app shows another fingerprint"
    shot("01-certificate")
    tap("Trust it")
    find("Welcome back")
    fill(0, USER)
    fill(1, PASSWORD)
    shell("input", "keyevent", "KEYCODE_ENTER")
    find("Home", timeout=30)
    time.sleep(4)
    shot("02-home")
    step("signed in")


def main(apk):
    os.makedirs(OUT, exist_ok=True)
    api = Api()
    film = next(t for t in api("/api/library")["titles"] if t["title"].startswith("Big Buck"))
    api("/api/watched", {"key": film["key"], "watched": False})
    shell("svc", "wifi", "enable"), shell("svc", "data", "enable")
    shell("settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
    # Android's own parts are slow after booting, and their dialogs swallow what is typed. A hanging app still fails here.
    shell("settings", "put", "global", "hide_error_dialogs", "1")
    adb("logcat", "-b", "crash", "-c", check=False)
    if "--signed-in" not in sys.argv:
        sign_in(apk)
    shell("am", "force-stop", PKG)
    shell("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    tap("Your account")                           # the emulator is on mobile data
    find("Only on Wi-Fi.*")
    if any(n.get("checkable") == "true" and n.get("checked") == "true" for n in nodes()):
        tap("Only on Wi-Fi.*")
    if "--subtitles" in sys.argv:
        return subtitles(api)
    if "--downloads" in sys.argv:
        return downloads(api, film)
    tap("Movies")
    tap("Big Buck Bunny.*")
    find("Download")
    time.sleep(3)
    shot("03-title")
    tap("Play|Continue")
    first = plays()
    shot("04-stream")
    step("streams")
    controls()
    shot("04-controls")
    x, y = middle(find("Forward 10 seconds"))
    for _ in range(6):
        shell("input", "tap", str(x), str(y))
    time.sleep(1)
    media("PLAY")
    at = plays()
    assert at >= min(first + 55, 165), f"six jumps went from {first} s to {at} s"
    step(f"jumped to {at} s")
    controls()
    tap("Quality")
    find("Best")
    shot("05-quality")
    tap("360p")
    media("PLAY")
    assert plays() >= at, "another quality lost the place"
    step("other quality, same place")
    shell("input", "keyevent", "KEYCODE_BACK")

    subtitles(api)
    downloads(api, film)


def subtitles(api):
    """A delay for the whole show, and the download of another language, from inside the player."""
    show = next(t for t in api("/api/library")["titles"] if t["kind"] == "show")
    ids = [e["media_id"] for e in api(f"/api/titles/{show['key']}")["episodes"] if e.get("media_id")]
    tap("Shows")
    tap(show["title"] + ".*")
    time.sleep(2)
    tap("(Play|Continue).*")
    plays()
    controls()
    tap("Subtitles")
    tap("English")
    before = api(f"/api/media/{ids[-1]}")["delays"].get("en", {}).get("seconds", 0)
    tap("Show subtitles 0.5 seconds later")
    tap("Show subtitles 0.1 seconds later")
    shot("05-subtitles")
    menu("The whole show")
    end = time.time() + 10
    while (d := api(f"/api/media/{ids[-1]}")["delays"].get("en", {})).get("scope") != "show" and time.time() < end:
        time.sleep(0.5)
    assert d == {"seconds": round(before + 0.6, 1), "scope": "show"}, f"the last episode has {d}"
    step("a delay for the whole show")
    menu("Bold")
    menu("Italic")
    menu("Outline")
    menu("Shadow")
    menu("Reset appearance")
    step("changed and reset subtitle appearance")
    menu("Get for the whole show")
    end = time.time() + 15
    while not any(x["total"] == len(ids) and x["lang"] != "en" for x in api(f"/api/titles/{show['key']}/subtitles")["languages"]) and time.time() < end:
        shot("05-fetch")
        time.sleep(0.5)
    step("asked for subtitles")
    shell("input", "keyevent", "KEYCODE_BACK")
    shell("input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    tap("Back") if look("Back") is not None else None


def menu(text):
    """Something in the player's menu at the right, which scrolls."""
    w, h = size()
    for _ in range(6):
        if (n := look(text)) is not None and middle(n)[1] < h - 60:
            return shell("input", "tap", *map(str, middle(n)))
        shell("input", "swipe", str(int(w * 0.86)), str(int(h * 0.75)), str(int(w * 0.86)), str(int(h * 0.35)), "300")
        time.sleep(0.6)
    raise AssertionError(f"not in the menu: {text}")


def downloads(api, film):
    if look("Download") is None:
        tap("Movies")
        tap("Big Buck Bunny.*")
    if look("Download") is None and look("Waiting.*|Converting.*|Downloading.*|On this phone") is not None:
        return offline(api, film)                 # asked for in a run before this one
    tap("Download", timeout=20)
    find("480p", timeout=30)
    time.sleep(1)
    shot("06-sizes")
    tap("480p")
    tap_last("Download")
    step("asked for 480p")
    n = find("Allow|Converting.*|Downloading.*|Waiting.*|On this phone")
    if n.get("text") == "Allow":
        shell("input", "tap", *map(str, middle(n)))
        find("Converting.*|Downloading.*|Waiting.*|On this phone")
    shot("07-converting")
    offline(api, film)


def offline(api, film):
    find("On this phone", timeout=240)
    step("on the phone")
    tap("Back")
    tap("Downloads")
    find(".*480p.*")
    shot("08-downloads")

    shell("svc", "wifi", "disable"), shell("svc", "data", "disable")
    time.sleep(3)
    shell("am", "force-stop", PKG)
    shell("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    tap("Downloads", timeout=40)
    tap("Big Buck Bunny.*")
    before = plays(timeout=40)
    shot("09-offline")
    step(f"plays without a network, from {before} s")
    controls()
    x, y = middle(find("Forward 10 seconds"))
    for _ in range(3):
        shell("input", "tap", str(x), str(y))
    time.sleep(1)
    media("PLAY")
    here = plays()
    shell("input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)
    find("Downloads")
    shell("svc", "wifi", "enable"), shell("svc", "data", "enable")
    time.sleep(6)
    shell("am", "force-stop", PKG)
    shell("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    end = time.time() + 40
    while (there := api(f"/api/titles/{film['key']}").get("position", 0)) < here - 3 and time.time() < end:
        time.sleep(1)
    assert there >= here - 3, f"the server knows {there} s, the phone was at {here} s"
    step(f"the server learned the place ({there:.0f} s)")

    tap("Your account", timeout=30)
    shot("10-account")
    tap("Sign out")
    find("Sign out\\?")
    tap_last("Sign out")
    find("Where is your Kopyo\\?", timeout=20)
    assert look("Watch what is on this phone") is None, "the download survived the sign-out"
    alive()
    step("signed out, download gone. All good.")


if __name__ == "__main__":
    files = [a for a in sys.argv[1:] if not a.startswith("-")]
    main(files[0] if files else os.path.join(ROOT, "app/build/outputs/apk/release/app-release.apk"))
