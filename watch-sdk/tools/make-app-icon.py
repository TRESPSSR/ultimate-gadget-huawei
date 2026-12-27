#!/usr/bin/env python3
"""Generate crisp circular tactical PNG icons (icon.png 114x114, icon_small.png 41x41) with stdlib only."""
import math
import os
import struct
import sys
import zlib


def write_png(path: str, width: int, height: int, pixels: bytes) -> None:
    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = b"".join(b"\x00" + pixels[y * width * 4 : (y + 1) * width * 4] for y in range(height))
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def make_reticle_icon(size: int, bg_rgb: tuple, accent_rgb: tuple) -> bytes:
    buf = bytearray(size * size * 4)
    c = (size - 1) / 2.0
    r_outer = size * 0.46
    r_ring = size * 0.34
    stroke = max(1.5, size * 0.045)
    for y in range(size):
        for x in range(size):
            dx = x - c
            dy = y - c
            d = math.hypot(dx, dy)
            idx = (y * size + x) * 4
            if d > r_outer + 0.8:
                continue
            alpha = 255
            if d > r_outer - 0.8:
                alpha = int(max(0.0, min(1.0, (r_outer + 0.8 - d) / 1.6)) * 255)
            r, g, b = bg_rgb
            # Outer compass ring + crosshair ticks + north pointer triangle
            in_ring = abs(d - r_ring) <= stroke * 0.5
            in_cross = (
                (abs(dx) <= stroke * 0.45 and r_ring * 0.38 <= abs(dy) <= r_ring * 1.15)
                or (abs(dy) <= stroke * 0.45 and r_ring * 0.38 <= abs(dx) <= r_ring * 1.15)
            )
            in_center = d <= stroke * 0.8
            in_north = dy < 0 and abs(dx) <= (-dy) * 0.36 and r_ring * 0.28 <= -dy <= r_ring * 0.92
            if in_ring or in_cross or in_center:
                r, g, b = accent_rgb
            if in_north:
                r, g, b = (255, 168, 0)
            buf[idx : idx + 4] = bytes((r, g, b, alpha))
    return bytes(buf)


def parse_hex(h: str) -> tuple:
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: make-app-icon.py <app-dir> [bg_hex] [accent_hex]", file=sys.stderr)
        return 1
    app_dir = sys.argv[1]
    bg = parse_hex(sys.argv[2] if len(sys.argv) > 2 else "15241A")
    accent = parse_hex(sys.argv[3] if len(sys.argv) > 3 else "4CFF82")
    media = os.path.join(app_dir, "entry", "src", "main", "resources", "base", "media")
    write_png(os.path.join(media, "icon.png"), 114, 114, make_reticle_icon(114, bg, accent))
    write_png(os.path.join(media, "icon_small.png"), 41, 41, make_reticle_icon(41, bg, accent))
    print(f"Generated icons in {media}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
