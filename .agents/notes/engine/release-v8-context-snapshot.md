---
name: V8 context snapshot is off in the release profiles
description: Official arm64 builds generate a V8 context snapshot by building Blink again for the host (+~28k objects); rel-arm64 turns it off to match what the x64 emulator build can test (2026-12-10)
---

Read in source (`tools/v8_context_snapshot/v8_context_snapshot.gni`, 159.0.8154.58): `include_both_v8_snapshots`
defaults to `is_official_build && target_os == "android" && target_cpu == "arm64"`, and `use_v8_context_snapshot`
follows it. For x64 Android both default off.

Seen: with them on, rel-arm64's `chrome_public_apk` plan had 127k steps against 76k for rel-x64. `siso query inputs`
showed 27,966 objects in the host toolchain `clang_x64_v8_arm64` (9k of them Blink, plus webrtc, dawn, skia, net, ...)
for `v8_context_snapshot_generator`; the 32-bit `android_clang_arm` toolchain had none. After turning both args off
the remaining plan was 74k steps.

Decision: off in `config/args/rel-arm64.gn` (x64 is off by default). Reasons: build time on this machine, and the
x64 emulator release build cannot exercise the snapshot path, so with it on the phone would run code nothing here
ran. Cost (inferred, not measured): slower creation of each frame's Blink main-world context (the snapshot
deserializes prebuilt window/document wrappers instead of creating them). Cromite also ships with
`use_v8_context_snapshot = false` (see `patch-workflow.md`). Turn it back on for a build that ships, and test
Bone's main-world scriptlets and cosmetic filtering on a device with it, since they run in contexts created from
the snapshot.
