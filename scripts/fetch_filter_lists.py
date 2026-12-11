#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be found in
# the LICENSE file.
"""Refresh the filter lists and scriptlet resources baked into the APK.

Lists (src/adblock/data/lists/): every list in src/adblock/data/lists.json from
Brave's list mirror (github.com/brave/adblock-lists-mirror, branch `lists`) at
one commit, so the set is a snapshot Brave validated and shipped, and every
file can be fetched again byte for byte from that commit.

Resources (src/adblock/data/resources/): the files Brave's crx-packager builds
its resources.json from, each repo pinned at one commit (manifest
src/adblock/data/resources.json):
  - uBlock Origin (gorhill/uBlock): src/js/resources/*.js (scriptlets, ES
    modules), src/js/redirect-resources.js (redirect index) and
    src/web_accessible_resources/* (redirect/neutered resources);
  - brave/adblock-resources: dist/resources.json (Brave's scriptlets).
Lists and scriptlets move together (new list rules use new scriptlets), so
both are refreshed by default.

The raw files are committed to the Bone repo; the build never touches the
network for them, and checks every file against the sha256 recorded here.

  fetch_filter_lists.py                       latest commits
  fetch_filter_lists.py --commit <sha>        a given list-mirror commit
  fetch_filter_lists.py --ubo-commit <sha> --brave-commit <sha>
  fetch_filter_lists.py --lists-only | --resources-only

Review the diff, then commit.
"""

import argparse
import datetime
import hashlib
import json
import os
import shutil
import subprocess
import sys
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, 'src/adblock/data')
MANIFEST = os.path.join(DATA, 'lists.json')
RESOURCES_MANIFEST = os.path.join(DATA, 'resources.json')
RESOURCES_DIR = os.path.join(DATA, 'resources')
MIRROR = 'brave/adblock-lists-mirror'


def github_api(path):
  # `gh` if available (authenticated, higher rate limit), else the public API.
  try:
    out = subprocess.run(['gh', 'api', path], check=True, capture_output=True,
                         text=True)
    return json.loads(out.stdout)
  except (OSError, subprocess.CalledProcessError):
    url = f'https://api.github.com/{path}'
    with urllib.request.urlopen(url, timeout=60) as response:
      return json.load(response)


def latest_commit(repo, branch):
  return github_api(f'repos/{repo}/branches/{branch}')['commit']['sha']


def commit_date(repo, sha):
  return github_api(f'repos/{repo}/commits/{sha}')['commit']['committer']['date']


def download(url):
  with urllib.request.urlopen(url, timeout=120) as response:
    return response.read()


def now():
  return datetime.datetime.now(
      datetime.timezone.utc).strftime('%Y-%m-%dT%H:%MZ')


def mirror_url(commit, source_url):
  # Brave's crx-packager names mirrored files by the md5 of the source URL.
  name = hashlib.md5(source_url.encode()).hexdigest()
  return (f'https://raw.githubusercontent.com/{MIRROR}/{commit}/lists/'
          f'{name}.txt')


def fetch_lists(commit):
  manifest = json.load(open(MANIFEST, encoding='utf-8'))
  commit = commit or latest_commit(MIRROR, 'lists')
  os.makedirs(os.path.join(DATA, 'lists'), exist_ok=True)
  for entry in manifest['lists']:
    if entry.get('source') == 'bone':
      continue  # Bone's own, hand-written list (lists/bone.txt).
    if entry.get('source') == 'upstream':
      data = download(entry['url'])  # Not in Brave's mirror.
    else:
      data = download(mirror_url(commit, entry['url']))
    data.decode('utf-8')  # Lists must be UTF-8; fail loudly otherwise.
    with open(os.path.join(DATA, 'lists', entry['id'] + '.txt'), 'wb') as f:
      f.write(data)
    entry['sha256'] = hashlib.sha256(data).hexdigest()
    entry['bytes'] = len(data)
    print(f'{entry["id"]:24} {len(data):>9} bytes')

  known = {e['id'] + '.txt' for e in manifest['lists']}
  for name in os.listdir(os.path.join(DATA, 'lists')):
    if name not in known:
      os.remove(os.path.join(DATA, 'lists', name))
      print(f'removed stale {name}')

  manifest['mirror_commit'] = commit
  manifest['mirror_commit_date'] = commit_date(MIRROR, commit)
  manifest['fetched'] = now()
  with open(MANIFEST, 'w', encoding='utf-8') as f:
    json.dump(manifest, f, indent=2)
    f.write('\n')
  print(f'lists: mirror commit {commit}')


def list_dir(repo, commit, path):
  """Regular files directly in `path` of `repo` at `commit`."""
  return sorted(e['path'] for e in github_api(
      f'repos/{repo}/contents/{path}?ref={commit}') if e['type'] == 'file')


def fetch_resources(ubo_commit, brave_commit):
  manifest = json.load(open(RESOURCES_MANIFEST, encoding='utf-8'))
  commits = {}
  for source in manifest['sources']:
    repo = source['repo']
    commit = {'ubo': ubo_commit, 'brave': brave_commit}[source['id']]
    commit = commit or latest_commit(repo, source['branch'])
    commits[source['id']] = commit
    paths = list(source['fixed_files'])
    for directory in source.get('directories', []):
      paths += list_dir(repo, commit, directory)
    dest = os.path.join(RESOURCES_DIR, source['id'])
    if os.path.isdir(dest):
      shutil.rmtree(dest)
    files = []
    for path in sorted(set(paths)):
      data = download(
          f'https://raw.githubusercontent.com/{repo}/{commit}/{path}')
      out = os.path.join(dest, path)
      os.makedirs(os.path.dirname(out), exist_ok=True)
      with open(out, 'wb') as f:
        f.write(data)
      files.append({'path': path, 'sha256': hashlib.sha256(data).hexdigest()})
    source['commit'] = commit
    source['commit_date'] = commit_date(repo, commit)
    source['files'] = files
    print(f'resources: {repo} {commit} ({len(files)} files)')
  manifest['fetched'] = now()
  with open(RESOURCES_MANIFEST, 'w', encoding='utf-8') as f:
    json.dump(manifest, f, indent=2)
    f.write('\n')


def main():
  parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
  parser.add_argument('--commit', help='list mirror commit (default: latest)')
  parser.add_argument('--ubo-commit', help='gorhill/uBlock commit')
  parser.add_argument('--brave-commit', help='brave/adblock-resources commit')
  only = parser.add_mutually_exclusive_group()
  only.add_argument('--lists-only', action='store_true')
  only.add_argument('--resources-only', action='store_true')
  args = parser.parse_args()

  if not args.resources_only:
    fetch_lists(args.commit)
  if not args.lists_only:
    fetch_resources(args.ubo_commit, args.brave_commit)
  return 0


if __name__ == '__main__':
  sys.exit(main())
