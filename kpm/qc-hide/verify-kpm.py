#!/usr/bin/env python3
"""Minimal local checker for a KPM ELF (host-side subset of `kptools -l -M`).

This does NOT replace kptools loading verification. It only proves:
  - the ELF is aarch64 little-endian
  - .kpm.info declares the expected metadata
  - lifecycle sections (.kpm.init/.kpm.ctl0/.kpm.exit) exist
  - prints SHA-256 for the build guard
"""
import hashlib
import struct
import sys

EM_AARCH64 = 183
SHT_STRTAB = 3


def die(msg):
    print("FAIL: " + msg)
    sys.exit(1)


def main(path):
    with open(path, "rb") as f:
        data = f.read()
    if data[:4] != b"\x7fELF":
        die("not an ELF file")
    if data[4] != 2:
        die("not 64-bit ELF")
    if data[5] != 1:
        die("not little-endian")
    machine = struct.unpack_from("<H", data, 18)[0]
    if machine != EM_AARCH64:
        die("e_machine=%d, expected aarch64 (183)" % machine)

    e_shoff = struct.unpack_from("<Q", data, 40)[0]
    e_shentsize = struct.unpack_from("<H", data, 58)[0]
    e_shnum = struct.unpack_from("<H", data, 60)[0]
    e_shstrndx = struct.unpack_from("<H", data, 62)[0]
    if not e_shoff or e_shentsize < 64 or e_shnum == 0:
        die("ELF has no usable section headers")

    def sh(i):
        off = e_shoff + i * e_shentsize
        name, typ = struct.unpack_from("<II", data, off)
        addr = struct.unpack_from("<Q", data, off + 16)[0]
        offset, size = struct.unpack_from("<QQ", data, off + 24)[0:2]
        return name, typ, addr, offset, size

    shstr = sh(e_shstrndx)
    strtab = data[shstr[3]:shstr[3] + shstr[4]]

    def sec_name(n):
        end = strtab.find(b"\0", n)
        return strtab[n:end].decode("utf-8", "replace")

    sections = {}
    for i in range(e_shnum):
        n, typ, addr, offset, size = sh(i)
        sections[sec_name(n)] = (addr, data[offset:offset + size])

    info = sections.get(".kpm.info")
    if not info or not info[1]:
        die("missing or empty .kpm.info")
    txt = info[1].split(b"\0")
    meta = {}
    for item in txt:
        if b"=" in item:
            k, v = item.split(b"=", 1)
            meta[k.decode("ascii", "replace")] = v.decode("utf-8", "replace")
    expected = {
        "name": "qc-hide",
        "version": "0.1.0",
        "license": "GPL v2",
        "author": "qingcheng",
    }
    for k, v in expected.items():
        got = meta.get(k)
        if got != v:
            die(".kpm.info %s=%r, expected %r" % (k, got, v))
    desc = meta.get("description", "")
    if "per-UID" not in desc:
        die(".kpm.info description looks wrong: %r" % desc)

    for required in (".kpm.init", ".kpm.ctl0", ".kpm.exit"):
        if required not in sections:
            die("missing lifecycle section %s" % required)

    print("OK: aarch64 KPM ELF")
    for k in ("name", "version", "license", "author", "description"):
        print("  %s: %s" % (k, meta.get(k, "")))
    print("  sections: .kpm.info/.kpm.init/.kpm.ctl0/.kpm.exit present")
    print("  SHA-256: %s" % hashlib.sha256(data).hexdigest())
    print("NOTE: this is metadata-only. Still run `kptools -l -M` and a real load test.")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "qc-hide.kpm")
