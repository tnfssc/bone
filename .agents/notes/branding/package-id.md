---
name: Package id org.bone.browser is a placeholder
description: Bone's Android package id (org.bone.browser, .dev for dev profiles) was picked 2026-12-09 without the owner; it must be confirmed before any public release because it can never change after publishing
---

Picked by an agent on 2026-12-09 while the owner was away: `org.bone.browser` for release, `org.bone.browser.dev` in
`config/args/dev-*.gn` (`chrome_public_manifest_package`; upstream's channel suffix only applies to its own default
id, so the suffix is spelled out).

**Owner must confirm before any public release.** Stores and devices identify an app by package id; a published id
can't change, and a new one is a new app with no update path or data migration. Things to weigh: a domain the
project controls (reverse-DNS convention; `bone.org`/`bone.browser` are not Bone's), and that the name may still
change.

Changing it later on a dev device means uninstall and fresh install (done on the emulator when it moved from
`org.chromium.chrome`). Details in `docs/BRANDING.md`.
