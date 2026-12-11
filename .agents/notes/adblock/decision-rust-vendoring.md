---
name: Rust crates vendored under //bone by a script
description: How adblock-rust and its missing deps are built without touching Chromium's crate workspace — hand-written cargo_crate BUILD.gn under src/third_party/rust, sources fetched by sha256 from crates.io, one visibility patch (decided 2026-12-09; supersedes plan option (a))
---

Chosen: integration-plan option (c) plus a fetch script. Each crate has a hand-written `BUILD.gn` (gnrt's layout)
in `src/third_party/rust/<crate>/<epoch>/`; sources come from crates.io via `scripts/fetch_rust_crates.py`, which
checks the sha256 in `src/third_party/brave/adblock_cxx/Cargo.lock` and extracts to the gitignored
`src/third_party/rust/vendor/`. `build.sh` runs it; deleting `vendor/` and re-running gives a byte-identical tree.

Why not (a) (re-run gnrt against Chromium's `chromium_crates_io` after apply): it rewrites Chromium's
`Cargo.toml`/`Cargo.lock`/vendor tree, which `apply_patches.sh export` would then have to ignore, needs cargo and
gnrt at build time, and conflicts every crate roll. (c) leaves nothing inside `chromium/src` but one
`cargo_crate.gni` line that adds `//bone/*` to crate visibility (Brave carries the same patch).

Found in the tree, not in the plan: Chromium's `regex` is testonly; its `aho_corasick` is built with
`allow_unsafe = false` and fails to compile on x86_64; its `bitflags` lacks the `serde` feature adblock needs.
Bone builds its own regex/regex-automata/aho-corasick/bitflags from Chromium's vendored sources (separate
`rustc_metadata`); the script fails if Chromium's versions drift from `Cargo.lock`. `idna` is Bone's MIT shim
calling `url::CanonicalizeHostVerbose`: the crates.io idna stack needs ICU4X UTS-46 data Chromium's Android data
lacks. Cost: ~0.76 MB+ of code, about 2/3 of it the duplicate regex engine.
