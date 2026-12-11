#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be found in
# the LICENSE file.
"""Build step: filter lists -> one brotli-compressed APK asset.

Reads lists.json and lists/*.txt (committed, see
scripts/fetch_filter_lists.py), checks each file's sha256 against the
manifest, and for each list, in manifest order, does
what Brave's brave-core-crx-packager does before shipping a list:
  - evaluates uBO's `!#if` preprocessor directives (Brave's conditions, plus
    env_mobile because Bone is a phone browser), drops `!#include` lines
    (included files are listed separately);
  - strips `+js(brave-*)` scriptlets from lists that are neither Brave's nor
    Bone's own;
then drops comments and blank lines, joins everything and writes
<8-byte little-endian uncompressed size><brotli stream>. Each list's lines
follow a `! bone-list <id>` line (a comment to adblock-rust), so the browser
can swap one list for a newer copy fetched on the device.
With --documents-output, also writes the lists marked "documents": true the
same way: the small engine that judges top-level navigations.
With --catalog-output, writes a C++ header describing each list (update URLs,
trust, its own `! Expires:`, rule count) for the on-device updater.
Read by bone/adblock/adblock_service.cc and list_updater.cc.

The browser preprocesses fetched lists with a C++ port of `preprocess` and the
same CONDITIONS (bone/adblock/list_preprocessor.cc); change both together.
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import struct
import subprocess
import sys

# Brave's IF_CONDITIONS (brave-core-crx-packager lib/adBlockRustUtils.js),
# with Bone's choices for the ones Brave leaves undefined (undefined keeps
# both branches, as in Brave).
CONDITIONS = {
    'ext_ublock': True,
    'ext_devbuild': False,
    'env_devbuild': False,
    'env_chromium': True,
    'env_edge': False,
    'env_firefox': False,
    'env_legacy': False,
    'env_safari': False,
    'cap_html_filtering': False,
    'cap_user_stylesheet': True,
    'false': False,
    'ext_abp': False,
    'adguard': False,
    'adguard_app_android': False,
    'adguard_app_ios': False,
    'adguard_app_mac': False,
    'adguard_app_windows': False,
    'adguard_ext_android_cb': False,
    'adguard_ext_chromium': True,
    'adguard_ext_edge': False,
    'adguard_ext_firefox': False,
    'adguard_ext_opera': True,
    'adguard_ext_safari': False,
    # Bone additions.
    'env_mobile': True,
    'env_mv3': False,
    'ext_ubol': False,
    'cap_ipaddress': False,
}

KEEP, DROP, BOTH = 0, 1, 2

# Marks the start of one list's lines in the assets.
SECTION_MARKER = '! bone-list '

EXPIRES_RE = re.compile(r'^!\s*Expires\s*:\s*(\d+)\s*(h|hours?|d|days?)\b', re.I)


def expires_hours(text):
  """The list's own `! Expires:` in hours, 0 when it has none."""
  for line in text.splitlines()[:50]:
    line = line.strip()
    if line and not line.startswith('!') and not line.startswith('['):
      break
    m = EXPIRES_RE.match(line)
    if m:
      n = int(m.group(1))
      return n if m.group(2).lower().startswith('h') else n * 24
  return 0


def preprocess(title, lines):
  stack = []
  out = []
  for raw in lines:
    line = raw.strip()
    state = stack[-1] if stack else KEEP
    if line.startswith('!#if '):
      if state == DROP:
        stack.append(DROP)
        continue
      cond = line[len('!#if '):].strip()
      negate = cond.startswith('!')
      value = CONDITIONS.get(cond.lstrip('!'))
      if value is None:
        stack.append(BOTH)
      else:
        stack.append(KEEP if value != negate else DROP)
      continue
    if line == '!#else':
      if not stack:
        sys.exit(f'{title}: !#else without !#if')
      top = stack.pop()
      outer = stack[-1] if stack else KEEP
      if outer == DROP or top == BOTH:
        stack.append(DROP if outer == DROP else BOTH)
      else:
        stack.append(DROP if top == KEEP else KEEP)
      continue
    if line == '!#endif':
      if not stack:
        sys.exit(f'{title}: !#endif without !#if')
      stack.pop()
      continue
    if state == DROP:
      continue
    out.append(line)
  if stack:
    sys.exit(f'{title}: unterminated !#if')
  return out


def write_asset(brotli, lines, output):
  data = ('\n'.join(lines) + '\n').encode('utf-8')
  compressed = subprocess.run([brotli, '-c', '-q', '11', '-w', '24'],
                              input=data, check=True,
                              capture_output=True).stdout
  with open(output, 'wb') as f:
    f.write(struct.pack('<Q', len(data)))
    f.write(compressed)


def cxx_string(value):
  return '"' + value.replace('\\', '\\\\').replace('"', '\\"') + '"'


