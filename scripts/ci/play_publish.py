#!/usr/bin/env python3
"""Upload a signed bundle to a Google Play track through the Play Developer API.

    PLAY_ACCESS_TOKEN=... play_publish.py bone.aab --package page.sharath.bone --track alpha

Nothing reaches testers or review until the edit is committed, the last call. --dry-run validates and then deletes
the edit. Without a bundle it only checks that the token can open an edit, and lists the tracks. Standard library
only, so no third-party code runs next to the publishing token.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

API = os.environ.get("PLAY_API", "https://androidpublisher.googleapis.com")
NOTES_LIMIT = 500


def call(method: str, url: str, token: str, body: dict | Path | None = None) -> dict:
    headers = {"Authorization": f"Bearer {token}"}
    data = None
    if isinstance(body, Path):
        headers |= {"Content-Type": "application/octet-stream", "Content-Length": str(body.stat().st_size)}
        data = body.open("rb")
    elif body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data, headers, method=method), timeout=900) as r:
            text = r.read()
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {url.split('?')[0]}: {e.code}\n{e.read().decode(errors='replace')}") from None
    finally:
        if isinstance(body, Path):
            data.close()
    return json.loads(text) if text else {}


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("aab", type=Path, nargs="?", help="leave out to only check access")
    ap.add_argument("--package", required=True)
    ap.add_argument("--track", help="internal, alpha (closed testing), beta (open testing) or production")
    ap.add_argument("--status", choices=("completed", "draft"), default="completed")
    ap.add_argument("--name", help="release name shown in Play Console")
    ap.add_argument("--notes", type=Path, help="en-US release notes")
    ap.add_argument("--mapping", type=Path, help="R8 mapping, makes Java crash reports readable")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    if args.aab and not args.track:
        ap.error("--track is required with a bundle")

    token = os.environ["PLAY_ACCESS_TOKEN"]
    notes = args.notes.read_text().strip() if args.notes else ""
    if len(notes) > NOTES_LIMIT:
        raise SystemExit(f"release notes are {len(notes)} characters; Play allows {NOTES_LIMIT}")

    app = f"/androidpublisher/v3/applications/{args.package}/edits"
    edit = call("POST", API + app, token, {})["id"]
    committed = False
    try:
        if not args.aab:
            for track in call("GET", f"{API}{app}/{edit}/tracks", token).get("tracks", []):
                releases = [f"{r['status']} {','.join(r.get('versionCodes', []))}" for r in track.get("releases", [])]
                print(f"{track['track']}: {'; '.join(releases) or 'empty'}")
            return
        bundle = call("POST", f"{API}/upload{app}/{edit}/bundles?uploadType=media", token, args.aab)
        code = bundle["versionCode"]
        print(f"uploaded {args.aab.name}: versionCode {code}, sha256 {bundle['sha256']}")
        if args.mapping:
            call("POST", f"{API}/upload{app}/{edit}/apks/{code}/deobfuscationFiles/proguard?uploadType=media",
                 token, args.mapping)
            print("uploaded mapping")
        release = {"versionCodes": [str(code)], "status": args.status}
        if args.name:
            release["name"] = args.name
        if notes:
            release["releaseNotes"] = [{"language": "en-US", "text": notes}]
        call("PUT", f"{API}{app}/{edit}/tracks/{args.track}", token, {"track": args.track, "releases": [release]})
        call("POST", f"{API}{app}/{edit}:validate", token)
        if args.dry_run:
            print(f"dry run: {args.track} would get {code}")
            return
        call("POST", f"{API}{app}/{edit}:commit", token)
        committed = True
        print(f"{args.status} on {args.track}: {code}")
    finally:
        if not committed:
            try:
                call("DELETE", f"{API}{app}/{edit}", token)
            except SystemExit as e:
                print(f"could not delete edit {edit}: {e}", file=sys.stderr)


if __name__ == "__main__":
    main()
