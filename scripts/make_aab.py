#!/usr/bin/env python3
"""Turn Bone's Play-variant APK into a signed Android App Bundle for Google Play.

Play takes only bundles for new apps. Building Chromium's own bundle target would
mean feature modules and more upstream patches, so the tested APK is repacked as a
one-module bundle with every split turned off: devices get the same files CI built.

  scripts/make_aab.py bone-arm64-v8a.apk bone.aab \\
      --aapt2 PATH --bundletool bundletool.jar [--keystore upload.jks --alias upload]

The keystore password is read from $BONE_UPLOAD_STORE_PASSWORD. Without --keystore
the bundle is left unsigned. Needs java and jarsigner on PATH.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

# Play reviews each of these by hand, and the Play build uses none of them: the first is for the self-updater, the rest
# for Chromium features that are off by default (AndroidEnableBackgroundMediaCapturing, UserMediaScreenCapturing).
DROP_PERMISSIONS = {
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.FOREGROUND_SERVICE_CAMERA",
    "android.permission.FOREGROUND_SERVICE_MICROPHONE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
}
UPDATER_MARKER = b"api.github.com/repos/tnfssc/bone/releases"


def read_varint(b: bytes, i: int) -> tuple[int, int]:
    n = shift = 0
    while True:
        c = b[i]
        i += 1
        n |= (c & 0x7F) << shift
        if c < 0x80:
            return n, i
        shift += 7


def varint(n: int) -> bytes:
    out = bytearray()
    while n > 0x7F:
        out.append(n & 0x7F | 0x80)
        n >>= 7
    out.append(n)
    return bytes(out)


def fields(b: bytes):
    """Yield (field number, payload or None, raw bytes) of one protobuf message."""
    i = 0
    while i < len(b):
        start = i
        tag, i = read_varint(b, i)
        payload = None
        kind = tag & 7
        if kind == 0:
            _, i = read_varint(b, i)
        elif kind == 1:
            i += 8
        elif kind == 2:
            n, i = read_varint(b, i)
            payload = b[i : i + n]
            i += n
        elif kind == 5:
            i += 4
        else:
            raise ValueError(f"unexpected protobuf wire type {kind}")
        yield tag >> 3, payload, b[start:i]


def permission_of(node: bytes) -> str | None:
    """Name of a <uses-permission*> XmlNode (aapt2 Resources.proto), else None."""
    element = next((p for f, p, _ in fields(node) if f == 1), None)
    if element is None:
        return None
    tag = next((p for f, p, _ in fields(element) if f == 3), b"")
    if not tag.startswith(b"uses-permission"):
        return None
    for f, attr, _ in fields(element):
        if f == 4:
            a = {n: p for n, p, _ in fields(attr)}
            if a.get(2) == b"name":
                return a[3].decode()
    return None


def drop_permissions(manifest: bytes) -> tuple[bytes, set[str]]:
    dropped: set[str] = set()
    out = b""
    for f, payload, raw in fields(manifest):
        if f != 1:
            out += raw
            continue
        element = b""
        for ef, child, eraw in fields(payload):
            name = permission_of(child) if ef == 5 else None
            if name in DROP_PERMISSIONS:
                dropped.add(name)
            else:
                element += eraw
        out += b"\x0a" + varint(len(element)) + element
    return out, dropped


def set_version_code(manifest: bytes, old: int, new: int) -> bytes:
    """Swap the code in place. aapt2 stores it once, as a varint; equal length keeps every message size valid."""
    a, b = varint(old), varint(new)
    if len(a) != len(b) or manifest.count(a) != 1:
        raise SystemExit(f"cannot change versionCode {old} to {new}")
    return manifest.replace(a, b)


def module_path(name: str) -> str | None:
    if name.startswith("META-INF/") and re.search(r"\.(SF|RSA|DSA|EC)$|MANIFEST\.MF$", name):
        return None
    if name == "AndroidManifest.xml":
        return "manifest/AndroidManifest.xml"
    if name == "resources.pb" or name.startswith(("res/", "lib/", "assets/")):
        return name
    if name.endswith(".dex") and "/" not in name:
        return f"dex/{name}"
    return f"root/{name}"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("apk", type=Path)
    ap.add_argument("aab", type=Path)
    ap.add_argument("--aapt2", required=True)
    ap.add_argument("--bundletool", required=True)
    ap.add_argument("--keystore", type=Path)
    ap.add_argument("--alias", default="upload")
    ap.add_argument("--version-code", type=int, nargs=2, metavar=("OLD", "NEW"), help="Repack a build Play already has")
    ap.add_argument("--allow-updater", action="store_true", help="Trial runs on a GitHub APK only")
    args = ap.parse_args()

    with zipfile.ZipFile(args.apk) as z:
        has_updater = any(UPDATER_MARKER in z.read(n) for n in z.namelist() if n.endswith(".dex"))
        # Chromium maps these straight from the APK, so they must stay uncompressed.
        stored = [i.filename for i in z.infolist()
                  if i.compress_type == zipfile.ZIP_STORED and i.filename.startswith(("assets/", "res/"))]
    if has_updater and not args.allow_updater:
        raise SystemExit("APK contains the GitHub self-updater; Play forbids it. Build with BONE_PLAY_BUILD=true.")

    with tempfile.TemporaryDirectory() as t:
        tmp = Path(t)
        subprocess.run([args.aapt2, "convert", "--output-format", "proto", "-o", tmp / "proto.apk", args.apk], check=True)
        with zipfile.ZipFile(tmp / "proto.apk") as src, zipfile.ZipFile(tmp / "base.zip", "w", zipfile.ZIP_DEFLATED) as dst:
            for info in src.infolist():
                target = module_path(info.filename)
                if target is None or info.is_dir():
                    continue
                data = src.read(info)
                if info.filename == "AndroidManifest.xml":
                    data, dropped = drop_permissions(data)
                    if args.version_code:
                        data = set_version_code(data, *args.version_code)
                    print("dropped permissions:", ", ".join(sorted(dropped)) or "none")
                dst.writestr(target, data)

        off = [{"value": d, "negate": True} for d in ("ABI", "SCREEN_DENSITY", "LANGUAGE")]
        config = {
            "optimizations": {
                "splitsConfig": {"splitDimension": off},
                # Bone ships compressed libraries (extractNativeLibs=true).
                "uncompressNativeLibraries": {"enabled": False},
            },
            "compression": {"uncompressedGlob": [re.sub(r"([\[\]{}*?\\])", r"\\\1", s) for s in stored]},
        }
        (tmp / "config.json").write_text(json.dumps(config))
        args.aab.unlink(missing_ok=True)
        subprocess.run(["java", "-jar", args.bundletool, "build-bundle", f"--modules={tmp / 'base.zip'}",
                        f"--config={tmp / 'config.json'}", f"--output={args.aab}"], check=True)

    if args.keystore:
        subprocess.run(["jarsigner", "-sigalg", "SHA256withRSA", "-digestalg", "SHA-256",
                        "-keystore", args.keystore, "-storepass:env", "BONE_UPLOAD_STORE_PASSWORD",
                        args.aab, args.alias], check=True, stdout=subprocess.DEVNULL)
    subprocess.run(["java", "-jar", args.bundletool, "validate", f"--bundle={args.aab}"],
                   check=True, stdout=subprocess.DEVNULL)
    print(f"{args.aab}: {args.aab.stat().st_size / 1e6:.0f} MB, {'signed' if args.keystore else 'UNSIGNED'}")


if __name__ == "__main__":
    main()
