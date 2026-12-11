---
name: Ship raw lists, cache the engine at runtime
description: Why the APK carries brotli-compressed list text and builds the adblock-rust engine on first launch (then caches the serialized DAT), rather than shipping a pre-serialized engine (decided 2026-12-09)
---

The APK asset `bone_adblock_lists.br` (1.54 MB, stored uncompressed, 8-byte LE size + brotli) holds the
preprocessed list text. First launch parses it on the engine sequence (212–233 ms on the emulator) and writes the
serialized engine to `DIR_CACHE/bone_adblock/engine-<FastHash(asset)>-net.dat` (6.0 MB); later launches deserialize
it (30–40 ms).

Why not ship the DAT: it is 6.1 MB (2.6 MB gzipped) against 1.5 MB brotli text, and its format is tied to the exact
adblock-rust version (the crate checks version and seahash on load), so a build-time DAT needs a host build of the
same Rust crate inside GN (proc-macro/host-toolchain plumbing) for a ~0.2 s one-time saving. Text also stays the
input the stage-4 updater will download anyway.

Cache key is the asset hash, so a new APK with new lists rebuilds; a crate bump with the same lists is caught by
adblock-rust's own version check ("stale engine cache, rebuilding"). A write puts the new DAT in place
atomically first and then deletes every other file in the directory, so only one DAT is kept and a kill midway
never leaves the directory empty; all cache writes run on one sequence (`CacheWriter`), in order, so an older
engine's write cannot delete a newer one's file (review 2 item C5, 2026-12-10; before, each write emptied the
directory first, on an unsequenced task). A stale or missing DAT only costs a rebuild: the name is keyed on the
inputs, so a wrong engine is never loaded.

Since stage 4 (2026-12-10) the name is `engine-<FastHash(asset)>-<FastHash(compose version + id=sha256 of each
downloaded copy in use)>-{all,net}.dat` (`engine_loader.cc` `CacheName`), so a list update gives a new name and the
rebuilt engine overwrites the old file; the asset now carries `! bone-list <id>` markers so one list can be swapped.
A copy that is missing or fails its sha256 at load time falls back to the bundled list and nothing is cached, so the
wrong engine is never stored under the copy's name. Seen on the emulator: after an update and a restart both
engines loaded from the cache under the new names; a new APK (other asset hash) rebuilt once with the 17 copies.
