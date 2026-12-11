# Code lifted from brave-core (MPL-2.0)

Everything under this directory is from https://github.com/brave/brave-core and stays under the Mozilla Public
License 2.0 (`LICENSE` here). Each file keeps Brave's header and names its source path and commit; Bone's edits are
noted in the file. Bone's own code (MIT) lives elsewhere in `src/`.

Source commit: `63e2f70a1f557fc7afde0e77f793bcfef5385223` (brave-core master, 2026-12-09).

| Bone path | brave-core path | Bone changes |
|---|---|---|
| `adblock_cxx/src/lib.rs` | `components/brave_shields/core/common/adblock/rs/src/lib.rs` | cxx bridge trimmed: no resource storage, debug info, regex admin, list metadata, iOS content blocking; `BlockerResult` without `FilterRuleInfo`; added `add_filter_list_with_options` (network-only parsing); resolver include path |
| `adblock_cxx/src/engine.rs` | `.../adblock/rs/src/engine.rs` | same trims; no debug source titles |
| `adblock_cxx/src/filter_set.rs` | `.../adblock/rs/src/filter_set.rs` | `add_filter_list_with_options`; no `debug` field |
| `adblock_cxx/src/convert.rs` | `.../adblock/rs/src/convert.rs` | only the conversions still used |
| `adblock_cxx/src/result.rs` | `.../adblock/rs/src/result.rs` | no resource / iOS results |
| `adblock_cxx/Cargo.toml` | `.../adblock/rs/Cargo.toml` | exact pins, stage-1 features, `[patch.crates-io]` for Bone's `idna`; `Cargo.lock` is Bone's |
| `adblock_cxx/BUILD.gn` | `.../adblock/rs/BUILD.gn` + `.../adblock/BUILD.gn` | Bone paths, no iOS features |
| `adblock_resolver/*` | `components/brave_shields/core/common/adblock/resolver/*` | include paths only |
| `adblock_stub_response/adblock_stub_response.{h,cc}` | `components/brave_shields/content/browser/adblock_stub_response.{h,cc}` | include guard and paths; `BUILD.gn` is Bone's (MPL, Bone copyright) |
| `cosmetic_filters/scriptlet_constants.{h,cc}` | `components/cosmetic_filters/common/scriptlet_constants.{h,cc}` | include paths; `BUILD.gn` is Bone's |
| `cosmetic_filters/procedural_filters.ts` | `components/cosmetic_filters/resources/data/procedural_filters.ts` | none; transpiled at build time into Bone's `content_cosmetic.js` (`//bone/adblock/renderer:cosmetic_script`), and that generated header is MPL-covered for the lifted part |

Stage 3 added `Engine::use_resources` to `lib.rs`/`engine.rs` instead of bringing back Brave's
`resource_storage.rs`: Bone loads one resources JSON once, so a shared storage object buys nothing.

Refreshing: diff the brave-core files at a newer commit against the commit above and carry the changes over, keeping
the trims.

Data, not code: `src/adblock/data/resources/brave/` holds `brave/adblock-resources` `dist/resources.json` (MPL-2.0,
its own `LICENSE` beside it), pinned in `src/adblock/data/resources.json`.
