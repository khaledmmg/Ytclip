#!/usr/bin/env python3
"""
Checks an Android APK before it is published. Standard library only.

  python3 tools/verify_apk.py app-debug.apk --gradle-file app/build.gradle.kts --require-tools

Always runs: file present, SHA-256, archive CRC, required entries, native ABI list, engine libraries
(the Rust engine, libytclip_engine.so, is mandatory; ffmpeg and aria2c are warnings), the classes the
shrinker has to leave alone (the zip classes the downloader creates by reflection, the engine bridge)
and the 16 KB page alignment of the native libraries.
Needs Android build-tools (aapt2 or aapt, apksigner): package id, version code and name, SDK levels,
permissions, launcher activity, and the signature. Use --require-tools in CI so those checks cannot be skipped.
An unsigned APK (a release build without a signing key) is reported as a warning; pass --require-signature
where the APK must be signed (a release that is going to be published).

Exit code 0 = every mandatory check passed. 1 = at least one failed.
"""
# Copyright (C) 2026 khaledmmg
#
# This file is part of YtClip.
# YtClip is free software: you can redistribute it and/or modify it under the terms of the
# GNU General Public License version 3, as published by the Free Software Foundation.
# It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.

import argparse
import glob
import hashlib
import io
import os
import re
import shutil
import struct
import subprocess
import sys
import zipfile
import zlib

REQUIRED_ENTRIES = ["AndroidManifest.xml", "classes.dex", "resources.arsc"]
ALLOWED_ABIS = {"arm64-v8a"}                      # build.gradle.kts: ndk { abiFilters += "arm64-v8a" }
ALLOWED_PERMISSIONS = {                           # AndroidManifest.xml
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.POST_NOTIFICATIONS",
}
ENGINE_LIBS = {"ffmpeg": "libffmpeg", "aria2c": "libaria2c"}   # warn if missing (names may differ by release)
RUST_ENGINE = "libytclip_engine.so"   # fail if missing: without it the app answers from its Kotlin fallback

# ---- what the shrinker (R8) has to leave alone ----------------------------------------------------

# commons-compress creates these by reflection (ExtraFieldUtils.register -> Class.newInstance()) the first
# time the download engine unzips its Python files. R8 removes constructors nothing calls, the registry
# then fails with "is not a concrete class", and the app dies at start-up with an ExceptionInInitializerError.
REFLECTIVE_CLASSES = ["org.apache.commons.compress.archivers.zip." + name for name in (
    "AsiExtraField", "X5455_ExtendedTimestamp", "X7875_NewUnix", "JarMarker", "UnicodePathExtraField",
    "UnicodeCommentExtraField", "Zip64ExtendedInformationExtraField", "X000A_NTFS", "X0014_X509Certificates",
    "X0015_CertificateIdForFile", "X0016_CertificateIdForCentralDirectory", "X0017_StrongEncryptionHeader",
    "X0019_EncryptionRecipientCertificateList",
)]

