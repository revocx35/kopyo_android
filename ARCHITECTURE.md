# Architecture

```
 screens (Compose) ──► AppGraph ──► KopyoClient ──► Kopyo server (HTTPS, session cookie + CSRF token)
 PlayerActivity ─────►    │  └────► graph.http: pins, session, authentik; also pictures, HLS and downloads
 DownloadWorker ─────►    └───────► Downloads: index.json + one folder per download
```

## Decisions
- **Home controls.** The logo, wide-screen ADM activity, admin button and account each have their own translucent background over the scrolling shelves. Narrow screens keep ADM in its own reserved space.
- **ADM updates.** The resumed activity polls `/api/adm/activity` every six seconds while signed in. AdmNotices keeps a single line in the home header on wide screens, a reserved row above everything else, or the player controls, rotates multiple jobs and shows new outcomes for one poll across both activities and resets when the server or account changes. A missing endpoint on older servers is silent.

- **Native titles and artwork.** The server applies the admin’s country choices to titles. Optional `art_variant` separates localized posters and logos in the image cache. Older servers omit it.
- **The browser's session.** The app signs in like the web page: `__Host-kopyo` cookie and `X-CSRF-Token`. The server needed no second kind of sign-in. `SessionJar` keeps that one cookie for that one server.
- **The server converts, the phone only fetches.** Converting on a phone is slow and would need the big file first. `POST /api/offline` starts a job, the phone asks how far it is, fetches the finished file with ranges and deletes the job. The server keeps copies for three days at most and converts after live viewers.
- **Downloads are plain Kotlin** (`core/Downloads.kt`): states Waiting, Converting, Fetching, Done, Paused, Failed, saved in `index.json` (written to a new file, then renamed, on a thread of its own). A finished download also has an `item.json`, so a damaged list costs no films. `DownloadWorker` only decides when it may run: WorkManager with a network condition, as a foreground service while Android allows it.
- **Each download is complete by itself**: video, poster, still, subtitles, intro and credits marks. Nothing of the server is needed to play it. Subtitles fetched later in the player join it, and subtitle delays are kept with it; those changed without a connection are told to the server later.
- **Everything on the phone has an owner**: server id + user id (`/api/session`), not the address or the name, which can change. Only the owner's downloads are shown and played. What another account left can be removed on the Downloads screen, signing out removes one's own.
- **Jobs that are over** wait in `drops` until the server heard it.
- **Places** (`saw`): every place carries the server's time of that moment, so an old place from a phone that was offline never beats a newer one from the television. The clock is read from the server's answers. Places wait on disk until the server took them.
- **A local copy wins** over streaming, in every button that plays.
- **Subtitle appearance** stays in phone preferences. Both streams and downloads draw plain text with the same Caption composable, including in the small window. Reset keeps language and timing.
- **Dubs**: the player's Sound menu mirrors Subtitles, showing embedded tracks alongside server-synced sidecar dubs (`AudioTrack.source`) and letting online viewers request a dub via ADM (`POST /api/titles/{key}/dubs`, polled on `/api/media/{id}/dubs`).
- **Streaming**: ExoPlayer on the server's HLS stream or the file itself. Small jumps stay inside what is loaded, others ask the server for a new stream. The rules are the same as in the web page's `player.js`.
- **Without the server** the app stays signed in with what it knows and opens on Downloads. With a lost session it asks to sign in, but downloads can still be watched.
- **Sizes, not devices**: from 600 dp the tabs are at the side, from 720 dp a title has two halves, split on the bend when there is one. Half open on a table, the player puts the picture above the bend and the controls below. On a phone the player is always on its side, on a large screen it turns freely. `androidx.window` tells where the bend is.
- **Administration** is native for admin accounts (`AdminScreen`, `AdminDialogs`, `AgentsScreen`): downloads (with Give to ADM, Take back from ADM, and request/ADM job details), playing now, library folders and unmatched title matching, people, connections (Radarr, Sonarr, qBittorrent, Jellyfin user links, ADM machines and telerouter), ADM handoff, native titles and artwork, subtitles, playback, and server session settings. Two panes on wide screens, single column on phones. Password changes and two-step sign-in stay on the web page.

## Threat model
| Threat | Answer |
|---|---|
| Someone on the network reads or changes traffic | HTTPS only (cleartext is off in the manifest and refused in the address field). System CAs only. Another certificate must be trusted by its SHA-256 fingerprint, and then only that certificate counts, only for that host. That holds against public certificates too: any change stops everything and is shown, and trusting the new one ends the trust in the old. |
| A server sends the app elsewhere | Redirects are not followed. The cookie and the authentik token are kept with the address they belong to and go nowhere else, also in the middle of a change of servers. |
| Another app catches the authentik redirect | Authorization code with PKCE and a random state. |
| Someone reads the phone's storage | Session cookie and authentik tokens are encrypted with a Keystore key that can't leave the phone. Backups and device transfer are off. Videos are not encrypted, they are in the app's private folder. |
| Someone else signs in on the phone | Signing out ends the session on the server and deletes downloads, places and pictures. |
| A wrong or replaced file | Every part must be exactly the bytes that were asked for, with the right total. Otherwise the download starts again. |
| Odd names from the server | Folder names come from random ids made here, subtitle names are reduced to letters and digits. All text is shown as text. |
| Password guessing | The server limits it. The app never stores the password. |

A rooted or unlocked phone in someone else's hands is out of scope.

## Limits
- Download sizes of smaller copies are estimates until the server has made them.
- Android may stop a long background download. It goes on by itself later.
- A smaller copy has one sound track. Picture subtitles (PGS) can't be kept, text ones can.
