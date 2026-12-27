# GlassTV

GlassTV is a single-app Android TV experience written in Kotlin. It renders a liquid-glass TV interface off-screen via a private `VirtualDisplay` + `Presentation` and streams it directly to a **Chromecast 2nd gen** over Cast Streaming (`0F5096E8`), while the phone screen acts as the remote control.

## What Works Today
- **Hotspot-first Chromecast connection (Phase 0):** Connects directly to CASTV2 on TCP port `8009` over the phone's own hotspot with `Auto (match subnet)`, `Default route`, and `Bind hotspot iface` modes. Supports mDNS (`_googlecast._tcp`), `/24` subnet scanning, manual IP entry, auto-reconnect, and real `SET_VOLUME` control.
- **1080p30 / 720p60 Cast Streaming (Phase 1):** Streams H.264 encoded directly from a `MediaCodec` input surface with AES-128-CTR Cast RTP packetization, micro-pacing, CBR mode, 1-second IDR keyframes, and RTCP `CSTF`/`PLI` feedback. Switch between **Sharp (`1080p30`, 8 Mbps, default)** and **Smooth (`720p60`, 6 Mbps)** with identical physical layout size on TV.
- **Synced Audio (Phase 2):** Sends 48 kHz stereo Opus audio encoded with `MediaCodec`, synchronized to video via shared monotonic clock RTCP Sender Reports. Includes a toggleable 880 Hz sync test tone.
- **Phone Remote (Phase 3):** Big **Cast** button on open, **Unlock**-only screen while locked, swipe/D-pad touch pad with haptics, **Back**, **Home**, **Play/Pause**, **Lock**, **Vol -/+**, **Keyboard** input, **Music Pill**, and collapsible **Setup & Log**.
- **Liquid-Glass Home Screen (Phase 4):** Dynamic blurred backdrop (`RenderEffect` on Android 12+), top glass nav pill (`Home`, `Music`, `YouTube`, `Cast`, `Settings`), focused hero spotlight, three poster rows (**Continue watching**, **Recently opened**, **My list**), and bottom glass dock (**Netflix**, **Prime**, **Hotstar**, **Movies**).
- **Depth-Clock Lock Screen & Widgets (Phase 5):** Large frosted glass clock with layered depth silhouette, date, Now Playing card with progress, configurable 2×2 widget grid (**Weather**, **Sunrise / Sunset**, **Phone Battery**, **Date**) added/reordered from the phone and persisted locally, spring swipe-up unlock, and 30 ms staggered Home tile fly-in.
- **Movies Library & Player (Phase 6):** Loads `catalog.json` (`[{"id","title","thumbnail","video","category","description","year","source"}]`), generates 3 local 20s H.264 MP4 sample clips on device until a website catalog is connected, and plays via **Media3 ExoPlayer** (`TextureView`) with `-10s/+10s` seek, live subtitles toggle (`CC ON/OFF`), and persistent resume timestamps.
- **TMDB Watch Provider Sections (Phase 7):** Resolves **Netflix**, **Prime**, and **Hotstar** provider IDs dynamically from TMDB (`region=IN`), loads real posters with an LRU cache, shows required **TMDB** and **JustWatch** credits, searches via phone keyboard, and opens official phone apps. Includes a notice to cast protected titles from a second phone when running on the hotspot phone.
- **Music Screen (Phase 8):** Blurred album-art background, cover carousel, slide-over **Lyrics** and **Queue** panels, bottom glass bar (`Prev`, `Play/Pause`, `Next`, mini progress bar, `Lyrics`, `Queue`, `Vol`), synced with the lock-screen Now Playing card.
- **Screen Mirroring, Settings & Optimization (Phase 9):** Per-session `MediaProjection` screen mirroring reusing the same encoder and stream, liquid-glass **Settings** screen (wallpaper, accent colour, glass strength, animation speed, lock timeout, **Low effects mode**, widgets, picture mode, IP, catalog URL), and thermal bitrate capping.
- **In-App YouTube WebView:** Opens `https://m.youtube.com` inside the TV `Presentation` with a glowing spatial focus box moved via the phone remote, **OK** to open videos, **Play/Pause**, **Back** history navigation, and direct search from the phone keyboard.

## Supported Device
- **Sender phone:** Android 8.0+ (Opus audio encoder requires Android 10+; `RenderEffect` blur requires Android 12+).
- **Receiver:** **Chromecast 2nd gen** (firmware `1.56.467165`, receiver app `0F5096E8`, H.264 High/Main up to Level 4.1).

## Hotspot Setup
1. Turn on your phone's mobile hotspot and connect the Chromecast to it.
2. Open **GlassTV** on the hotspot phone.
3. Expand **Setup & Log**, tap **mDNS Find** (or **Scan Subnet** if mDNS is blocked, or enter the Chromecast IP manually), and tap **Connect**.
4. Leave socket binding on **Auto (match subnet)** unless your device requires **Bind hotspot iface**.
5. Tap **Cast**, then tap **Unlock** when ready.

## Build Steps
Requirements: **JDK 17** and **Android SDK** (`platform-tools`, `platforms;android-35`, `build-tools;35.0.0`).

```powershell
# Debug APK
.\gradlew.bat assembleDebug

# Signed release APK (requires signing.properties pointing to your keystore)
.\gradlew.bat assembleRelease
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
For release signing, keep your keystore **outside the repository** and create an ignored `signing.properties` file in the repo root:

```properties
storeFile=C:/path/to/glasstv-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=glasstv
keyPassword=YOUR_KEY_PASSWORD
```

## Configuration
- **TMDB API Key:** Open **Setup & Log** in the app and paste your TMDB **v3 API key** (stored only in app-private `SharedPreferences` on your phone, never committed to git).
- **Website `catalog.json`:** Expected schema:
  ```json
  [
    {
      "id": "unique_id",
      "title": "Movie Title",
      "thumbnail": "https://example.com/poster.jpg",
      "video": "https://example.com/movie.mp4",
      "category": "Drama",
      "description": "Short synopsis",
      "year": "1968",
      "source": "Public Domain"
    }
  ]
  ```
  You can enter an optional catalog URL in **Setup & Log**.

## Known Limits
- Protected streaming video (**Netflix**, **Prime**, **Hotstar**) renders black when mirrored via `MediaProjection`; on the hotspot phone, cast those titles from a second phone on the same hotspot.
- Cast Streaming (`0F5096E8`) is an internal protocol rather than an official public SDK and may change across receiver firmware updates.
- End-to-end latency measured on device is ~526 ms in **Sharp (`1080p30`)**.
- Music currently plays sample metadata/UI progression rather than external audio files.
- Weather / sunrise / sunset lock-screen widgets currently show sample placeholder values; live API fetching is not wired yet.
- Settings screen rows are live in-memory; only picture mode, last Chromecast IP, lock widgets, watch history, TMDB key, and catalog URL are persisted to disk.
- Custom website `catalog.json` URL is saved in settings; runtime fetching from the remote URL is not yet connected (uses the bundled 3-clip sample catalog).

## Attributions & Third-Party Licences
- **Movie metadata & watch providers:** This product uses the **TMDB API** but is not endorsed or certified by TMDB. Watch-provider availability data is provided by **JustWatch**.
- **Libraries (all Apache-2.0):**
  - AndroidX Core KTX, Activity Compose, Lifecycle Runtime KTX
  - Jetpack Compose (UI, Graphics, Material 3)
  - Kotlin Coroutines (`kotlinx-coroutines-android`)
  - AndroidX Media3 (`media3-exoplayer`, `media3-ui`)
- No GPL-3.0 code (such as BitChord) is included in this repository.