# The bridge to the Rust engine: the engine finds the private `call` by reflection, the native methods are
# looked up by name.
ENGINE_BRIDGE = "rustanything.YtclipEngineNative"
ENGINE_BRIDGE_NATIVES = 33          # `call`, `core` and one method per typed function (17 + 14)
ENGINE_CALL = ("call", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;")
ENGINE_CORE = ("core", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;")

# The download engine and the unzipper it calls.
LIBRARY_METHODS = {
    "com.yausername.youtubedl_android.YoutubeDL": [
        ("init", "(Landroid/content/Context;)V"),
        ("getInstance", "()Lcom/yausername/youtubedl_android/YoutubeDL;"),
    ],
    "com.yausername.youtubedl_common.utils.ZipUtils": [("unzip", "(Ljava/io/File;Ljava/io/File;)V")],
}

ACC_PUBLIC, ACC_NATIVE, ACC_ABSTRACT, ACC_INTERFACE = 0x1, 0x100, 0x400, 0x200


class Report:
    def __init__(self):
        self.rows, self.failed = [], 0

    def ok(self, name, detail=""):
        self.rows.append(("PASS", name, detail))

    def warn(self, name, detail=""):
        self.rows.append(("WARN", name, detail))

    def skip(self, name, detail=""):
        self.rows.append(("SKIP", name, detail))

    def fail(self, name, detail=""):
        self.rows.append(("FAIL", name, detail))
        self.failed += 1

    def show(self):
        print("| Result | Check | Detail |")
        print("|---|---|---|")
        for result, name, detail in self.rows:
            print(f"| {result} | {name} | {str(detail).replace('|', '/')} |")
        print()
        print("**All mandatory checks passed.**" if not self.failed
              else f"**{self.failed} mandatory check(s) failed.**")


def sha256_of(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_gradle(path):
    """Expected values, taken from the project's own build file (the single source of truth)."""
    text = open(path, encoding="utf-8").read()

    def grab(pattern):
        m = re.search(pattern, text)
        return m.group(1) if m else None

    return {
        "package": grab(r'applicationId\s*=\s*"([^"]+)"'),
        "version_code": grab(r"versionCode\s*=\s*(\d+)"),
        "version_name": grab(r'versionName\s*=\s*"([^"]+)"'),
        "min_sdk": grab(r"minSdk\s*=\s*(\d+)"),
        "target_sdk": grab(r"targetSdk\s*=\s*(\d+)"),
    }


def find_tool(*names):
    for name in names:
        path = shutil.which(name)
        if path:
            return path
    root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if root:
        for name in names:
            hits = sorted(glob.glob(os.path.join(root, "build-tools", "*", name)))
            if hits:
                return hits[-1]
    return None


def parse_badging(text):
    """Reads `aapt2 dump badging` output."""
    info = {"permissions": re.findall(r"^uses-permission: name='([^']+)'", text, re.M),
            "abis": []}
    m = re.search(r"^package: name='([^']*)' versionCode='([^']*)' versionName='([^']*)'", text, re.M)
    if m:
        info.update(package=m.group(1), version_code=m.group(2), version_name=m.group(3))
    for key, pattern in (("min_sdk", r"^sdkVersion:'(\d+)'"),
                         ("target_sdk", r"^targetSdkVersion:'(\d+)'"),
                         ("launcher", r"^launchable-activity: name='([^']+)'")):
        m = re.search(pattern, text, re.M)
        info[key] = m.group(1) if m else None
    m = re.search(r"^native-code: (.*)$", text, re.M)
    if m:
        info["abis"] = re.findall(r"'([^']+)'", m.group(1))
    return info


def check_entries(z):
    """Decompresses every entry and checks its CRC. Returns a list of damaged entry names with reasons.
    zipfile.testzip() stops at the first error and raises on corrupt deflate data, so each entry is read here."""
    broken = []
    for info in z.infolist():
        try:
            crc, size = 0, 0
            with z.open(info) as f:
                while True:
                    block = f.read(1 << 20)
                    if not block:
                        break
                    crc = zlib.crc32(block, crc)
                    size += len(block)
            if size != info.file_size or (crc & 0xFFFFFFFF) != info.CRC:
                broken.append(f"{info.filename} (checksum mismatch)")
        except Exception as e:  # zlib.error, BadZipFile, EOF, ...
            broken.append(f"{info.filename} ({str(e)[:60]})")
    return broken


def _uleb128(data, pos):
    """The unsigned LEB128 number at [pos] and the position after it."""
    result, shift = 0, 0
    while True:
        byte = data[pos]
        pos += 1
        result |= (byte & 0x7F) << shift
        if byte < 0x80:
            return result, pos
        shift += 7


class Dex:
    """The part of a dex file that says which methods a class has: the header, the string, type, proto
    and method tables, and the class_data of the class that is looked for."""

    def __init__(self, data):
        if data[:4] != b"dex\n" or len(data) < 112:
            raise ValueError("not a dex file")
        header = struct.unpack_from("<20I", data, 32)     # file_size ... data_off
        if header[1] != 112 or header[2] != 0x12345678:
            raise ValueError("unexpected dex header")
        self.data = data
        self.strings = {}
        self.string_off = header[7]
        self.type_off = header[9]
        self.proto_off = header[11]
        self.method_off = header[15]
        self.class_count, self.class_off = header[16], header[17]

    def string(self, index):
        if index not in self.strings:
            start = struct.unpack_from("<I", self.data, self.string_off + 4 * index)[0]
            _, pos = _uleb128(self.data, start)            # the length in UTF-16 units, then the bytes
            end = self.data.index(b"\0", pos)
            self.strings[index] = self.data[pos:end].decode("utf-8", "replace")
        return self.strings[index]

    def type(self, index):
        return self.string(struct.unpack_from("<I", self.data, self.type_off + 4 * index)[0])

    def signature(self, proto):
        _, return_type, parameters = struct.unpack_from("<3I", self.data, self.proto_off + 12 * proto)
        params = ""
        if parameters:
            count = struct.unpack_from("<I", self.data, parameters)[0]
            params = "".join(self.type(t) for t in struct.unpack_from("<%dH" % count, self.data, parameters + 4))
        return "(" + params + ")" + self.type(return_type)

    def find(self, class_name):
        """(access flags, {(name, signature): access flags}) of a class, or None when this dex has no such class."""
        wanted = "L" + class_name.replace(".", "/") + ";"
        for i in range(self.class_count):
            fields = struct.unpack_from("<8I", self.data, self.class_off + 32 * i)
            if self.type(fields[0]) != wanted:
                continue
            methods = {}
            pos = fields[6]                               # class_data_off
            if pos:
                sizes = []
                for _ in range(4):                        # static fields, instance fields, direct and virtual methods
                    size, pos = _uleb128(self.data, pos)
                    sizes.append(size)
                for _ in range(sizes[0] + sizes[1]):      # a field: index difference, access flags
                    _, pos = _uleb128(self.data, pos)
                    _, pos = _uleb128(self.data, pos)
                for count in (sizes[2], sizes[3]):        # a method: index difference, access flags, code
                    index = 0
                    for _ in range(count):
                        diff, pos = _uleb128(self.data, pos)
                        flags, pos = _uleb128(self.data, pos)
                        _, pos = _uleb128(self.data, pos)
                        index += diff
                        _, proto, name = struct.unpack_from("<HHI", self.data, self.method_off + 8 * index)
                        methods[(self.string(name), self.signature(proto))] = flags
            return fields[1], methods
        return None


def check_shrinker(z, rep):
    """The classes that only work when the shrinker left them alone (see REFLECTIVE_CLASSES)."""
    names = sorted(n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
    if not names:
        return                                          # "Required entries" has already failed
    try:
        dexes = [Dex(z.read(name)) for name in names]
    except (ValueError, IndexError, struct.error) as e:
        rep.fail("Shrinker", f"unreadable dex file: {e}")
        return

    def find(class_name):
        for dex in dexes:
            found = dex.find(class_name)
            if found:
                return found
        return None

    problems = []
    for class_name in REFLECTIVE_CLASSES:
        short = class_name.rsplit(".", 1)[1]
        found = find(class_name)
        if not found:
            problems.append(f"{short} is missing")
        elif found[0] & (ACC_ABSTRACT | ACC_INTERFACE):
            problems.append(f"{short} is not a concrete class")
        elif not found[1].get(("<init>", "()V"), 0) & ACC_PUBLIC:
            problems.append(f"{short} has no public no-argument constructor")
    for class_name, methods in LIBRARY_METHODS.items():
        short = class_name.rsplit(".", 1)[1]
        found = find(class_name)
        if not found:
            problems.append(f"{short} is missing")
            continue
        for method in methods:
            if method not in found[1]:
                problems.append(f"{short}.{method[0]}{method[1]} is missing")
    found = find(ENGINE_BRIDGE)
    if not found:
        problems.append("the engine bridge is missing")
    else:
        natives = sum(1 for flags in found[1].values() if flags & ACC_NATIVE)
        if ENGINE_CALL not in found[1]:
            problems.append("the engine bridge has no call(String, String)")
        if ENGINE_CORE not in found[1]:
            problems.append("the engine bridge has no core(String, String)")
        if natives != ENGINE_BRIDGE_NATIVES:
            problems.append(f"the engine bridge has {natives} native methods, expected {ENGINE_BRIDGE_NATIVES}")
    if problems:
        more = f"; and {len(problems) - 5} more" if len(problems) > 5 else ""
        rep.fail("Shrinker", "; ".join(problems[:5]) + more)
    else:
        rep.ok("Shrinker", f"{len(REFLECTIVE_CLASSES)} classes the downloader creates by reflection are concrete with a "
                           f"public no-argument constructor; the engine bridge has its {ENGINE_BRIDGE_NATIVES} native methods")


def elf_aligned_for_16k(data):
    """True when every loadable segment of a 64-bit little-endian ELF file is aligned for 16 KB pages
    (p_align is at least 16384 and the file offset and the address agree modulo 16384), False when one
    is not, None when [data] is not such a file."""
    if data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1 or len(data) < 64:
        return None
    offset = struct.unpack_from("<Q", data, 0x20)[0]        # e_phoff
    entry_size, count = struct.unpack_from("<HH", data, 0x36)   # e_phentsize, e_phnum
    for i in range(count):
        p_type, _, p_offset, p_vaddr, _, _, _, p_align = struct.unpack_from("<IIQQQQQQ", data, offset + i * entry_size)
        if p_type == 1 and (p_align < 16384 or (p_offset - p_vaddr) % 16384):   # PT_LOAD
            return False
    return True


def check_page_size(z, rep):
    """Android 15 and newer may run arm64 code on 16 KB pages: a library linked for 4 KB pages cannot be
    loaded there. The Python files of the downloader are ELF files inside a zip, so they are read too."""
    libraries, unaligned = 0, []
    for name in sorted(n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")):
        data = z.read(name)
        files = [data]
        if data[:4] != b"\x7fELF" and zipfile.is_zipfile(io.BytesIO(data)):
            with zipfile.ZipFile(io.BytesIO(data)) as inner:
                files = [inner.read(n) for n in inner.namelist() if n.endswith(".so")]
        for content in files:
            aligned = elf_aligned_for_16k(content)
            if aligned is None:
                continue
            libraries += 1
            if not aligned:
                unaligned.append(os.path.basename(name))
                break
    if not libraries:
        rep.warn("16 KB pages", "no ELF library found")
    elif unaligned:
        detail = f"{len(unaligned)} of {libraries} libraries are linked for 4 KB pages only: " + ", ".join(unaligned[:5])
        if RUST_ENGINE in unaligned:                     # built here: tools/ci.sh links it for 16 KB pages
            rep.fail("16 KB pages", detail)
        else:
            rep.warn("16 KB pages", detail)
    else:
        rep.ok("16 KB pages", f"all {libraries} native libraries are aligned for 16 KB pages")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("apk")
    ap.add_argument("--gradle-file", help="app/build.gradle.kts, for the expected package and versions")
    ap.add_argument("--require-tools", action="store_true", help="fail if aapt2/apksigner are missing")
    ap.add_argument("--require-signature", action="store_true", help="fail if the APK is not signed")
    ap.add_argument("--allow-abi", action="append", default=[], metavar="ABI",
                    help="extra native ABI to accept (repeatable), e.g. x86_64 for an emulator build")
    args = ap.parse_args()
    rep = Report()
    allowed_abis = ALLOWED_ABIS | set(args.allow_abi)

    if not os.path.isfile(args.apk):
        rep.fail("File present", args.apk)
        rep.show()
        return 1
    rep.ok("File present", f"{os.path.basename(args.apk)}, {os.path.getsize(args.apk) / 1048576:.1f} MB")
    rep.ok("SHA-256", sha256_of(args.apk))

    if not zipfile.is_zipfile(args.apk):
        rep.fail("Valid archive", "not a zip file, so not an APK")
        rep.show()
        return 1
    with zipfile.ZipFile(args.apk) as z:
        broken = check_entries(z)
        if broken:
            rep.fail("Archive CRC", f"{len(broken)} damaged entr{'y' if len(broken) == 1 else 'ies'}: " + "; ".join(broken[:5]))
        else:
            rep.ok("Archive CRC", f"all {len(z.infolist())} entries decompress and match their checksums")
        names = set(z.namelist())

        missing = [n for n in REQUIRED_ENTRIES if n not in names]
        if missing:
            rep.fail("Required entries", "missing: " + ", ".join(missing))
        else:
            rep.ok("Required entries", ", ".join(REQUIRED_ENTRIES))

        abis = {n.split("/")[1] for n in names if n.startswith("lib/") and n.count("/") >= 2}
        if not abis:
            rep.fail("Native libraries", "no lib/ folder: yt-dlp, ffmpeg and aria2c cannot run")
        elif abis - allowed_abis:
            rep.fail("Native ABIs", f"unexpected: {', '.join(sorted(abis - allowed_abis))}")
        else:
            rep.ok("Native ABIs", ", ".join(sorted(abis)))

        found = sorted(n for n in names if n.startswith("lib/") and os.path.basename(n) == RUST_ENGINE)
        if not found:
            rep.fail("Rust engine", f"{RUST_ENGINE} is missing: build it with tools/ci.sh (cargo ndk). "
                                    "Without it the app answers from its Kotlin fallback.")
        elif any(f in b for b in broken for f in found):
            rep.fail("Rust engine", f"{RUST_ENGINE} is damaged")
        else:
            without = sorted(abis - {n.split("/")[1] for n in found})
            if without:
                rep.warn("Rust engine", f"{RUST_ENGINE} is not built for {', '.join(without)}; "
                                        "the Kotlin fallback answers there")
            else:
                rep.ok("Rust engine", ", ".join(found))

        for engine, lib in ENGINE_LIBS.items():
            found = sorted(n for n in names if n.startswith("lib/") and os.path.basename(n).startswith(lib))
            if found and any(found[0] in b for b in broken):
                rep.fail(f"Engine: {engine}", f"{os.path.basename(found[0])} is damaged")
            elif found:
                rep.ok(f"Engine: {engine}", os.path.basename(found[0]))
            else:
                rep.warn(f"Engine: {engine}", f"no {lib}*.so found; check the library release")

        check_shrinker(z, rep)
        check_page_size(z, rep)

    expected = read_gradle(args.gradle_file) if args.gradle_file and os.path.isfile(args.gradle_file) else {}
    aapt = find_tool("aapt2", "aapt")
    apksigner = find_tool("apksigner")

    if aapt:
        proc = subprocess.run([aapt, "dump", "badging", args.apk], capture_output=True, text=True)
        if proc.returncode != 0:
            rep.fail("Manifest readable", (proc.stderr or proc.stdout).strip()[:200])
        else:
            info = parse_badging(proc.stdout)

            def compare(name, got, want):
                if want is None:
                    rep.warn(name, f"{got} (no expected value in the Gradle file)")
                elif str(got) == str(want):
                    rep.ok(name, got)
                else:
                    rep.fail(name, f"got {got}, expected {want}")

            compare("Package name", info.get("package"), expected.get("package"))
            compare("Version code", info.get("version_code"), expected.get("version_code"))
            compare("Version name", info.get("version_name"), expected.get("version_name"))
            compare("Target SDK", info.get("target_sdk"), expected.get("target_sdk"))
            if info.get("min_sdk") and expected.get("min_sdk"):
                if int(info["min_sdk"]) >= int(expected["min_sdk"]):
                    rep.ok("Min SDK", info["min_sdk"])
                else:
                    rep.fail("Min SDK", f"got {info['min_sdk']}, expected at least {expected['min_sdk']}")
            if info.get("launcher"):
                rep.ok("Launcher activity", info["launcher"])
            else:
                rep.fail("Launcher activity", "no launchable activity")
            extra = sorted(set(info["permissions"]) - ALLOWED_PERMISSIONS)
            if extra:
                rep.warn("Permissions", "not in the project's manifest: " + ", ".join(extra))
            else:
                rep.ok("Permissions", f"{len(info['permissions'])} declared, all expected")
    elif args.require_tools:
        rep.fail("Android build-tools", "aapt2 not found; set ANDROID_HOME or install build-tools")
    else:
        rep.skip("Manifest checks", "aapt2 not found")

    if apksigner:
        proc = subprocess.run([apksigner, "verify", "--print-certs", args.apk], capture_output=True, text=True)
        if proc.returncode == 0:
            dn = re.search(r"certificate DN: (.*)", proc.stdout)
            rep.ok("Signature", dn.group(1).strip() if dn else "verified")
        elif args.require_signature:
            rep.fail("Signature", "expected a signed APK: " + (proc.stderr or proc.stdout).strip()[:200])
        elif re.search(r"not signed|Missing META-INF", proc.stderr + proc.stdout, re.I):
            rep.warn("Signature", "the APK is not signed (no signing key configured)")
        else:
            rep.fail("Signature", (proc.stderr or proc.stdout).strip()[:200])
    elif args.require_tools:
        rep.fail("Android build-tools", "apksigner not found")
    else:
        rep.skip("Signature", "apksigner not found")

    rep.show()
    return 1 if rep.failed else 0


if __name__ == "__main__":
    sys.exit(main())
