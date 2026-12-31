# Kopyo for Android: notes for agents

Native client (Kotlin, Compose) for the Kopyo server, which is its own repo (`kopyo`, expected next to this one as `../kopyo`). Read [ARCHITECTURE.md](ARCHITECTURE.md) before changing how parts work together.

## Layout
- `core/`: plain Kotlin, no Android. `KopyoClient.kt` (API, session), `Models.kt` (answers), `Downloads.kt` (the whole download logic and its shelf on disk), `ServerAddress.kt`, `Authentik.kt`, `Text.kt` (words and subtitle timing).
- `app/src/main/java/.../data/`: `AppGraph.kt` (everything the app shares), `DownloadWorker.kt`, `ServerTrust.kt` (certificate pins), `KeystoreBox.kt`, `AuthentikSignIn.kt`, `Caps.kt` (what this phone can decode), `Prefs.kt`.
- `ui/`: `Root.kt` (tabs, trouble line), one file per screen (`AdminScreen.kt`, `AdminDialogs.kt`, `AgentsScreen.kt` for Admin and ADM settings), `Fold.kt` (folding phones: `fold()`, `wide()`, `TwoPanes`), `Components.kt`, `Theme.kt` (colours, type, icons).
- `player/`: `PlayerModel.kt` (clock, seeking, retries, subtitles), `PlayerScreen.kt`, `PlayerActivity.kt` (small window).
- `scripts/`: `dev-kopyo.sh` (a real server with made-up videos), `emulator.sh`, `e2e.py`, `fold.py` (the same idea on a folding phone), `release.sh`.

## Commands
```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug      # 40 tests
./gradlew :app:assembleRelease                                  # signed when keystore.properties exists
./gradlew --stop                                                # always before the emulator
eval "$(scripts/dev-kopyo.sh up)"; scripts/emulator.sh start; python3 scripts/e2e.py; scripts/emulator.sh stop; scripts/dev-kopyo.sh down
```
On the dev host every heavy command runs as `flock /run/lock/heavy-jobs heavy <command>`, one at a time.

## Conventions
- Lines up to about 160 characters, comments say why. Interface text is plain English, no jargon, no dashes between clauses.
- "Add to library" asks the server for a title, "Download" puts it on the phone. Never mix the two words.
- Logic that can be tested without Android belongs in `core`.
- A new API field gets a default value: old servers must not break the app.
- Subtitle appearance lives in Prefs.captions. Keep the Look menu in step with the web and TV players.
- Subtitle delays: `Downloads.delay` keeps them in every download they count for (`extras.json`) and in a list for the server, told in order by `flush`. The rules are the server's (kopyo/subs.py).
- Only `graph.http` talks to Kopyo (API, pictures, video, downloads). It alone knows the pins, the session and authentik.
- Update this file, ARCHITECTURE.md and the test count together with the change.

## Never do
- Run the emulator and Gradle at the same time. On 2026-12-25 that used up all memory and froze the dev host.
- Accept every certificate, allow cleartext, or put tokens in URLs or logs.
- Commit `keystore.properties` or a keystore. A release signed with another key can't update the app.
- Rename the application id or `KeystoreBox` aliases: people would be signed out.
- Follow redirects in `graph.http`: a redirect is how authentik shows itself.

## Gotchas
- Keep Home controls pinned with separate translucent backgrounds. Wrap the ADM line only on wide Home so other screens and playback keep their compact layout.
- rememberAdmActivity runs in both activities while resumed. Keep the history in AppGraph so entering playback keeps the status in the controls.
- Include Title.art_variant in poster and logo URLs and Compose keys so a country change replaces cached artwork.
- The player's clock is `offset + position`: the server starts a new stream at far seeks, and the stream looks "live" while it is still being made.
- `Downloads.change` never throws and saves on another thread. Files are the truth: `load()` copes with a list that is a moment old.
- 409 on `/seek`: a newer jump won on the server. Ask again, don't fail.
- Some phones' decoder chips give up (the emulator's too): `PlayerModel.softly` switches to Android's own decoders after the first failure.
- UI Automator can't read a screen that never rests, and right after booting the emulator shows "isn't responding" for its own parts. `e2e.py` handles both.
- The emulator is on mobile data, so downloads wait unless "Only on Wi-Fi" is off.
- Folding phones: a screen may change its size at any moment and keeps running (`configChanges`). Keep the `NavHost` and the player's `SurfaceView` at the same place in the code for every size, or they start anew.
- The folding emulator: `avdmanager create avd -n kopyo_fold -k "system-images;android-37.0;google_apis;x86_64" -d pixel_fold`, then in its `config.ini` `hw.ramSize=3072` and `disk.dataPartition.size=2G`. `AVD=kopyo_fold scripts/emulator.sh start; python3 scripts/fold.py`.
- A response is never closed on the main thread, Android ends the app for that (`Call.await`).
- Robolectric has no Android Keystore: `KeystoreBox` keeps nothing there, the session lives in memory.
- R8 shrinks but does not rename. Test releases with `e2e.py`, not only debug builds.
