# Automated Chromium Android updates and auto-nightly release

## Decision

Added `.github/workflows/chromium-releases.yml` backed by `scripts/ci/chromium_releases.py` and `scripts/ci/check_patches.sh` (adapted from Koan's Chromium release watcher for Android, plus automatic `nightly` release when all checks pass and workflow failure notification when anything fails).

## How it works

1. **Every 6 hours** (`17 */6 * * *`) or on `workflow_dispatch`, `chromium_releases.py check` queries `chromiumdash` for Android `Beta` and `Stable` releases newer than `CHROMIUM_VERSION`.
2. **Checkout-less patch pre-check**: `scripts/ci/check_patches.sh <version>` resolves the tag on `chromium.googlesource.com` and fetches only the files in `patches/` via Gitiles (`?format=TEXT`), running `git apply --check` on each.
3. **Safe candidate build (never breaks `main`)**:
   - Priority: newest Stable milestone first, then newest point release of our current milestone.
   - If a candidate passes all patches (and hasn't already failed a build at the current `src/patches/scripts/branding/config` tree fingerprint), `android-chain.yml` runs the ARM64 CI build with `chromium_version` override and `keep_base: true`.
   - `scripts/ci/incremental.sh` first tries `scripts/ci/update_chromium_incremental.py` on top of the warm 14-day base: fetches the Gitiles commit log (`+log/old..new?name-status=1`) and, when the jump is a linear ancestor range with <=200 commits, <=300 unique files, and no `DEPS`/submodule/symlink/`third_party/rust` changes, writes only the changed files (preserving untouched mtimes so `siso` finishes in ~20-40 min), updates `LASTCHANGE`, re-applies any affected patches/branding, and runs `check_defaults.py` + `fetch_rust_crates.py`. Otherwise it exits 3 and `fetch.sh` cleanly falls back to a full fresh checkout.
   - This verifies `sync.sh` (or incremental diff + `check_defaults.py`), patches, branding, Rust crates, compile, and `package_apk.sh` before `main` is ever touched.
4. **On pass**: commits `CHROMIUM_VERSION` bump to `main`, publishes `nightly` pre-release (sharing `android-nightly-release` concurrency group), and closes/updates the `chromium-update` issue. `trusted_base.sh`, `find_base.sh`, and `prune_bases.sh` trust `chromium-releases.yml` runs on `main` (`schedule`/`workflow_dispatch`) so subsequent nightlies and releases reuse the 14-day warm base immediately.
5. **On fail**: leaves `main` and `nightly` untouched, updates the `chromium-update` issue with the failing patches or Actions run link + repo fingerprint (preventing infinite 6-hour rebuild loops until a fix lands), and exits non-zero so GitHub sends a failure notification.
6. **Point-release + broken-milestone coexistence**: if a point release on the current milestone builds cleanly while a newer Stable milestone has patch conflicts, the point-release run completes green (preserving its 14-day warm base) with `notified: false` in the issue marker so the next 6-hour check (~1 min, no build) fails and notifies about the remaining milestone conflict.
7. **Early warning**: report-only `chromium-next-beta` issue tracks the next milestone's Android Beta (~4 weeks before Stable) without failing the workflow.
