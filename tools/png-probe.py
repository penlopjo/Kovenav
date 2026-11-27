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
    palette = b""
    while pos < len(data):
        ln = struct.unpack(">I", data[pos:pos + 4])[0]
        typ = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + ln]
        pos += 12 + ln
        if typ == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", chunk[:10])
        elif typ == b"IDAT":
            idat += chunk
        elif typ == b"PLTE":
            palette = chunk
        elif typ == b"IEND":
            break
    if bit_depth != 8 or color_type not in (0, 2, 3, 6):
        raise SystemExit(f"8-bit gray, RGB, RGBA o paleta soportados (got {bit_depth}, {color_type})")
    channels = 3 if color_type == 2 else (4 if color_type == 6 else 1)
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
    if color_type in (0, 3):
        # Google tiles come as 8-bit indexed PNG: expand the indices through the palette, and grayscale
        # to the same triples, so `band` always reads three channels.
        out_rows = []
        for line in rows:
            out = bytearray()
            for v in line:
                if color_type == 0:
                    out += bytes((v, v, v))
                else:
                    out += bytes((palette[v * 3], palette[v * 3 + 1], palette[v * 3 + 2]))
            out_rows.append(out)
        rows = out_rows
        channels = 3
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


def share_of_route(rows, channels, x0, y0, x1, y1, step=3):
    """The share of pixels that are the Google blue of the route line (`#4285F4`) and of the stop pins.

    The route is drawn by `TftRoutePaint` from `KoveState.routeEnvelope`, and the painted frame is the
    only place it exists with the phone asleep. The probe counts blue in the map area, so `la TFT no
    pinta la ruta` is a number: 0 % blue means the envelope never reached the frame, and a few tenths of
    a percent is the line the rider reads (22 dp casing + 11 dp blue over a 600x1024 screen)."""
    hit = n = 0
    for y in range(y0, y1, step):
        line = rows[y]
        for x in range(x0, x1, step):
            k = x * channels
            r, g, b = line[k], line[k + 1], line[k + 2]
            if b > 150 and b - r > 90 and b - g > 60:
                hit += 1
            n += 1
    return round(100 * hit / n, 2) if n else None


def share_of_white(rows, ch, x0, y0, x1, y1, step=2):
    """Near-white pixels of a window. Measured **at the screen centre** (the rider's square): the painted
    frame draws the rider's chevron in white, `0xFFFFFFFF`, exactly at the centre when guiding, so a
    non-zero share is the chevron on the screen, and 0 % with `navRunning` is the rider missing from the
    bike picture."""
    hit = n = 0
    for y in range(y0, y1, step):
        line = rows[y]
        for x in range(x0, x1, step):
            k = x * ch
            r, g, b = line[k], line[k + 1], line[k + 2]
            if r > 230 and g > 230 and b > 230:
                hit += 1
            n += 1
    return round(100 * hit / n, 2) if n else None


def main():
    path = sys.argv[1]
    # **El centro del área que el rider ve** sale de la línea de coste de la app (`centro cx,cy`), no de
    # `w/2, h/2`: el banco lo lee del log y lo pasa, así que la flecha se mide donde la app la pinta.
    centro = None
    for a in sys.argv[2:]:
        if a.startswith("--centro") and "," in a:
            pair = a.split("=")[-1]
            cx, cy = pair.split(",")
            centro = (int(cx), int(cy))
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
        # The probe is used on arbitrary sizes (a tile is 512x512, the panel is 600x1024): clamp the band
        # window to the picture, so a small PNG is measured, not crashed.
        x0, y0, x1, y1 = max(0, min(x0, w)), max(0, min(y0, h)), max(0, min(x1, w)), max(0, min(y1, h))
        if x1 <= x0 or y1 <= y0:
            print(f"{name}: fuera de la imagen {w}x{h}")
            continue
        rgb = band(rows, ch, x0, y0, x1, y1)
        dark = share_of_dark(rows, ch, x0, y0, x1, y1)
        print(f"{name}: media RGB {rgb} · pixeles negros {dark}%")
    # The route line is measured over the map area, where the app paints it.
    mx0, my0, mx1, my1 = 110, 140, min(w - 10, w), min(700, h)
    if mx1 > mx0 and my1 > my0:
        print(f"ruta pintada (azul de Google en el area del mapa): {share_of_route(rows, ch, mx0, my0, mx1, my1)} %")
    # The rider is painted at the centre of the **visible band** (the app's `centro`), not the canvas
    # centre: the Kove strips are opaque and cover the map, so the canvas centre is under the bike-data band.
    cx, cy = centro if centro else (w // 2, h // 2)
    if cx > 30 and cy > 30:
        rider = share_of_white(rows, ch, cx - 30, cy - 30, cx + 30, cy + 30)
        print(f"chevron del rider (blanco en el centro de la banda {cx},{cy}, 60x60): {rider} %")
        # El centro viejo (el del lienzo) se mide aparte: si allí hay blanco, la flecha está cayendo por
        # debajo del marco, que es la lectura de campo del 2026-11-27.
        ocx, ocy = w // 2, h // 2
        old = share_of_white(rows, ch, ocx - 30, ocy - 30, ocx + 30, ocy + 30)
        print(f"blanco en el centro del lienzo {ocx},{ocy}: {old} % (la flecha no debe estar aquí)")
    total = band(rows, ch, 0, 0, w, h)
    print(f"media de toda la pantalla: {total}")


if __name__ == "__main__":
    main()
