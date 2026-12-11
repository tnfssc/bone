---
name: Release builds keep enable_android_secondary_abi at its default
description: Turning the 32-bit secondary ABI off in an official stable 64-bit build makes gn gen fail; leaving it on builds nothing 32-bit for chrome_public_apk (159.0.8154.58)
---

Seen: `gn gen` with `is_official_build = true`, `android_channel = "stable"`, `target_cpu = "x64"` and
`enable_android_secondary_abi = false` fails with "Unresolved dependencies":
`//chrome/android:validate_expectations` needs `chrome_public_32_bundle_*` and `system_webview_32*` targets.

Read in source: `chrome/android/expectations/expectations.gni` sets `enable_manifest_verification` and
`enable_libs_and_assets_verification` as plain variables (not args) to true for official, stable, arm64/x64 builds
without the internal repo; `chrome/android/BUILD.gn` (~line 3204) then defines `validate_expectations` with the 32-bit
bundle deps, which exist only when `android_app_secondary_abi` is defined. No arg turns that group off.

Read in source: `chrome_public_apk` sets `assert_no_deps` on the secondary-ABI toolchain marker
(`chrome/android/BUILD.gn`, `chrome_public_apk_or_module_tmpl("chrome_public_apk")`), so with the secondary ABI on,
building `chrome_public_apk` still builds and packages only the 64-bit library. The cost is gn time (~6 s) only.

Options not taken: `android_channel = "beta"` also disables the verification but turns on trace-event bytecode
rewriting (`enable_trace_event_bytecode_rewriting = !is_java_debug && android_channel != "stable"`); patching
`expectations.gni` would be an upstream line for nothing.
