# Architecture

```
 screens (Compose) ──► AppGraph ──► KopyoClient ──► Kopyo server (HTTPS, session cookie + CSRF token)
 PlayerActivity ─────►    │  └────► graph.http: pins, session, authentik; also pictures, HLS and downloads
 DownloadWorker ─────►    └───────► Downloads: shelf.json + one folder per download
```

## Decisions
- **The browser's session.** The app signs in like the web page: `__Host-kopyo` cookie and `X-CSRF-Token`. The server needed no second kind of sign-in. `SessionJar` keeps that one cookie for that one server.
- **The server converts, the phone only fetches.** Converting on a phone is slow and would need the big file first. `POST /api/offline` starts a job, the phone asks how far it is, fetches the finished file with ranges and deletes the job. The server keeps copies for three days at most and converts after live viewers.
- **Downloads are plain Kotlin** (`core/Downloads.kt`): states Waiting, Converting, Fetching, Done, Paused, Failed, saved in `shelf.json` (written to a new file, then renamed). `DownloadWorker` only decides when it may run: WorkManager with a network condition, as a foreground service while Android allows it.
- **Each download is complete by itself**: video, poster, still, subtitles, intro and credits marks. Nothing of the server is needed to play it.
- **Places** (`saw`): every place carries the server's time of that moment, so an old place from a phone that was offline never beats a newer one from the television. Places wait on disk until the server took them.
- **A local copy wins** over streaming, in every button that plays.
- **Streaming**: ExoPlayer on the server's HLS stream or the file itself. Small jumps stay inside what is loaded, others ask the server for a new stream. The rules are the same as in the web page's `player.js`.
- **Without the server** the app stays signed in with what it knows and opens on Downloads. With a lost session it asks to sign in, but downloads can still be watched.
- Administration stays on the web page.

## Threat model
| Threat | Answer |
|---|---|
| Someone on the network reads or changes traffic | HTTPS only (cleartext is off in the manifest and refused in the address field). System CAs only. Another certificate must be trusted by its SHA-256 fingerprint, and then only that certificate counts, only for that host. A changed certificate stops everything and is shown. |
| A server sends the app elsewhere | Redirects are not followed. The cookie, the CSRF token and the authentik token go to the chosen server only. |
| Another app catches the authentik redirect | Authorization code with PKCE and a random state. |
| Someone reads the phone's storage | Session cookie and authentik tokens are encrypted with a Keystore key that can't leave the phone. Backups and device transfer are off. Videos are not encrypted, they are in the app's private folder. |
| Someone else signs in on the phone | Signing out ends the session on the server and deletes downloads, places and pictures. |
| Odd names from the server | Folder names come from random ids made here, subtitle names are reduced to letters and digits. All text is shown as text. |
| Password guessing | The server limits it. The app never stores the password. |

A rooted or unlocked phone in someone else's hands is out of scope.

## Limits
- Download sizes of smaller copies are estimates until the server has made them.
- Android may stop a long background download. It goes on by itself later.
- A smaller copy has one sound track. Picture subtitles (PGS) can't be kept, text ones can.
