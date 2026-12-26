#!/usr/bin/env python3
"""Offline APK integrity check for MotionController (Phase 7).

Pure Python (zipfile + struct), never installs or executes the APK.

Checks:
  * required native libraries exist for arm64-v8a
  * every .so is a valid ELF shared object with the expected ABI machine
  * arm64-v8a LOAD segments are 16 KB page compatible (p_align >= 16384 and
    p_offset % p_align == p_vaddr % p_align) -- future 16KB-page phones
  * default delivery package contains ONLY arm64-v8a (pass --allow-extra-abis
    for simulator/validation builds made with -Pmc.extraAbis=...)
  * model/scaler assets are present; scaler is valid 3-class baseline;
    optional pinned model SHA-256
  * optional versionName/versionCode check via aapt2 dump badging

Usage examples:
  python tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk \
      --aapt2 "$ANDROID_HOME/build-tools/37.0.0/aapt2.exe" \
      --expect-version-name 1.7.0 --expect-version-code 261226
  python tools/verify_apk.py build/perf/release-x86_64-signed-test.apk --allow-extra-abis
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import zipfile

EXPECTED_MACHINE = {
    "arm64-v8a": (64, 183),      # EM_AARCH64
    "armeabi-v7a": (32, 40),     # EM_ARM
    "x86": (32, 3),              # EM_386
    "x86_64": (64, 62),          # EM_X86_64
}
REQUIRED_ARM64_LIBS = [
    "lib/arm64-v8a/libonnxruntime.so",
    "lib/arm64-v8a/libonnxruntime4j_jni.so",
    "lib/arm64-v8a/libandroidx.graphics.path.so",
]
EXPECTED_MODEL_BYTES = 611688  # current 3-class baseline (2026-12-26)
BASELINE_MODEL_SHA256 = "8dcd86976097313ecbd2f2ec68a802813f854481553ac5876984f98504d0553e"


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def parse_elf_loads(data: bytes):
    """Return (class_bits, e_machine, [(p_offset, p_vaddr, p_align, p_filesz), ...])."""
    if len(data) < 64 or data[:4] != b"\x7fELF":
        raise ValueError("not an ELF file")
    ei_class, ei_data = data[4], data[5]
    if ei_data != 1:
        raise ValueError("not little-endian ELF")
    if ei_class == 2:
        e_machine = struct.unpack_from("<H", data, 18)[0]
        phoff = struct.unpack_from("<Q", data, 32)[0]
        phentsize = struct.unpack_from("<H", data, 54)[0]
        phnum = struct.unpack_from("<H", data, 56)[0]
        loads = []
        for i in range(phnum):
            off = phoff + i * phentsize
            p_type, _flags, p_offset, p_vaddr, _paddr, p_filesz, _memsz, p_align = struct.unpack_from(
                "<IIQQQQQQ", data, off
            )
            if p_type == 1:  # PT_LOAD
                loads.append((p_offset, p_vaddr, p_align, p_filesz))
        return 64, e_machine, loads
    if ei_class == 1:
        e_machine = struct.unpack_from("<H", data, 18)[0]
        phoff = struct.unpack_from("<I", data, 28)[0]
        phentsize = struct.unpack_from("<H", data, 42)[0]
        phnum = struct.unpack_from("<H", data, 44)[0]
        loads = []
        for i in range(phnum):
            off = phoff + i * phentsize
            p_type, p_offset, p_vaddr, _paddr, p_filesz, _memsz, _flags, p_align = struct.unpack_from(
                "<IIIIIIII", data, off
            )
            if p_type == 1:
                loads.append((p_offset, p_vaddr, p_align, p_filesz))
        return 32, e_machine, loads
    raise ValueError(f"unsupported ELF class {ei_class}")


def check_version(aapt2: str, apk: str, expect_name: str, expect_code: str) -> dict:
    out = subprocess.run(
        [aapt2, "dump", "badging", apk],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=True,
    ).stdout
    m = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", out)
    if not m:
        raise ValueError("aapt2 badging output has no package/version line")
    pkg, code, name = m.groups()
    if expect_name and name != expect_name:
        raise ValueError(f"versionName mismatch: expected {expect_name}, got {name}")
    if expect_code and code != expect_code:
        raise ValueError(f"versionCode mismatch: expected {expect_code}, got {code}")
    return {"package": pkg, "versionCode": code, "versionName": name}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--allow-extra-abis", action="store_true", help="allow non-arm64 ABIs (validation/simulator package)")
    ap.add_argument("--aapt2", default="", help="path to aapt2 (optional; enables version check)")
    ap.add_argument("--expect-version-name", default="")
    ap.add_argument("--expect-version-code", default="")
    ap.add_argument("--min-page-size", type=int, default=16384)
    ap.add_argument("--expected-model-sha256", default="")
    args = ap.parse_args()

    errors = []
    apk = os.path.abspath(args.apk)
    if not os.path.isfile(apk):
        print(f"APK not found: {apk}")
        return 2
    report: dict = {"apk": apk, "size": os.path.getsize(apk)}
    with open(apk, "rb") as f:
        apk_bytes = f.read()
    report["sha256"] = sha256(apk_bytes)

    try:
        z = zipfile.ZipFile(apk)
    except Exception as e:
        print(f"Not a readable APK/ZIP: {e}")
        return 2

    names = z.namelist()
    abis = sorted({n.split("/")[1] for n in names if n.startswith("lib/") and len(n.split("/")) >= 3})
    report["abis"] = abis
    if "arm64-v8a" not in abis:
        errors.append("missing arm64-v8a native libraries")
    extra = [a for a in abis if a != "arm64-v8a"]
    if extra and not args.allow_extra_abis:
        errors.append(f"delivery APK must be arm64-v8a only; found extra ABIs: {extra}")

    report["nativeLibs"] = []
    for name in sorted(n for n in names if n.startswith("lib/")):
        parts = name.split("/")
        if len(parts) < 3 or not name.endswith(".so"):
            errors.append(f"unexpected native entry path: {name}")
            continue
        abi = parts[1]
        data = z.read(name)
        entry = {"path": name, "abi": abi, "bytes": len(data), "sha256": sha256(data)}
        info = z.getinfo(name)
        # ZIP local-header data offset: 16KB page aligned, uncompressed for arm64 libs.
        hdr = info.header_offset
        local_name_len = struct.unpack_from("<H", apk_bytes, hdr + 26)[0]
        local_extra_len = struct.unpack_from("<H", apk_bytes, hdr + 28)[0]
        data_offset = hdr + 30 + local_name_len + local_extra_len
        entry["zipCompressType"] = info.compress_type
        entry["zipDataOffset"] = hex(data_offset)
        entry["zipDataOffsetMod16k"] = data_offset % 16384
        if abi == "arm64-v8a":
            if info.compress_type != zipfile.ZIP_STORED:
                errors.append(f"{name}: arm64 native lib must be stored uncompressed")
            if data_offset % args.min_page_size != 0:
                errors.append(f"{name}: ZIP data offset {hex(data_offset)} is not {hex(args.min_page_size)} aligned")
        report["nativeLibs"].append(entry)
        expected = EXPECTED_MACHINE.get(abi)
        if not expected:
            errors.append(f"unknown ABI directory for {name}")
            continue
        try:
            bits, machine, loads = parse_elf_loads(data)
        except Exception as e:
            errors.append(f"{name}: {e}")
            continue
        entry["elfBits"] = bits
        entry["machine"] = machine
        entry["loads"] = [{"offset": hex(off), "vaddr": hex(va), "align": hex(al), "filesz": fs} for off, va, al, fs in loads]
        if (bits, machine) != expected:
            errors.append(f"{name}: ELF class/machine {(bits, machine)} != expected {expected} for {abi}")
        if loads:
            max_align = max(al for _, _, al, _ in loads)
            entry["maxLoadAlign"] = hex(max_align)
            if abi == "arm64-v8a":
                if max_align < args.min_page_size:
                    errors.append(f"{name}: max LOAD align {hex(max_align)} < {hex(args.min_page_size)} (not 16KB-page compatible)")
                for off, va, al, _fs in loads:
                    if al < args.min_page_size:
                        errors.append(f"{name}: LOAD alignment {hex(al)} < {hex(args.min_page_size)} at offset {hex(off)}")
                    if al and (off % al) != (va % al):
                        errors.append(f"{name}: LOAD offset/vaddr not congruent modulo align at {hex(off)}")
        else:
            errors.append(f"{name}: no PT_LOAD segments")

    for req in REQUIRED_ARM64_LIBS:
        if req not in names:
            errors.append(f"missing required arm64 library: {req}")

    dex = [n for n in names if re.fullmatch(r"classes\d*\.dex", n)]
    report["dex"] = [{"name": n, "bytes": z.getinfo(n).file_size, "sha256": sha256(z.read(n))} for n in sorted(dex)]
    if not dex:
        errors.append("missing classes.dex")
    for req in ("resources.arsc", "AndroidManifest.xml"):
        if req not in names:
            errors.append(f"missing required APK entry: {req}")

    # --- assets: current 3-class baseline ---
    assets = {}
    for name in ("assets/motion_encoder.onnx", "assets/scaler.json"):
        if name not in names:
            errors.append(f"missing asset: {name}")
            continue
        data = z.read(name)
        assets[name] = {"bytes": len(data), "sha256": sha256(data)}
    report["assets"] = assets
    model = assets.get("assets/motion_encoder.onnx")
    if model:
        if model["bytes"] != EXPECTED_MODEL_BYTES:
            errors.append(f"model size {model['bytes']} != baseline {EXPECTED_MODEL_BYTES}")
        expected_model_hash = args.expected_model_sha256 or BASELINE_MODEL_SHA256
        if model["sha256"].lower() != expected_model_hash.lower():
            errors.append(f"model sha256 mismatch: expected {expected_model_hash}, got {model['sha256']}")
        model["expectedSha256"] = expected_model_hash.lower()
    scaler = assets.get("assets/scaler.json")
    if scaler:
        try:
            obj = json.loads(z.read("assets/scaler.json").decode("utf-8"))
            label_map = obj.get("labelMap") or {}
            report["scaler"] = {"valid": obj.get("valid"), "labelScheme": obj.get("labelScheme"), "labelMap": label_map}
            if obj.get("valid") is not True:
                errors.append("scaler.json valid != true")
            if obj.get("labelScheme") != "3class":
                errors.append(f"scaler labelScheme != 3class: {obj.get('labelScheme')}")
            if label_map != {"STATIONARY": 0, "WALKING": 1, "CYCLING": 2}:
                errors.append(f"unexpected scaler labelMap: {label_map}")
        except Exception as e:
            errors.append(f"scaler.json unreadable: {e}")

    if args.aapt2 or args.expect_version_name or args.expect_version_code:
        if not args.aapt2:
            errors.append("--expect-version-* requires --aapt2 path")
        else:
            try:
                report["version"] = check_version(args.aapt2, apk, args.expect_version_name, args.expect_version_code)
            except Exception as e:
                errors.append(f"version check failed: {e}")

    report["ok"] = not errors
    report["errors"] = errors
    print(json.dumps(report, ensure_ascii=False, indent=2))
    if errors:
        print("\nFAILED:", file=sys.stderr)
        for e in errors:
            print(" -", e, file=sys.stderr)
        return 1
    print("\nOK: APK integrity checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
