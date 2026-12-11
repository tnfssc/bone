#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be found in
# the LICENSE file.
"""Incrementally updates an unpacked Chromium source tree from one release tag
to another using chromium.googlesource.com (Gitiles), without needing .git.

  update_chromium_incremental.py <old_version> <new_version> [--dry-run] [--touched-out FILE]

Works for any Chromium version bump where:
  - old_version is a direct ancestor of new_version (no diverged branches);
  - <= MAX_COMMITS (200) linear commits and <= MAX_FILES (300) unique paths;
  - no DEPS, submodule (gitlink), symlink, or third_party/rust changes.

Only modified/added/deleted files are touched, preserving mtimes on every
untouched file so siso reuses out/ci-arm64 and rebuilds in ~20-40 min instead
of a 7.5 h full compile. Also refreshes .branding-pristine/ for any touched
branding-owned files and updates build/util/LASTCHANGE{,.committime}.

Exits 0 on success, 3 when a full fetch is required (safe fallback).
"""

import argparse
import base64
import datetime
import json
import os
import pathlib
import subprocess
import sys
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
SRC = ROOT / 'chromium' / 'src'
PRISTINE = ROOT / '.branding-pristine'
GITILES = 'https://chromium.googlesource.com/chromium/src'

MAX_COMMITS = 200
MAX_FILES = 300
FETCH_ATTEMPTS = 5

MODE_GITLINK = 0o160000  # 57344
MODE_SYMLINK = 0o120000  # 40960
MODE_EXEC = 0o100755     # 33261


def gitiles_get(path, binary=False):
  url = GITILES + path
  req = urllib.request.Request(url, headers={'User-Agent': 'bone-ci'})
  for attempt in range(FETCH_ATTEMPTS):
    try:
      with urllib.request.urlopen(req, timeout=60) as resp:
        data = resp.read()
        return data if binary else data.decode('utf-8')
    except urllib.error.HTTPError as e:
      if e.code == 404:
        return None
      if attempt == FETCH_ATTEMPTS - 1:
        raise
      time.sleep(5 * 2**attempt)
    except (urllib.error.URLError, OSError) as e:
      if attempt == FETCH_ATTEMPTS - 1:
        raise
      print('gitiles %s: %s; retrying' % (path, e), file=sys.stderr)
      time.sleep(5 * 2**attempt)
  return None


def gitiles_json(path):
  raw = gitiles_get(path)
  if raw is None:
    return None
  # Gitiles prefixes JSON with ")]}'\n"
  if raw.startswith(")]}'"):
    raw = raw.split('\n', 1)[1]
  return json.loads(raw)


def resolve_tag(version):
  info = gitiles_json('/+/refs/tags/%s?format=JSON' % version)
  if not info or 'commit' not in info:
    return None
  return info


def parse_gitiles_time(time_str):
  """Parses Gitiles commit timestamp like 'Thu Dec 10 18:22:11 2026' or with tz."""
  for fmt in ('%a %b %d %H:%M:%S %Y %z', '%a %b %d %H:%M:%S %Y'):
    try:
      dt = datetime.datetime.strptime(time_str.strip(), fmt)
      if dt.tzinfo is None:
        dt = dt.replace(tzinfo=datetime.timezone.utc)
      return int(dt.timestamp()), dt.year
    except ValueError:
      continue
  now = datetime.datetime.now(datetime.timezone.utc)
  return int(now.timestamp()), now.year


def is_unsafe_path(path):
  if not path:
    return False
  base = os.path.basename(path)
  if base == 'DEPS' or path == 'DEPS' or path.startswith('third_party/rust/'):
    return True
  return False


def branded_files():
  out = subprocess.run(
      [str(ROOT / 'scripts/apply_branding.sh'), '--list'],
      cwd=ROOT,
      capture_output=True,
      text=True,
      check=True,
  ).stdout
  return {line.strip() for line in out.splitlines() if line.strip()}


def collect_changes(old_sha, new_sha):
  """Returns (writes: dict[path, mode], deletes: set[path], reason_if_unsafe)."""
  # Ensure old_sha is an ancestor of new_sha (no commits in new..old).
  rev = gitiles_json('/+log/%s..%s?format=JSON&n=1' % (new_sha, old_sha))
  if rev is None:
    return None, None, 'could not query reverse log'
  if rev.get('log'):
    return None, None, 'old tag %s is not an ancestor of %s' % (
        old_sha[:10],
        new_sha[:10],
    )

  data = gitiles_json(
      '/+log/%s..%s?format=JSON&name-status=1&n=%d'
      % (old_sha, new_sha, MAX_COMMITS + 1)
  )
  if data is None:
    return None, None, 'could not query commit log'
  commits = data.get('log') or []
  if len(commits) > MAX_COMMITS or data.get('next'):
    return None, None, 'more than %d commits between tags' % MAX_COMMITS

  print('Upstream diff: %d commit(s) (%s..%s)' % (
      len(commits), old_sha[:10], new_sha[:10]
  ))

  # Replay oldest -> newest so final state of each touched path is exact.
  final_state = {}  # path -> ('write', mode) | ('delete', None)
  for commit in reversed(commits):
    if len(commit.get('parents') or []) > 1:
      return None, None, 'merge commit %s in range' % commit['commit'][:10]
    for diff in commit.get('tree_diff') or []:
      dtype = diff.get('type', '')
      old_p = diff.get('old_path') or ''
      new_p = diff.get('new_path') or ''
      old_m = diff.get('old_mode') or 0
      new_m = diff.get('new_mode') or 0

      if old_m in (MODE_GITLINK, MODE_SYMLINK) or new_m in (
          MODE_GITLINK,
          MODE_SYMLINK,
      ):
        return None, None, 'submodule/symlink change at %s' % (new_p or old_p)
      if is_unsafe_path(old_p) or is_unsafe_path(new_p):
        return None, None, 'DEPS or third_party/rust change at %s' % (
            new_p or old_p
        )

      if dtype in ('add', 'modify', 'copy'):
        final_state[new_p] = ('write', new_m)
      elif dtype == 'delete':
        final_state[old_p] = ('delete', None)
      elif dtype == 'rename':
        if old_p:
          final_state[old_p] = ('delete', None)
        if new_p:
          final_state[new_p] = ('write', new_m)
      else:
        return None, None, 'unknown diff type %r at %s' % (dtype, new_p or old_p)

  if len(final_state) > MAX_FILES:
    return None, None, 'more than %d unique files changed (%d)' % (
        MAX_FILES,
        len(final_state),
    )

  writes = {p: m for p, (op, m) in final_state.items() if op == 'write'}
  deletes = {p for p, (op, _) in final_state.items() if op == 'delete'}
  return writes, deletes, None


