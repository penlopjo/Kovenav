"""Pixel probe of a PNG capture of the virtual TFT display.

Pure-stdlib: `zlib` + the PNG scanline filters. It exists because the machine has no Pillow
and the assistant cannot see the image, so the black TFT is answered with numbers: the mean
colour of each band of the 600x1024 panel (top strip, tile column, map area, bike-data strip).

Usage: python tools/png-probe.py tft15.png
"""
import struct
import sys
import zlib


def decode(png_path):
    data = open(png_path, "rb").read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit("not a PNG")
    pos = 8
    width = height = bit_depth = color_type = None
    idat = b""
    while pos < len(data):
        ln = struct.unpack(">I", data[pos:pos + 4])[0]
        typ = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + ln]
        pos += 12 + ln
        if typ == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", chunk[:10])
        elif typ == b"IDAT":
            idat += chunk
        elif typ == b"IEND":
            break
    if bit_depth != 8 or color_type not in (2, 6):
        raise SystemExit(f"only 8-bit RGB/RGBA supported (got {bit_depth}, {color_type})")
    channels = 3 if color_type == 2 else 4
    stride = width * channels
    raw = zlib.decompress(idat)
    prev = bytearray(stride)
    rows = []
    i = 0
    for y in range(height):
        ft = raw[i]
        i += 1
        line = bytearray(raw[i:i + stride])
        i += stride
        if ft == 0:
            pass
        elif ft == 1:  # Sub
            for x in range(channels, stride):
                line[x] = (line[x] + line[x - channels]) & 0xFF
        elif ft == 2:  # Up
            for x in range(stride):
                line[x] = (line[x] + prev[x]) & 0xFF
        elif ft == 3:  # Avg
            for x in range(stride):
                a = prev[x]
                b = line[x - channels] if x >= channels else 0
                line[x] = (line[x] + (a + b) // 2) & 0xFF
        elif ft == 4:  # Paeth
            for x in range(stride):
                a = prev[x]
                b = line[x - channels] if x >= channels else 0
                c = prev[x - channels] if x >= channels else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 0xFF
        rows.append(line)
        prev = line
    return width, height, channels, rows


def band(rows, channels, x0, y0, x1, y1, step=4):
    rs = gs = bs = n = 0
    for y in range(y0, y1, step):
        line = rows[y]
        for x in range(x0, x1, step):
            k = x * channels
            rs += line[k]
            gs += line[k + 1]
            bs += line[k + 2]
            n += 1
    if n == 0:
        return None
    return round(rs / n), round(gs / n), round(bs / n)


def share_of_dark(rows, channels, x0, y0, x1, y1, step=6, limit=18):
    dark = n = 0
    for y in range(y0, y1, step):
        line = rows[y]
        for x in range(x0, x1, step):
            k = x * channels
            if line[k] + line[k + 1] + line[k + 2] < limit:
                dark += 1
            n += 1
    return round(100 * dark / n, 1) if n else None


def main():
    path = sys.argv[1]
    w, h, ch, rows = decode(path)
    print(f"{path}: {w}x{h}")
    bands = {
        "banda superior (reloj/barra moto)": (0, 0, w, 128),
        "columna de tejas": (0, 128, 90, 700),
        "area del mapa": (110, 140, w - 10, 700),
        "banda de datos de la moto": (0, 768, w, h),
        "panel superior derecho": (100, 140, w - 10, 420),
    }
    for name, (x0, y0, x1, y1) in bands.items():
        rgb = band(rows, ch, x0, y0, x1, y1)
        dark = share_of_dark(rows, ch, x0, y0, x1, y1)
        print(f"{name}: media RGB {rgb} · pixeles negros {dark}%")
    total = band(rows, ch, 0, 0, w, h)
    print(f"media de toda la pantalla: {total}")


if __name__ == "__main__":
    main()
