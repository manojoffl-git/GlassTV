# GlassTV: build plan

## Rules for the agent
- Read `research.md` first. Treat items marked UNVERIFIED as things to test, not facts.
- Work one phase at a time. List files before editing. Build, fix errors, commit.
- Stop after each phase and give the user device test steps. Do not start the next phase until it passes.
- No features outside this plan. No copied brand screens or artwork.
- Video sources: only the user's own public domain catalog and local files.

## What it is
One Android app (Kotlin) on a realme P1 Pro 5G. It draws a TV interface off-screen and streams it
to a Chromecast 2nd gen. The phone screen shows only the remote.

## Setup
- The P1 Pro is the hotspot. The Chromecast joins it. A second phone may also join.
- The app must work ON the hotspot phone.

## Modules
| Module | Job |
| --- | --- |
| `cast/` | Find device, CASTV2 control, Cast Streaming offer/answer, RTP/RTCP |
| `media/` | Virtual display, H.264 encoder, audio capture and encoding |
| `tvui/` | Compose screens shown in a `Presentation` |
| `remote/` | Phone screen |
| `data/` | catalog.json, TMDB, settings, watch history |

One shared state holder drives `tvui/`. `remote/` sends it actions: Up, Down, Left, Right, Select,
Back, Home, Unlock, Text, PlayPause, Seek, Volume.

## Connection
1. Try mDNS (`_googlecast._tcp`).
2. If nothing is found, scan the hotspot subnet for TCP port 8009 and list what answers.
3. Allow manual IP entry. Remember the last working IP.
4. Reconnect automatically after a drop.

## Video
- Fixed 1920x1080 at 30 fps. Never lower resolution.
- Virtual display renders straight into the MediaCodec input surface. No bitmap copies.
- Low latency, no B-frames, adaptive bitrate starting near 8 Mbps.
- Drop late frames. Send keyframes on request. Repeat the last frame when the UI is idle.
- If hot, reduce effects and bitrate, not resolution.
- Debug panel: fps, bitrate, dropped frames, round-trip time, thermal status.

## Design
Liquid glass: blurred wallpaper inside rounded panels, thin bright edge, soft highlight.
Spring animations on position, scale and opacity. Focused item grows and glows.

### Phone remote
- Big **Cast** button on first open.
- When locked: one button, **Unlock**.
- Unlocked: swipe pad, Back, Home, volume, keyboard, and a music pill when audio plays.

### Lock screen
- Large glass clock with depth effect (subject of wallpaper drawn over the clock).
- Date, now playing card with progress and controls.
- Widgets on a grid, added and arranged from the phone: weather, sunrise/sunset, phone battery, date.
- Unlock: lock layer swipes up with a spring; home tiles fly in from the edges, 30 ms stagger.

### Home
- Top glass pill: Home, Music, YouTube, Cast, Settings.
- Large poster and title of the focused item.
- Rows: Continue watching (own library), Recently opened, My list, all with posters.
- Dock: Netflix, Prime, Hotstar, **Movies**.

### Netflix, Prime and Hotstar sections
- GlassTV's own design: banner, poster rows, details, trailer, Search, My list.
- Data from TMDB filtered by watch provider, region IN. Show TMDB and JustWatch credit.
- Play opens the official app on the phone (package names: verify on device).
- If the phone is the hotspot, tell the user to cast that title from the second phone.

### Movies (public domain library)
- Banner, category rows, search, details, full-screen player with seek, resume, subtitles.
- `catalog.json`: `[{"id","title","thumbnail","video","category","description","year","source"}]`
- Until the site is connected, use a sample catalog with three local test clips.
- Media3 ExoPlayer. H.264/AAC MP4. Download for offline play (website videos use mobile data).

### Music
- Blurred album art background. Cover carousel with the current track large in the centre.
- Bottom glass bar: previous, play/pause, next, mini track card with progress, lyrics, queue, volume.
- First version plays local and public domain audio. BitChord integration is a later option (GPL-3.0).

### YouTube
Open the YouTube app on the phone and switch the stream to screen mirroring.

### Cast (mirroring)
MediaProjection as the video source, same encoder and stream. Ask permission each session.

### Settings
Wallpaper, accent colour, glass strength, animation speed, widgets, lock timeout,
Low effects mode, Chromecast IP, website catalog URL.

## Phases
| Phase | Build | Pass when |
| --- | --- | --- |
| 0 | Find or enter IP, connect to port 8009, read device status | Works while the phone is the hotspot |
| 1 | Stream a moving test screen with timer at 1080p30 | 20 min, no major stutter; delay noted |
| 2 | Send app audio (test tone) | Sound in sync on TV |
| 3 | Phone remote and focus movement | Feels responsive |
| 4 | Glass components, Home | Smooth at 1080p |
| 5 | Lock screen, unlock, clock, widgets | Fluid unlock |
| 6 | Movies library and player | Resume works |
| 7 | TMDB sections and app launching | Posters load, apps open |
| 8 | Music screen | Plays with controls |
| 9 | Screen mirroring, settings, optimisation | Measured on device |

If phase 0 or 1 fails, stop and report logs.
