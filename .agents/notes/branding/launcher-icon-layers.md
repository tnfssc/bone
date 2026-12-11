---
name: Launcher icon comes from the background layer
description: Chromium's ic_launcher_round.xml (the one launchers show) has a transparent foreground and the logo baked into layered_app_icon_background.png, so a solid background PNG gives a blank icon
---

[device, 2026-12-09] First branded build showed a plain bone-coloured circle on the Pixel launcher. Cause [read, APK
dump]: `drawable/ic_launcher_round.xml` = background `mipmap/layered_app_icon_background`, foreground
`mipmap/layered_app_icon_foreground` (a transparent shape). `ic_launcher.xml` = white background, foreground
`mipmap/layered_app_icon`. The manifest sets both `icon` and `roundIcon`; the launcher used the round one.

So `scripts/branding.py` renders the full icon (bone square plus mark) into both `layered_app_icon.png` and
`layered_app_icon_background.png`. Upstream's PNGs follow the same pattern; re-check after a bump if the icon goes
blank.
