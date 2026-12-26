#!/usr/bin/env python3
"""Verify Bone's compiled Java bytecode stays Android API 31+ safe.

Bone compiles with android_static_analysis = "off" on free 16 GB CI runners,
and pure-Java / JDK 21+ stdlib calls (e.g. Files.writeString, URLDecoder.decode
with Charset, ByteArrayOutputStream.toString(Charset)) can otherwise slip in and
crash at runtime on API 31 devices (including HarmonyOS 4.x).

Scans all compiled org/chromium/bone/**/*.class files in a Chromium out dir
against Chromium's bundled Android SDK api-versions.xml.

Usage:
  python3 scripts/ci/check_api_compat.py chromium/src/out/ci-arm64 --min-sdk 31
"""

import argparse
import glob
import os
import pathlib
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

PLATFORM_PREFIXES = (
    "android/",
    "java/",
    "javax/",
    "dalvik/",
    "org/json/",
    "org/w3c/",
    "org/xml/",
    "org/xmlpull/",
)

# D8/R8 automatically desugars Java records & switch MatchException when --min-api=31.
DESUGARED_CLASSES = {
    "java/lang/Record",
    "java/lang/MatchException",
}

ABSTRACT_SB_METHODS = {
    "append", "appendCodePoint", "capacity", "charAt", "chars", "codePointAt",
    "codePointBefore", "codePointCount", "codePoints", "delete", "deleteCharAt",
    "ensureCapacity", "getChars", "indexOf", "insert", "lastIndexOf", "length",
    "offsetByCodePoints", "replace", "reverse", "setCharAt", "setLength",
    "subSequence", "substring", "toString", "trimToSize",
}

# Explicit SDK_INT-guarded / @RequiresApi(33+) Android API > 31 usages in org/chromium/bone/.
GUARDED_BONE_CALLS = {
    # BoneUiKit$Api33Back: @RequiresApi(33), only entered when SDK_INT >= TIRAMISU
    ("org/chromium/bone/ui/BoneUiKit$Api33Back", "android/window/OnBackInvokedDispatcher", None),
    ("org/chromium/bone/ui/BoneUiKit$Api33Back", "android/app/Activity", "getOnBackInvokedDispatcher"),
    ("org/chromium/bone/ui/BoneUiKit$Api33Back", "android/app/Dialog", "getOnBackInvokedDispatcher"),
    # BoneUpdater: guarded by SDK_INT >= TIRAMISU
    ("org/chromium/bone/update/BoneUpdater", "android/content/Intent", "getParcelableExtra"),
}


def find_api_xml(root: pathlib.Path) -> str:
    pattern = str(root / "chromium/src/third_party/android_sdk/public/platforms/android-*/data/api-versions.xml")
    matches = sorted(glob.glob(pattern))
    if not matches:
        raise SystemExit(f"api-versions.xml not found matching {pattern}")
    return matches[-1]


def find_javap(root: pathlib.Path) -> str:
    cand = root / "chromium/src/third_party/jdk/current/bin/javap"
    if cand.is_file():
        return str(cand)
    found = shutil.which("javap")
    if found:
        return found
    raise SystemExit("javap not found")


def load_api_versions(api_xml: str):
    root = ET.parse(api_xml).getroot()
    api_major = lambda v: int(v.split(".")[0])
    class_since, class_parents, member_since = {}, {}, {}
    for cls in root.findall("class"):
        cname = cls.attrib["name"]
        cs = api_major(cls.attrib.get("since", "1"))
        class_since[cname] = cs
        class_parents[cname] = (
            [e.attrib["name"] for e in cls.findall("extends")]
            + [i.attrib["name"] for i in cls.findall("implements")]
        )
        for m in cls.findall("method"):
            mname, mdesc = m.attrib["name"].split("(", 1)
            member_since[(cname, mname, "(" + mdesc)] = api_major(m.attrib.get("since", str(cs)))
        for f in cls.findall("field"):
            member_since[(cname, f.attrib["name"], None)] = api_major(f.attrib.get("since", str(cs)))
    return class_since, class_parents, member_since


def lookup_member(cls, mem, desc, class_parents, member_since):
    seen, q = set(), [cls]
    while q:
        c = q.pop(0)
        if c in seen:
            continue
        seen.add(c)
        if (c, mem, desc) in member_since:
            return c, member_since[(c, mem, desc)]
        q.extend(class_parents.get(c, []))
    return None, None


