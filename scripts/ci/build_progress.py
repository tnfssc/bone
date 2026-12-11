#!/usr/bin/env python3
# Copyright 2026 The Bone Authors
# Use of this source code is governed by the MIT license that can be
# found in the LICENSE file.
"""Checks that a chained CI build slice resumes where the previous one stopped.

  build_progress.py record <build.log> <state file>
      Records remaining siso steps and $GITHUB_RUN_ID at slice deadline.

  build_progress.py check <build.log> <state file>
      Compares siso's current total against the previous slice's remaining
      steps. Exit 0: ok or nothing to compare. Exit 1: rebuilding finished
      work (fail fast). Exit 2: no progress line yet.
"""

import argparse
import os
import pathlib
import re
import sys

PROGRESS = re.compile(rb'^\[(\d+)/(\d+)\]', re.M)
REMAINING = re.compile(rb'(\d+) done, \d+ failed, (\d+) remaining')

RATIO = 1.25
SLACK = 1000


def last_progress(log):
  last = None
  for m in PROGRESS.finditer(log):
    last = m
  return (int(last[1]), int(last[2])) if last else None


def remaining(log):
  found = REMAINING.findall(log)
  if found:
    return int(found[-1][1])
  progress = last_progress(log)
  return progress[1] - progress[0] if progress else None


def read_state(text):
  state = {}
  for line in text.splitlines():
    key, sep, value = line.partition('=')
    if sep:
      state[key.strip()] = value.strip()
  return state


def too_many(total, previous):
  return total > previous * RATIO + SLACK


def record(log_path, state_path, run_id):
  left = remaining(pathlib.Path(log_path).read_bytes())
  if left is None:
    print(f'no siso progress in {log_path}; nothing recorded')
    return 0
  pathlib.Path(state_path).write_text(f'run={run_id}\nremaining={left}\n')
  print(f'recorded for the next job: {left} steps left')
  return 0


def check(log_path, state_path, run_id):
  state_file = pathlib.Path(state_path)
  if not state_file.is_file():
    print('resume check: no previous job to compare with')
    return 0
  state = read_state(state_file.read_text())
  if state.get('run') != run_id or not state.get('remaining', '').isdigit():
    print(f'resume check: out dir is from run {state.get("run")}, '
          'not this one; nothing to compare')
    return 0
  previous = int(state['remaining'])
  progress = last_progress(pathlib.Path(log_path).read_bytes())
  if progress is None:
    return 2
  done, total = progress
  if too_many(total, previous):
    print(f'::error::This build job has {total} steps to do ({done} done '
          f'so far), but the previous job left only {previous}: siso is '
          'rebuilding work an earlier job finished. See siso_explain in '
          'the logs artifact.')
    return 1
  print(f'resume check: {total} steps to do, previous job left '
        f'{previous}: ok')
  return 0


def main(argv):
  parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
  parser.add_argument('command', choices=('record', 'check'))
  parser.add_argument('log')
  parser.add_argument('state')
  args = parser.parse_args(argv)
  run_id = os.environ.get('GITHUB_RUN_ID', 'local')
  if args.command == 'record':
    return record(args.log, args.state, run_id)
  return check(args.log, args.state, run_id)


if __name__ == '__main__':
  sys.exit(main(sys.argv[1:]))
