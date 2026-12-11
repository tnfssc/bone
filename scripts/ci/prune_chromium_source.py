#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be
# found in the LICENSE file.
"""Deletes test data and non-Android code unneeded by `chrome_public_apk`.

    prune_chromium_source.py <chromium/src>

Adapted from Chromium's official lite tarball lists (export_tarball.py) for
Android ARM64 CI: keeps all Android toolchains and sources (third_party/jdk,
third_party/android_*, chrome/android, android_webview, llvm-build,
rust-toolchain, node) while stripping web tests, test fixtures, benchmarks,
fuzz corpora, rust-src, and iOS/Chromecast trees so the CI source archive
stays compact (<10 GB artifact cap).
"""

import os
import re
import sys

# Test data, web tests, benchmarks, and unused host/tool bundles.
# GN, GRIT, and .pydeps files stay so `gn gen` still resolves cleanly.
REMOVE = (
    'buildtools/reclient_cfgs/reproxy.cfg',
    'third_party/blink/tools',
    'third_party/blink/web_tests',
    'third_party/devtools-frontend/src/third_party/rollup_libs',
    'third_party/hunspell/tests',
    'third_party/liblouis/src/tests/braille-specs',
    'third_party/xdg-utils/tests',
    'v8/test',
    'android_webview/tools/cts_archive/cipd',
    'base/tracing/test/data',
    'chrome/test/data',
    'components/test/data',
    'content/test/data/accessibility',
    'content/test/data/gpu',
    'content/test/data/media',
    'courgette/testdata',
    'extensions/test/data',
    'media/test/data',
    'native_client/src/trusted/service_runtime/testdata',
    'testing/libfuzzer/fuzzers/wasm_corpus',
    'third_party/blink/manual_tests',
    'third_party/blink/perf_tests',
    'third_party/boringssl/src/third_party/wycheproof_testvectors',
    'third_party/breakpad/breakpad/src/processor/testdata',
    'third_party/catapult/tracing/test_data',
    'third_party/dawn/test',
    'third_party/devtools-frontend/src/front_end/panels/timeline/fixtures',
    'third_party/expat/src/testdata',
    'third_party/glslang/src/Test',
    'third_party/harfbuzz-ng/src/test',
    'third_party/libc++/src/test/std',
    'third_party/openh264/src/res',
    'third_party/opus/tests/resources',
    'third_party/ots/src/tests/fonts',
    'third_party/robolectric/cipd',
    'third_party/rust-src/src/gcc/gcc/testsuite',
    'third_party/rust-src/src/llvm-project/clang/test',
    'third_party/rust-src/src/llvm-project/llvm/test',
    'third_party/screen-ai/linux/resources',
    'third_party/sqlite/fuzz',
    'third_party/sqlite/src/test',
    'third_party/swiftshader/tests/regres',
    'third_party/test_fonts/test_fonts',
    'tools/perf/testdata',
    'buildtools/reclient',
    'third_party/angle/third_party/VK-GL-CTS',
    'third_party/catapult/third_party/vinn/third_party/v8',
    'third_party/dawn/third_party/khronos/OpenGL-Registry/specs',
    'third_party/jetstream',
    'third_party/llvm-build-tools',
    'third_party/rust-src',
    'third_party/speedometer',
    'third_party/webgl',
    'tools/skia_goldctl',
)

KEEP = (
    'chrome/test/data/webui/i18n_process_css_test.html',
    'chrome/test/data/webui/mojo/foobar.mojom',
    'v8/test/torque/test-torque.tq',
)

# Non-Android platform trees (keep their license and GN files).
# Explicitly KEEP chrome/android, android_webview, third_party/android_*,
# and third_party/jdk!
PRUNE = (
    'chromecast',
    'ios',
    'third_party/closure_compiler',
    'third_party/instrumented_libs',
)

BUILD_FILE = re.compile(r'\.(gn|gni|grd|grdp|isolate|pydeps)(\.\S+)?$')
LICENSE = re.compile(r'.*(copying|copyright|license)[^/]*$', re.I)
NOT_LICENSE = re.compile(
    r'.*\.(cc|cfg|cpp|h|java|js|json|m|patch|pl|py|rs|sh|sha1|stderr|ts|'
    r'ya?ml)$', re.I)


def keep_build_file(full):
  return BUILD_FILE.search(os.path.basename(full)) is not None


def remove_tree(src, rel, licenses):
  path = os.path.join(src, rel)
  if not os.path.lexists(path):
    return 0
  if os.path.isfile(path) or os.path.islink(path):
    os.remove(path)
    return 1
  for dirpath, dirnames, filenames in os.walk(path):
    for name in filenames:
      full = os.path.join(dirpath, name)
      if keep_build_file(full) or os.path.relpath(full, src) in KEEP:
        continue
      if licenses and LICENSE.match(full) and not NOT_LICENSE.match(full):
        continue
      os.remove(full)
    for name in list(dirnames):
      full = os.path.join(dirpath, name)
      if os.path.islink(full):
        os.remove(full)
        dirnames.remove(name)
  return 1


def remove_empty_dirs(src, rel):
  path = os.path.join(src, rel)
  if not os.path.isdir(path) or os.path.islink(path):
    return
  for dirpath, dirnames, filenames in os.walk(path, topdown=False):
    if dirpath != path and not os.listdir(dirpath):
      os.rmdir(dirpath)


def main(argv):
  if len(argv) != 2 or not os.path.isfile(os.path.join(argv[1], 'DEPS')):
    sys.stderr.write('usage: prune_chromium_source.py <chromium/src>\n')
    return 2
  src = os.path.abspath(argv[1])
  removed = sum(remove_tree(src, rel, False) for rel in REMOVE)
  pruned = sum(remove_tree(src, rel, True) for rel in PRUNE)
  for rel in REMOVE + PRUNE:
    remove_empty_dirs(src, rel)
  print('removed %d paths, pruned %d directories' % (removed, pruned))
  return 0


if __name__ == '__main__':
  sys.exit(main(sys.argv))
