# Kopyo for Android

The native Android app for [Kopyo](https://github.com/revocx35/kopyo), the streaming server you run yourself. Kotlin and Jetpack Compose, no web view.

- **Watch**: Home, Movies, Shows and Discover, with subtitles (download them in the player, size, delay per episode, season or show), sound tracks, quality, skip intro and credits, next episode, and a small window over other apps.
- **Download**: a film, an episode or a season. Keep the original, or let your server make a smaller copy first: 1080p, 720p, 480p or 360p, and in H.265 when the server and the phone can. The sizes are shown before you choose.
- **Without a connection**: downloads play with their subtitles, artwork and intro marks. Where you stopped is sent to the server later.
- **Ask for titles**: add movies and seasons to the library and see how far they are.

Settings, people and connections stay on Kopyo's web page.

## Install

You need Android 8 or newer and a Kopyo server with the downloads API (December 2026 or newer). Install the APK from Releases, open the app and enter the address you use in the browser. If Kopyo made its certificate itself, the app shows its fingerprint and asks once.

Is your Kopyo behind authentik? See [docs/authentik.md](docs/authentik.md).

## How downloads work

1. You choose a size. The server converts one file at a time, after people who are watching.
2. The phone fetches the file, on Wi-Fi only unless you change that. It goes on where it was after a break.
3. The server deletes its copy when the phone has it. The admin sets how much room these copies may use (Admin → Playback on the web page).

Downloads are kept in the app's private storage. Signing out or removing the app deletes them.

## Build

```bash
./gradlew :app:assembleDebug        # needs JDK 21 and the Android SDK (API 37)
```

[AGENTS.md](AGENTS.md) has the tests and conventions, [ARCHITECTURE.md](ARCHITECTURE.md) how it works and the threat model.

MIT licensed. The Outfit font is under the SIL Open Font License (`licenses/`).
