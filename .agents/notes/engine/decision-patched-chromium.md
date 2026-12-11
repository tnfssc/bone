---
name: Engine decision, patched Chromium
description: Owner decided 2026-12-09 to build on full Chromium via a patch series, open source, not System WebView
---

Decided by the owner on 2026-12-09, after the options in `base-options.md`:

- Engine is full Chromium for Android (bundled), not System WebView. Reason given: WebView limits too much (no web
  push, PWA install, extensions; weaker ad block; engine version tied to the device).
- We do not keep a long-lived fork of the Chromium repo. Upstream is pinned in `CHROMIUM_VERSION` and our changes
  live as a patch series in `patches/`, applied onto a fresh checkout. Reason: easier for one person to carry
  across Chromium's 2-week release cycle.
- The project is open source. Owner does not mind which licence (2026-12-09). Bone's own code is MIT, as in Koan;
  the shipped APK's licence follows whatever patches and filter lists are picked into it.
- Name is Bone. Package id and icon are not chosen yet.
- No stacking on Vanadium's ~313 patches. The owner left this to the agent; decided against. Bone applies its own
  series on plain upstream and picks individual patches from Vanadium, Cromite, Brave or ungoogled-chromium when one
  is wanted. Reasons: Koan's history (92 of 328 patches failed on one milestone when it owned too much upstream),
  every inherited patch is one to understand when it breaks, releases would wait on Vanadium's port, some Vanadium
  defaults suit GrapheneOS rather than a mainstream browser, and it would lock the APK to GPL-2.0-only. The research
  in `patch-workflow.md` recommended stacking; that part is not adopted.
- Layout and patch tooling follow Koan (`~/Code/koan`): own code in `src/` as GN `//bone`, one hook patch per
  upstream file in `patches/<path>.patch`, `scripts/apply_patches.sh`.
- Extensions on phones are out of scope for v1.
- Team is the owner plus agents. All browser features are wanted, with sane defaults rather than many settings.
- Everything (checkout, toolchain, experiments) lives inside this directory for now.

Why no git submodule for Chromium: gclient manages ~200 dependency repos from `DEPS`, which a submodule of
`chromium/src` would not capture, and the repo is tens of GB. Pin file + `scripts/sync.sh` does the same job.

First pin: 159.0.8154.58 (Android stable on 2026-12-02).
