# GlassTV: research notes (checked December 2026)

## Device
- Chromecast 2nd gen: Chrome logo, firmware 1.56.467165.
  https://support.google.com/chromecast/answer/7124014
- It runs no apps of its own. It can only receive casts.
- H.264 High Profile up to level 4.1 (1080p30 or 720p60), and VP8.
  https://developers.google.com/cast/docs/media

## Streaming method
- Built-in mirroring receivers play Cast Streaming: encrypted RTP over UDP.
- Receiver app IDs: 0F5096E8 (Cast Streaming). Android mirroring also uses 674A0243.
- Control: CASTV2, protobuf over TLS, port 8009.
- Offer/answer namespace: `urn:x-cast:com.google.cast.webrtc`.
- This is not an official public app SDK and could change.

## Code to study (check each licence before copying)
- Android sender: https://github.com/futpib/ScreenCast
- Windows sender for classic Chromecasts: https://github.com/RikvdReijen/classic-chromecast-caster
- Protocol reference: Chromium Open Screen library (`openscreen`, `cast/` folder).

Custom web receivers are not used: WebRTC in them is reported unsupported on classic Chromecasts.

## Android notes (UNVERIFIED on this phone)
- A private virtual display plus `Presentation` shows the app's own UI without MediaProjection.
- Compose inside a `Presentation` needs lifecycle and saved-state owners set on its view tree.
- Encoder: `MediaCodec` surface input, `KEY_LATENCY`, `KEY_REPEAT_PREVIOUS_FRAME_AFTER`.
- App audio is not part of the display. Tap ExoPlayer PCM, encode Opus, mute local output.
- Use a foreground service with the correct service type, plus a Wi-Fi lock and wake lock.
- Depth clock: ML Kit subject segmentation, run once per wallpaper.
- Blur: `RenderEffect` needs Android 12+.

## Hotspot connection (UNVERIFIED, test first)
- Problem seen: the hotspot phone cannot find the Chromecast for casting; a second phone on the
  same hotspot can.
- Likely cause: device discovery (mDNS) not running over the hotspot interface.
- Workaround to test: connect straight to the Chromecast IP on port 8009 and send UDP to it.
  Bind sockets to the hotspot interface if traffic leaves by mobile data.
- The IP can change after a restart, so scan the subnet and remember the result.

## Data sources
- TMDB API for posters and watch providers. Needs an API key and TMDB plus JustWatch credit.
  Get provider IDs from the API rather than hardcoding them.
- Weather: Open-Meteo, or another free weather API (check terms).
- BitChord: GPL-3.0. Reusing its code means sharing your source if you distribute the app.

## Known limits
- Protected video (Netflix, Prime, Hotstar) shows black when mirrored.
- Delay is unknown until measured on this phone and TV.
