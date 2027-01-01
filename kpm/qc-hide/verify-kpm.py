#!/usr/bin/env python3
"""Minimal local checker for a KPM ELF (host-side subset of `kptools -l -M`).

This does NOT replace kptools loading verification. It only proves:
  - the ELF is aarch64 little-endian and its section table is in bounds
  - .kpm.info declares the expected metadata
  - lifecycle sections (.kpm.init/.kpm.ctl0/.kpm.exit) exist
  - prints SHA-256, and optionally enforces a pinned digest
"""
import hashlib
import struct
import sys

EM_AARCH64 = 183


def die(msg):
    print("FAIL: " + msg)
    sys.exit(1)


def main(path, pin=None):
    with open(path, "rb") as f:
        data = f.read()
    if len(data) < 64:
        die("file shorter than an ELF64 header")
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
    if e_shstrndx >= e_shnum:
        die("e_shstrndx=%d out of range (e_shnum=%d)" % (e_shstrndx, e_shnum))
    if e_shoff > len(data) or e_shnum > (len(data) - e_shoff) // e_shentsize:
        die("section header table out of bounds")

    def sh(i):
        off = e_shoff + i * e_shentsize
        if off + e_shentsize > len(data):
            die("section header %d out of bounds" % i)
        name, typ = struct.unpack_from("<II", data, off)
        addr = struct.unpack_from("<Q", data, off + 16)[0]
        offset, size = struct.unpack_from("<QQ", data, off + 24)[0:2]
        if offset > len(data) or size > len(data) - offset:
            die("section %d data out of bounds" % i)
        return name, typ, addr, offset, size

    shstr = sh(e_shstrndx)
    strtab = data[shstr[3]:shstr[3] + shstr[4]]

    def sec_name(n):
        if n >= len(strtab):
            die("section name offset %d out of bounds" % n)
        end = strtab.find(b"\0", n)
        return strtab[n:end if end >= 0 else len(strtab)].decode("utf-8", "replace")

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
        "version": "0.5.1",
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

    digest = hashlib.sha256(data).hexdigest()
    print("OK: aarch64 KPM ELF")
    for k in ("name", "version", "license", "author", "description"):
        print("  %s: %s" % (k, meta.get(k, "")))
    print("  sections: .kpm.info/.kpm.init/.kpm.ctl0/.kpm.exit present")
    print("  SHA-256: %s" % digest)
    if pin:
        if digest.lower() != pin.lower():
            die("SHA-256 pin mismatch: expected %s, got %s" % (pin.lower(), digest))
        print("  pinned SHA-256 verified")
    print("NOTE: this is metadata-only. Still run `kptools -l -M` and a real load test.")


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) > 2:
        die("usage: verify-kpm.py <file> [pinned-sha256]")
    main(args[0] if args else "qc-hide.kpm", args[1] if len(args) == 2 else None)