def fetch_file_bytes(commit, rel_path):
  raw = gitiles_get('/+/%s/%s?format=TEXT' % (commit, rel_path))
  if raw is None:
    return None
  return base64.b64decode(raw)


def update_lastchange(new_version, new_info):
  lc_dir = SRC / 'build' / 'util'
  if not lc_dir.is_dir():
    return
  commit = new_info['commit']
  committer_time = (new_info.get('committer') or {}).get('time', '')
  epoch, year = parse_gitiles_time(committer_time)
  lc_text = 'LASTCHANGE=%s-refs/tags/%s\nLASTCHANGE_YEAR=%d\n' % (
      commit,
      new_version,
      year,
  )
  lc_path = lc_dir / 'LASTCHANGE'
  if not lc_path.exists() or lc_path.read_text() != lc_text:
    lc_path.write_text(lc_text)
  ct_path = lc_dir / 'LASTCHANGE.committime'
  ct_text = str(epoch)
  if not ct_path.exists() or ct_path.read_text().strip() != ct_text:
    ct_path.write_text(ct_text)


def main(argv=None):
  parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
  parser.add_argument('old_version')
  parser.add_argument('new_version')
  parser.add_argument('--dry-run', action='store_true')
  parser.add_argument('--touched-out', default='', help='Write touched paths here')
  parser.add_argument('--branded-flag', default='', help='Write 1 if branded file touched')
  args = parser.parse_args(argv)

  if args.old_version == args.new_version:
    return 0

  try:
    old_info = resolve_tag(args.old_version)
    new_info = resolve_tag(args.new_version)
  except Exception as e:  # pylint: disable=broad-except
    print('Gitiles resolution failed: %s' % e, file=sys.stderr)
    return 3

  if not old_info or not new_info:
    print('Could not resolve Chromium tags %s / %s' % (
        args.old_version, args.new_version
    ), file=sys.stderr)
    return 3

  old_sha = old_info['commit']
  new_sha = new_info['commit']
  if old_sha == new_sha:
    print('Tags %s and %s point to the same commit %s' % (
        args.old_version, args.new_version, new_sha[:10]
    ))
    return 0

  try:
    writes, deletes, reason = collect_changes(old_sha, new_sha)
  except Exception as e:  # pylint: disable=broad-except
    print('Gitiles log query failed: %s' % e, file=sys.stderr)
    return 3

  if reason:
    print('Incremental Chromium update not safe (%s): falling back to full fetch' % reason,
          file=sys.stderr)
    return 3

  print('Applying %d updated/added file(s), %d deletion(s)' % (
      len(writes), len(deletes)
  ))
  branded = branded_files()
  touched_branded = False
  all_touched = sorted(set(writes) | deletes)

  if args.dry_run:
    for p in all_touched:
      op = 'DELETE' if p in deletes else 'WRITE'
      tag = ' [branded]' if p in branded else ''
      print('  %s %s%s' % (op, p, tag))
    return 0

  # Fetch all file contents into memory first so a transient fetch error
  # doesn't leave a half-updated tree.
  fetched = {}
  for rel in sorted(writes):
    try:
      data = fetch_file_bytes(new_sha, rel)
    except Exception as e:  # pylint: disable=broad-except
      print('Failed to fetch %s@%s: %s' % (rel, new_sha[:10], e), file=sys.stderr)
      return 3
    if data is None:
      print('Missing %s@%s on Gitiles' % (rel, new_sha[:10]), file=sys.stderr)
      return 3
    fetched[rel] = data

  for rel in sorted(deletes):
    target = SRC / rel
    if target.exists() or target.is_symlink():
      target.unlink()
      print('  deleted %s' % rel)
    if rel in branded:
      touched_branded = True
      pfile = PRISTINE / rel
      if pfile.exists():
        pfile.unlink()

  for rel, data in fetched.items():
    target = SRC / rel
    target.parent.mkdir(parents=True, exist_ok=True)
    # Only rewrite if bytes differ so mtimes stay intact on no-ops.
    if not target.exists() or target.read_bytes() != data:
      target.write_bytes(data)
      if writes[rel] == MODE_EXEC:
        os.chmod(target, 0o755)
      print('  updated %s' % rel)
    if rel in branded:
      touched_branded = True
      pfile = PRISTINE / rel
      pfile.parent.mkdir(parents=True, exist_ok=True)
      pfile.write_bytes(data)

  update_lastchange(args.new_version, new_info)

  if args.touched_out:
    pathlib.Path(args.touched_out).write_text('\n'.join(all_touched) + ('\n' if all_touched else ''))
  if args.branded_flag:
    pathlib.Path(args.branded_flag).write_text('1' if touched_branded else '0')

  return 0


if __name__ == '__main__':
  sys.exit(main())
