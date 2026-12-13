"""IMA ADPCM and the bank.bin writer, bit-identical to the Java side.

Java counterparts: voice/src/main/java/il/hakarian/voice/Adpcm.java and BankWriter.java.
Clip format: [pred int16 LE][step index u8][reserved u8][ceil(n/2) bytes, low nibble first].
Bank format (little-endian): "HKB1" | int32 version=1 | int32 sample_rate | int32 count |
str voice_id | count x (str key, int32 absolute offset, int32 samples) | clip data,
where str = uint16 byte length + UTF-8.
"""
import struct
from typing import Dict, List, Sequence

INDEX_TABLE = [-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8]
STEP_TABLE = [
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
    50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
    337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
    2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487,
    12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767]


def encoded_size(n: int) -> int:
    return 4 + (n + 1) // 2


def encode(pcm: Sequence[int]) -> bytes:
    n = len(pcm)
    out = bytearray(encoded_size(n))
    pred = int(pcm[0]) if n else 0
    index = 0
    struct.pack_into("<hBB", out, 0, pred, index, 0)
    for i in range(n):
        step = STEP_TABLE[index]
        diff = int(pcm[i]) - pred
        code = 0
        if diff < 0:
            code = 8
            diff = -diff
        delta = step >> 3
        if diff >= step:
            code |= 4
            diff -= step
            delta += step
        step >>= 1
        if diff >= step:
            code |= 2
            diff -= step
            delta += step
        step >>= 1
        if diff >= step:
            code |= 1
            delta += step
        pred += -delta if code & 8 else delta
        pred = max(-32768, min(32767, pred))
        index = max(0, min(88, index + INDEX_TABLE[code]))
        b = 4 + (i >> 1)
        if i & 1 == 0:
            out[b] = code
        else:
            out[b] |= code << 4
    return bytes(out)


def decode(data: bytes, n: int) -> List[int]:
    pred, index, _ = struct.unpack_from("<hBB", data, 0)
    index = min(index, 88)
    out = []
    for i in range(n):
        b = data[4 + (i >> 1)]
        code = b & 0x0F if i & 1 == 0 else b >> 4
        step = STEP_TABLE[index]
        delta = step >> 3
        if code & 4:
            delta += step
        if code & 2:
            delta += step >> 1
        if code & 1:
            delta += step >> 2
        pred += -delta if code & 8 else delta
        pred = max(-32768, min(32767, pred))
        index = max(0, min(88, index + INDEX_TABLE[code]))
        out.append(pred)
    return out


def _str(s: str) -> bytes:
    b = s.encode("utf-8")
    return struct.pack("<H", len(b)) + b


def write_bank(path: str, sample_rate: int, voice_id: str, clips: Dict[str, Sequence[int]]) -> None:
    head = bytearray(b"HKB1")
    head += struct.pack("<iii", 1, sample_rate, len(clips))
    head += _str(voice_id)
    index_size = sum(2 + len(k.encode("utf-8")) + 8 for k in clips)
    off = len(head) + index_size
    data = bytearray()
    for key, pcm in clips.items():
        enc = encode(pcm)
        head += _str(key) + struct.pack("<ii", off, len(pcm))
        data += enc
        off += len(enc)
    with open(path, "wb") as f:
        f.write(head)
        f.write(data)