def write_catalog(manifest, catalog, output):
  # The bundled copies are as old as the mirror commit they came from.
  when = manifest.get('mirror_commit_date') or manifest['fetched']
  bundled = datetime.datetime.fromisoformat(when.replace('Z', '+00:00'))
  out = [
      '// Generated by //bone/adblock/data/make_lists.py from lists.json.',
      '// Do not edit.',
      '',
      '#ifndef BONE_ADBLOCK_DATA_LIST_CATALOG_H_',
      '#define BONE_ADBLOCK_DATA_LIST_CATALOG_H_',
      '',
      '#include <cstdint>',
      '',
      'namespace bone::adblock {',
      '',
      'struct BundledList {',
      '  const char* id;',
      '  // Space-separated, in order of preference; empty: bundle-only.',
      '  const char* update_urls;',
      '  // May use uBO trusted-* scriptlets.',
      '  bool trusted;',
      '  // Also judges top-level pages (the documents engine).',
      '  bool documents;',
      '  // Keeps +js(brave-*) rules (Brave\'s and Bone\'s own lists).',
      '  bool own_scriptlets;',
      '  // The bundled copy\'s `! Expires:` in hours, 0 if none.',
      '  int expires_hours;',
      '  // Rule lines in the bundled copy after preprocessing.',
      '  int rules;',
      '  // sha256 (hex) of the bundled copy as fetched.',
      '  const char* sha256;',
      '};',
      '',
      '// When the bundled copies were taken (Unix seconds).',
      f'inline constexpr int64_t kBundledListsTime = {int(bundled.timestamp())};',
      '',
      '// Section marker in the list assets.',
      f'inline constexpr char kListSectionMarker[] = {cxx_string(SECTION_MARKER)};',
      '',
      'inline constexpr BundledList kBundledLists[] = {',
  ]
  for c in catalog:
    out.append(
        f'    {{{cxx_string(c["id"])}, {cxx_string(" ".join(c["update_urls"]))}, '
        f'{str(c["trusted"]).lower()}, {str(c["documents"]).lower()}, '
        f'{str(c["own_scriptlets"]).lower()}, {c["expires_hours"]}, '
        f'{c["rules"]}, {cxx_string(c["sha256"])}}},')
  out += [
      '};',
      '',
      '}  // namespace bone::adblock',
      '',
      '#endif  // BONE_ADBLOCK_DATA_LIST_CATALOG_H_',
      '',
  ]
  with open(output, 'w', encoding='utf-8') as f:
    f.write('\n'.join(out))


def main():
  parser = argparse.ArgumentParser()
  parser.add_argument('--manifest', required=True)
  parser.add_argument('--brotli', required=True, help='brotli executable')
  parser.add_argument('--output', required=True)
  parser.add_argument('--documents-output',
                      help='write the "documents": true lists here too')
  parser.add_argument('--catalog-output',
                      help='write the C++ list catalogue header here')
  parser.add_argument('--text-output', help='also write the joined text')
  args = parser.parse_args()

  manifest = json.load(open(args.manifest, encoding='utf-8'))
  lists_dir = os.path.join(os.path.dirname(args.manifest), 'lists')
  joined = []
  documents = []
  catalog = []
  for entry in manifest['lists']:
    path = os.path.join(lists_dir, entry['id'] + '.txt')
    raw = open(path, 'rb').read()
    if hashlib.sha256(raw).hexdigest() != entry['sha256']:
      sys.exit(f'{path}: sha256 does not match lists.json')
    text = raw.decode('utf-8')
    lines = preprocess(entry['title'], text.splitlines())
    own_scriptlets = (entry['title'].startswith('Brave ') or
                      entry.get('source') == 'bone')
    joined.append(SECTION_MARKER + entry['id'])
    if entry.get('documents'):
      documents.append(SECTION_MARKER + entry['id'])
    rules = 0
    for line in lines:
      if not line or line.startswith('!') or line.startswith('[Adblock'):
        continue
      if not own_scriptlets and '+js(brave-' in line:
        continue
      joined.append(line)
      rules += 1
      if entry.get('documents'):
        documents.append(line)
    for url in entry.get('update_urls', []):
      # Lists can run scriptlets in pages; the updater refuses anything else.
      if not url.startswith('https://'):
        sys.exit(f'{entry["id"]}: update URL is not HTTPS: {url}')
    catalog.append({
        'id': entry['id'],
        'update_urls': entry.get('update_urls', []),
        'trusted': entry.get('trusted', True),
        'documents': bool(entry.get('documents')),
        'own_scriptlets': own_scriptlets,
        'expires_hours': expires_hours(text),
        'rules': rules,
        'sha256': entry['sha256'],
    })

  if args.text_output:
    with open(args.text_output, 'wb') as f:
      f.write(('\n'.join(joined) + '\n').encode('utf-8'))
  write_asset(args.brotli, joined, args.output)
  if args.documents_output:
    write_asset(args.brotli, documents, args.documents_output)
  if args.catalog_output:
    write_catalog(manifest, catalog, args.catalog_output)
  return 0


if __name__ == '__main__':
  sys.exit(main())
