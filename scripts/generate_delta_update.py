#!/usr/bin/env python3
"""Generate an MHDELTA1 patch and update manifest from two APKs.

The matcher samples 64-byte anchors in the target and uses bytes.find (C
memmem) to locate them in the source, then extends matches in both
directions. This handles large unchanged APK regions even when ZIP entry
sizes shift their offsets, without scanning every byte in Python.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import zlib
from pathlib import Path

MAGIC = b"MHDELTA1\x00"
ANCHOR = 64
SAMPLE_STEP = 64 * 1024
MIN_MATCH = 8 * 1024
MAX_LITERAL = 4 * 1024 * 1024


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def varint(value: int) -> bytes:
    if value < 0:
        raise ValueError("negative varint")
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def extend_forward(old: bytes, new: bytes, old_pos: int, new_pos: int) -> int:
    limit = min(len(old) - old_pos, len(new) - new_pos)
    matched = 0
    # Compare in growing chunks; slice equality is implemented in C.
    chunk = 64 * 1024
    while matched < limit:
        take = min(chunk, limit - matched)
        if old[old_pos + matched:old_pos + matched + take] == new[new_pos + matched:new_pos + matched + take]:
            matched += take
            chunk = min(chunk * 2, 4 * 1024 * 1024)
            continue
        lo, hi = 0, take
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if old[old_pos + matched:old_pos + matched + mid] == new[new_pos + matched:new_pos + matched + mid]:
                lo = mid
            else:
                hi = mid - 1
        return matched + lo
    return matched


def extend_backward(old: bytes, new: bytes, old_pos: int, new_pos: int, floor: int) -> int:
    limit = min(old_pos, new_pos - floor)
    matched = 0
    chunk = 64 * 1024
    while matched < limit:
        take = min(chunk, limit - matched)
        if old[old_pos - matched - take:old_pos - matched] == new[new_pos - matched - take:new_pos - matched]:
            matched += take
            chunk = min(chunk * 2, 4 * 1024 * 1024)
            continue
        lo, hi = 0, take
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if old[old_pos - matched - mid:old_pos - matched] == new[new_pos - matched - mid:new_pos - matched]:
                lo = mid
            else:
                hi = mid - 1
        return matched + lo
    return matched


def find_match(old: bytes, new: bytes, pos: int):
    """Return (new_start, old_start, length) for the next useful match."""
    candidate = pos
    while candidate + ANCHOR <= len(new):
        anchor = new[candidate:candidate + ANCHOR]
        search_from = 0
        best = None
        # A 64-byte exact anchor is effectively unique in APK data. Checking a
        # few occurrences protects against repeated zero/padding regions.
        for _ in range(8):
            old_pos = old.find(anchor, search_from)
            if old_pos < 0:
                break
            backward = extend_backward(old, new, old_pos, candidate, pos)
            forward = extend_forward(old, new, old_pos, candidate)
            total = backward + forward
            item = (candidate - backward, old_pos - backward, total)
            if best is None or total > best[2]:
                best = item
            search_from = old_pos + 1
        if best is not None and best[2] >= MIN_MATCH:
            return best
        if candidate == pos:
            candidate += SAMPLE_STEP
        else:
            candidate += SAMPLE_STEP
    return None


def build_ops(old: bytes, new: bytes):
    ops = []  # ("copy", old_offset, length) / ("literal", new_offset, length)
    pos = 0
    while pos < len(new):
        match = find_match(old, new, pos)
        if match is None:
            ops.append(("literal", pos, len(new) - pos))
            break
        new_start, old_start, length = match
        if new_start > pos:
            ops.append(("literal", pos, new_start - pos))
        ops.append(("copy", old_start, length))
        pos = new_start + length

    # Merge adjacent compatible operations and split large literals.
    merged = []
    for op in ops:
        if op[2] == 0:
            continue
        if merged and op[0] == "copy" and merged[-1][0] == "copy" and merged[-1][1] + merged[-1][2] == op[1]:
            merged[-1] = ("copy", merged[-1][1], merged[-1][2] + op[2])
        elif merged and op[0] == "literal" and merged[-1][0] == "literal" and merged[-1][1] + merged[-1][2] == op[1]:
            merged[-1] = ("literal", merged[-1][1], merged[-1][2] + op[2])
        else:
            merged.append(op)
    split = []
    for kind, offset, length in merged:
        if kind != "literal":
            split.append((kind, offset, length))
            continue
        while length > MAX_LITERAL:
            split.append((kind, offset, MAX_LITERAL))
            offset += MAX_LITERAL
            length -= MAX_LITERAL
        if length:
            split.append((kind, offset, length))
    return split


def write_patch(old: bytes, new: bytes, version_code: int, output: Path):
    ops = build_ops(old, new)
    with output.open("wb") as stream:
        stream.write(MAGIC)
        stream.write(varint(len(old)))
        stream.write(hashlib.sha256(old).digest())
        stream.write(varint(len(new)))
        stream.write(hashlib.sha256(new).digest())
        stream.write(varint(version_code))
        stream.write(varint(len(ops)))
        for kind, offset, length in ops:
            if kind == "copy":
                stream.write(b"\x01")
                stream.write(varint(offset))
                stream.write(varint(length))
            else:
                raw = new[offset:offset + length]
                compressed = zlib.compress(raw, level=9)
                stream.write(b"\x02")
                stream.write(varint(length))
                stream.write(varint(len(compressed)))
                stream.write(compressed)
    return ops


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("old_apk", type=Path)
    parser.add_argument("new_apk", type=Path)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--patch-url", required=True, help="Final HTTPS URL where the .mhdelta will be hosted")
    parser.add_argument("--patch-out", type=Path, required=True)
    parser.add_argument("--manifest-out", type=Path, required=True)
    parser.add_argument("--full-apk-url", default="")
    parser.add_argument("--release-notes", default="")
    args = parser.parse_args()

    if not args.patch_url.startswith("https://"):
        parser.error("--patch-url must start with https://")
    if args.full_apk_url and not args.full_apk_url.startswith("https://"):
        parser.error("--full-apk-url must start with https://")
    if args.version_code <= 0:
        parser.error("--version-code must be positive")

    old = args.old_apk.read_bytes()
    new = args.new_apk.read_bytes()
    args.patch_out.parent.mkdir(parents=True, exist_ok=True)
    args.manifest_out.parent.mkdir(parents=True, exist_ok=True)
    ops = write_patch(old, new, args.version_code, args.patch_out)
    patch = args.patch_out.read_bytes()
    manifest = {
        "versionCode": args.version_code,
        "versionName": args.version_name,
        "patchUrl": args.patch_url,
        "patchSize": len(patch),
        "patchSha256": sha256(patch),
        "sourceSha256": sha256(old),
        "targetSha256": sha256(new),
        "targetSize": len(new),
        "releaseNotes": args.release_notes,
    }
    if args.full_apk_url:
        manifest.update({
            "fullApkUrl": args.full_apk_url,
            "fullSize": len(new),
            "fullSha256": sha256(new),
        })
    args.manifest_out.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    copy_bytes = sum(length for kind, _, length in ops if kind == "copy")
    literal_bytes = sum(length for kind, _, length in ops if kind == "literal")
    savings = 100.0 * (1.0 - len(patch) / len(new)) if new else 0.0
    print(f"source: {len(old):,} bytes sha256={sha256(old)}")
    print(f"target: {len(new):,} bytes sha256={sha256(new)}")
    print(f"patch:  {len(patch):,} bytes sha256={sha256(patch)}")
    print(f"ops:    {len(ops)} ({copy_bytes:,} copied, {literal_bytes:,} literal)")
    print(f"saving: {savings:.2f}% versus downloading the full APK")
    print(f"manifest: {args.manifest_out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
