# Rust crates Bone builds itself

adblock-rust and the crates Chromium 159 lacks (or ships unusably) are built here, as GN targets under `//bone`, so
nothing is added inside the Chromium checkout. Chromium's own crates (`//third_party/rust/...`) are used everywhere
else.

- Pins: `src/third_party/brave/adblock_cxx/Cargo.toml` + `Cargo.lock` (Cargo resolves the tree; GN builds it).
- Sources: `scripts/fetch_rust_crates.py` downloads the crates.io crates named in its `FETCHED` table into
  `vendor/` (gitignored), checking each against the sha256 in `Cargo.lock`. `scripts/build.sh` runs it before
  `gn gen`; it is a no-op once fetched.
- GN: one hand-written `BUILD.gn` per crate, `<crate>/<epoch>/BUILD.gn`, in gnrt's layout, through
  `bone_cargo_crate.gni`. Features match what Cargo resolves for adblock-cxx (`cargo tree -e features`).
- Visibility: Chromium restricts most crates to `//third_party/rust/*`; one line in `build/rust/cargo_crate.gni`
  (patch) adds `//bone/*`.

| Crate | Version | Source | Why Bone builds it |
|---|---|---|---|
| adblock | 0.13.6 | crates.io | the engine |
| arrayvec, flatbuffers, percent-encoding, rustc-hash, seahash | Cargo.lock | crates.io | not in Chromium 159 |
| thiserror, thiserror-impl | 1.0.69 | crates.io | Chromium has 2.x only |
| regex, regex-automata, aho-corasick | Chromium's | Chromium's vendored source | Chromium's `regex` is testonly; its `aho_corasick` has `allow_unsafe = false` and does not compile for x86_64 |
| bitflags | Chromium's | Chromium's vendored source | adblock needs the `serde` feature, Chromium builds it without |
| idna | — | Bone's shim (`idna/v1`, MIT) | adblock's IDNA calls go to Chromium's `//url` canonicalizer; the crates.io stack would need ICU4X UTS #46 data Chromium's Android data lacks |

Duplicates of Chromium crates set `rustc_metadata` so both can be linked.

Bumping a crate: `cargo update -p <crate> --precise <version>` in `adblock_cxx/`, update `cargo_pkg_version` and the
`sources` list in the crate's `BUILD.gn`, run `scripts/fetch_rust_crates.py`. The script fails when Chromium's
vendored copy of a crate in its `FROM_CHROMIUM` table no longer matches `Cargo.lock` (after a Chromium bump).
