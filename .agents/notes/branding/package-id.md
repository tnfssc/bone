---
name: Package ids per channel
description: Google Play uses page.sharath.bone (owner's choice 2026-12-26); GitHub releases stay org.bone.browser and dev builds org.bone.browser.dev, so Play and GitHub are separate apps
---

**Decided by the owner on 2026-12-26: Google Play is `page.sharath.bone`**, on a domain the owner controls.
`scripts/build.sh` sets it when `BONE_PLAY_BUILD=true`. GitHub releases keep `org.bone.browser` (picked by an agent on
2026-12-09), so their users keep getting updates. The two install side by side and share no data; moving from GitHub to
Play is a new install.

Dev profiles use `org.bone.browser.dev`, spelled out in `config/args/dev-*.gn` because upstream's channel suffix only
applies to its own default id.

A store identifies an app by its package id, so the Play id can't change after the first upload. Details in
`docs/BRANDING.md`.
