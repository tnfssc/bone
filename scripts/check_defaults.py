#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be found in
# the LICENSE file.
"""Checks that every feature and feature param Bone sets still exists upstream.

BoneDefaults.java names features as ChromeFeatureList constants or as plain
strings, and params as strings. The compiler checks the constants exist, not
that the native feature behind a name (or a param) is still there: a renamed
or removed feature is silently ignored by --enable-features/--disable-features.
Run after scripts/sync.sh (which calls it) and before a build; exits non-zero
listing what is gone.

  check_defaults.py          check, print a line per missing name
  check_defaults.py --list   print what would be checked
"""

import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / 'chromium' / 'src'
DEFAULTS = ROOT / 'src/android/java/src/org/chromium/bone/BoneDefaults.java'
FEATURE_LIST = (SRC / 'chrome/browser/flags/android/java/src/org/chromium/'
                'chrome/browser/flags/ChromeFeatureList.java')


def strip_comments(java):
  java = re.sub(r'/\*.*?\*/', '', java, flags=re.S)
  return re.sub(r'//[^\n]*', '', java)


def block(java, name):
  """The body of `static final ... NAME = { ... };`."""
  match = re.search(r'\b' + name + r'\s*=\s*\{(.*?)\n\s*\};', java, re.S)
  if not match:
    sys.exit(f'{DEFAULTS.name}: {name} not found')
  return match.group(1)


def constants():
  text = FEATURE_LIST.read_text()
  return dict(
      re.findall(r'static final String (\w+)\s*=\s*"([^"]+)"\s*;', text))


def resolve(token, table):
  token = token.strip()
  if token.startswith('"'):
    return token.strip('"')
  name = token.split('.')[-1]
  if name not in table:
    sys.exit(f'ChromeFeatureList.{name} not found in {FEATURE_LIST}')
  return table[name]


def feature_args(text, start):
  """The text inside the parentheses opened just before `start`."""
  depth = 1
  i = start
  while depth and i < len(text):
    if text[i] == '(':
      depth += 1
    elif text[i] == ')':
      depth -= 1
    i += 1
  return text[start:i - 1]


def wanted():
  java = strip_comments(DEFAULTS.read_text())
  table = constants()
  feature = r'(ChromeFeatureList\.\w+|"[^"]+")'
  features = []
  params = []
  enabled = block(java, 'ENABLED_FEATURES')
  for match in re.finditer(r'new Feature\(', enabled):
    args = feature_args(enabled, match.end())
    first = re.match(r'\s*' + feature, args)
    if not first:
      sys.exit(f'cannot read feature in: new Feature({args})')
    name = resolve(first.group(1), table)
    features.append(name)
    for param in re.findall(r'value\(\s*"([^"]+)"', args):
      params.append((name, param))
  for token in re.findall(feature, block(java, 'DISABLED_FEATURES')):
    features.append(resolve(token, table))
  return features, params


def git_grep(*args):
  cmd = ['git', '-C', str(SRC), 'grep']
  env = None
  if not (SRC / '.git').exists():
    cmd.append('--no-index')
    env = dict(os.environ, GIT_CEILING_DIRECTORIES=str(ROOT))
  cmd += ['-I', *args]
  result = subprocess.run(cmd, capture_output=True, text=True, env=env)
  if result.returncode not in (0, 1):
    sys.exit(f'git grep failed: {result.stderr.strip()}')
  return result.stdout


NON_TEST = [':!*test*', ':!*Test*', ':!*/junit/*', ':!*/javatests/*', ':!out/*', ':!bone/*']


def declared_features():
  """Every feature name declared with BASE_FEATURE in non-test C++.

  BASE_FEATURE(kName, default) names the feature after the identifier;
  BASE_FEATURE(kAnything, "Name", default) after the string, which can be on
  the next line.
  """
  out = git_grep('-h', '-A2', '-E', r'BASE_FEATURE\(', '--', '*.cc', '*.h',
                 '*.mm', *NON_TEST)
  names = set()
  for chunk in re.split(r'(?=BASE_FEATURE\()', out):
    match = re.match(r'BASE_FEATURE\(\s*(k\w+)\s*,\s*("([^"]+)")?', chunk,
                     re.S)
    if not match:
      continue
    names.add(match.group(3) if match.group(3) else match.group(1)[1:])
  return names


def found_literals(literals):
  """Which of the string literals occur in non-test C++ or Java."""
  if not literals:
    return set()
  args = ['-h', '-o', '-F']
  for literal in literals:
    args += ['-e', f'"{literal}"']
  out = git_grep(*args, '--', '*.cc', '*.h', '*.java', *NON_TEST)
  return {line.strip().strip('"') for line in out.splitlines()}


def main():
  features, params = wanted()
  if '--list' in sys.argv[1:]:
    for name in features:
      print(f'feature {name}')
    for name, param in params:
      print(f'param   {name}:{param}')
    return
  declared = declared_features()
  literals = found_literals(sorted({param for _, param in params}))
  missing = [f'feature {name}' for name in features if name not in declared]
  missing += [
      f'param   {name}:{param}' for name, param in params
      if param not in literals
  ]
  if missing:
    sys.exit('BoneDefaults names what upstream no longer has:\n  ' +
             '\n  '.join(missing))
  print(f'DEFAULTS_OK {len(features)} features, {len(params)} params')


if __name__ == '__main__':
  main()