def is_guarded(caller_cls: str, owner_cls: str, mem: str | None) -> bool:
    return (
        (caller_cls, owner_cls, mem) in GUARDED_BONE_CALLS
        or (caller_cls, owner_cls, None) in GUARDED_BONE_CALLS
    )


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("out_dir", help="Chromium build out directory (e.g. chromium/src/out/ci-arm64)")
    ap.add_argument("--min-sdk", type=int, default=31)
    args = ap.parse_args()

    repo_root = pathlib.Path(__file__).resolve().parents[2]
    api_xml = find_api_xml(repo_root)
    javap = find_javap(repo_root)
    class_since, class_parents, member_since = load_api_versions(api_xml)

    jars = []
    for p in sorted(glob.glob(os.path.join(args.out_dir, "obj", "**", "*.javac.jar"), recursive=True)):
        with zipfile.ZipFile(p) as z:
            bc = [n for n in z.namelist() if n.startswith("org/chromium/bone/") and n.endswith(".class")]
            if bc:
                jars.append((p, bc))

    if not jars:
        raise SystemExit(f"No compiled org/chromium/bone/*.class files found under {args.out_dir}/obj")

    cp_re = re.compile(r"// (?:Method|InterfaceMethod|Field|class)\s+(.+)$")
    cls_hdr_re = re.compile(r"\b(?:class|interface|enum)\s+([a-zA-Z0-9_.$]+)")
    findings = set()
    total_classes = 0

    for jar_path, bone_classes in jars:
        total_classes += len(bone_classes)
        cmd = [javap, "-c", "-p", "-cp", jar_path] + [c[:-6].replace("/", ".") for c in bone_classes]
        out = subprocess.check_output(cmd, text=True, stderr=subprocess.DEVNULL)
        cur_cls = ""
        for line in out.splitlines():
            if line and not line[0].isspace() and "{" in line:
                m = cls_hdr_re.search(line)
                if m:
                    cur_cls = m.group(1).replace(".", "/")
            m = cp_re.search(line)
            if not m:
                continue
            ref = m.group(1).strip()
            if ":" in ref:
                left, desc = ref.split(":", 1)
                if "." not in left:
                    continue
                cls, mem = left.rsplit(".", 1)
                cls, mem = cls.strip('"'), mem.strip('"')
                if cls.startswith("[") or cls in DESUGARED_CLASSES:
                    continue
                check_cls = "android/app/Activity" if (cls.endswith("Activity") and cls not in class_since) else cls
                if not check_cls.startswith(PLATFORM_PREFIXES):
                    continue
                if check_cls not in class_since:
                    findings.add((cur_cls, f"MISSING_CLASS {check_cls}.{mem}"))
                    continue
                if class_since[check_cls] > args.min_sdk and not is_guarded(cur_cls, check_cls, mem):
                    findings.add((cur_cls, f"CLASS {check_cls} (API {class_since[check_cls]} > {args.min_sdk})"))
                if desc.startswith("("):
                    owner, api = lookup_member(check_cls, mem, desc, class_parents, member_since)
                    if api is None:
                        if check_cls in ("java/lang/StringBuilder", "java/lang/StringBuffer") and mem in ABSTRACT_SB_METHODS:
                            continue
                        if check_cls != cls:
                            continue
                        findings.add((cur_cls, f"MISSING_METHOD {check_cls}.{mem}{desc}"))
                    elif api > args.min_sdk and not is_guarded(cur_cls, owner, mem):
                        findings.add((cur_cls, f"METHOD {owner}.{mem}{desc} (API {api} > {args.min_sdk})"))
                else:
                    owner, api = lookup_member(check_cls, mem, None, class_parents, member_since)
                    if api is None:
                        if check_cls != cls:
                            continue
                        findings.add((cur_cls, f"MISSING_FIELD {check_cls}.{mem}:{desc}"))
                    elif api > args.min_sdk and not is_guarded(cur_cls, owner, mem):
                        findings.add((cur_cls, f"FIELD {owner}.{mem} (API {api} > {args.min_sdk})"))
            else:
                cls = ref.strip('"')
                if cls.startswith("[") or cls in DESUGARED_CLASSES or not cls.startswith(PLATFORM_PREFIXES):
                    continue
                if cls not in class_since:
                    findings.add((cur_cls, f"MISSING_CLASS {cls}"))
                elif class_since[cls] > args.min_sdk and not is_guarded(cur_cls, cls, None):
                    findings.add((cur_cls, f"CLASS {cls} (API {class_since[cls]} > {args.min_sdk})"))

    if findings:
        print(f"ERROR: Found {len(findings)} unguarded API > {args.min_sdk} or missing platform reference(s):", file=sys.stderr)
        for caller, msg in sorted(findings):
            print(f"  {msg}\n    in {caller}", file=sys.stderr)
        return 1

    print(f"OK: {total_classes} Bone classes checked against {pathlib.Path(api_xml).parent.parent.name} (0 unguarded API > {args.min_sdk} or missing platform refs)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
