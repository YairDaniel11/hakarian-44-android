#!/usr/bin/env python3
"""Clear the executable-stack flag (PT_GNU_STACK) of 64-bit ELF shared objects.
onnxruntime 1.16 wheels ask for an executable stack, which newer Linux kernels refuse to load."""
import struct
import sys

PT_GNU_STACK = 0x6474E551
for path in sys.argv[1:]:
    with open(path, "r+b") as f:
        data = bytearray(f.read())
        assert data[:4] == b"\x7fELF" and data[4] == 2, "64-bit ELF only"
        phoff, = struct.unpack_from("<Q", data, 0x20)
        phentsize, phnum = struct.unpack_from("<HH", data, 0x36)
        for i in range(phnum):
            off = phoff + i * phentsize
            ptype, pflags = struct.unpack_from("<II", data, off)
            if ptype == PT_GNU_STACK and pflags & 1:
                struct.pack_into("<I", data, off + 4, pflags & ~1)
                f.seek(0)
                f.write(data)
                print("cleared execstack:", path)
