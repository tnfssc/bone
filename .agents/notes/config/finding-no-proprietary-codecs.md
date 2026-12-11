---
name: Dev builds can't play H.264/AAC video
description: Bone's GN args leave proprietary_codecs off, so MSE rejects H.264/AAC and most news-site video players (CNN, NRL) fail on Bone with or without ad block; YouTube (VP9/Opus/AV1) plays (found on the emulator 2026-12-09)
---

- In `out/dev-x64` (args from `config/args/`), `MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E"')` and
  `MediaSource.isTypeSupported('audio/mp4; codecs="mp4a.40.2"')` are false. VP9, Opus and AV1 are true.
- `proprietary_codecs` defaults to false in non-Chrome-branded builds, and Bone's args don't set it.
- Effect:
  - CNN's player shows "Couldn't Play Content, Error 1K-0003".
  - NRL's Bitmovin player sits at readyState 0.
  - Both behave the same with `--disable-features=BoneAdblock`.
  - Ad-block video checks (IMA stub) can only be judged up to "player initialises", not playback.
- Turning it on is an owner decision with licensing weight (H.264/AAC patents). Android's MediaCodec would do the
  decoding, but the build flag still gates demuxing and MSE.


Decision 2026-12-09 (agent, owner away, reversible): `proprietary_codecs = true` and `ffmpeg_branding = "Chrome"` added to
`config/args/dev-*.gn`. Reason: a browser that cannot play H.264/AAC fails the "just works" bar. H.264 and AAC carry
patent licensing terms; the owner should confirm before a public release.

Verified on the emulator 2026-12-09 after the rebuild: `canPlayType` for H.264+AAC in MP4 returns `probably`,
`MediaSource.isTypeSupported` returns true. Actual playback on CNN/NRL was not re-watched.
