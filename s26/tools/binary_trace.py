"""Validate Lab 7's binary expert trace and summarize request coverage."""
import struct
import sys
import zlib
import zipfile

MAGIC = 0x4C464B36

with zipfile.ZipFile(sys.argv[1]) as archive:
    payload = archive.read("experts.bin")

offset = 0
frames = []
while offset < len(payload):
    if len(payload) - offset < 16:
        raise SystemExit("truncated frame header")
    magic, sequence, count, checksum = struct.unpack_from(">IIII", payload, offset)
    offset += 16
    if magic != MAGIC:
        raise SystemExit(f"bad frame magic at byte {offset - 16}")
    size = count * 2
    if count == 0 or count > 32768 or len(payload) - offset < size:
        raise SystemExit(f"bad frame length for request {sequence}")
    data = payload[offset:offset + size]
    offset += size
    if zlib.crc32(data) & 0xFFFFFFFF != checksum:
        raise SystemExit(f"checksum mismatch for request {sequence}")
    misses = sum(1 for index in range(1, size, 2) if data[index] & 0x80)
    frames.append((sequence, count, misses))

print("sequence,expert_references,expert_misses")
for frame in frames:
    print(*frame, sep=",")
print(f"frames={len(frames)} references={sum(item[1] for item in frames)} misses={sum(item[2] for item in frames)}", file=sys.stderr)
