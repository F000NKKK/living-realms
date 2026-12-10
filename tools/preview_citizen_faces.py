#!/usr/bin/env python3
"""Offline face contact sheet from the checked-in assets; not an in-game screenshot."""
import argparse
from itertools import product
from pathlib import Path
import re
import struct
import zlib

from verify_minecraft_resources import decode_layer_png, verify_layer_png

ROOT = Path(__file__).resolve().parents[1]
ASSET_DIR = ROOT / "modules/core/src/main/resources/assets/livingrealms/textures/entity/citizen"
RENDERER = ROOT / "platform/minecraft-shared/src/client/java/io/github/f000nkkk/livingrealms/platform/minecraft/client/entity/CitizenRenderer.java"
FACE_SIZE = 16
ORDER = ("skin", "eyes", "face", "nose", "eyebrows", "lips", "hair", "age_marks", "beard")
VARIANTS = range(3)


def renderer_palette(source):
    def colors(name, count):
        match = re.search(r"\b" + name + r"\s*=\s*(\{[^}]+\}|0x[0-9a-fA-F]{8})", source)
        if not match:
            raise ValueError("Missing renderer palette: " + name)
        values = re.findall(r"0x([0-9a-fA-F]{8})", match.group(1))
        if len(values) != count:
            raise ValueError("Unexpected palette length: " + name)
        return tuple(tuple(bytes.fromhex(value)[1:]) for value in values)
    return {name: colors(name, 3) for name in ("SKIN_TINT", "LIP_TINT", "HAIR_TINT")} | {
        "GREY_HAIR": colors("GREY_HAIR", 1)
    }


def load_assets(directory):
    result = {}
    for layer, index in product(ORDER, VARIANTS):
        variant = f"layers/{layer}/{index}"
        data = (directory / (variant + ".png")).read_bytes()
        verify_layer_png(data, variant)
        result[layer, index] = decode_layer_png(data, variant)
    return result


def composite_face(assets, palette, indices, pigment, elder=False, outer=True):
    """Sample normalized front-face UV; overlay outer head locks separately."""
    if set(indices) != set(ORDER) or pigment not in VARIANTS:
        raise ValueError("Invalid visual indices")
    skin = indices["skin"]
    white = (255, 255, 255)
    output = bytearray(FACE_SIZE * FACE_SIZE * 4)

    def paint(layer, u, v, tint):
        size, pixels = assets[layer, indices[layer]]
        for y, x in product(range(FACE_SIZE), repeat=2):
            sx = (u * 2 + x) * size // 128
            sy = (v * 2 + y) * size // 128
            start = (sy * size + sx) * 4
            red, green, blue, alpha = pixels[start:start + 4]
            if alpha:
                pos = (y * FACE_SIZE + x) * 4
                output[pos:pos + 4] = bytes((red * tint[0] // 255, green * tint[1] // 255,
                                             blue * tint[2] // 255, alpha))

    for layer in ORDER:
        if layer in ("face", "nose", "age_marks"):
            tint = palette["SKIN_TINT"][skin]
        elif layer == "lips":
            tint = palette["LIP_TINT"][skin]
        elif layer in ("hair", "eyebrows", "beard"):
            tint = palette["GREY_HAIR"][0] if elder else palette["HAIR_TINT"][pigment]
        else:
            tint = white
        paint(layer, 8, 8, tint)
        if outer and layer == "hair":
            paint(layer, 40, 8, tint)
    return bytes(output)


def png(width, height, rgba):
    if len(rgba) != width * height * 4:
        raise ValueError("Invalid RGBA dimensions")
    def chunk(kind, payload):
        return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))
    stride = width * 4
    rows = b"".join(b"\0" + rgba[y * stride:(y + 1) * stride] for y in range(height))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def contact_sheet(assets, palette, zoom=4):
    if not 1 <= zoom <= 8:
        raise ValueError("Zoom must be 1..8")
    # Rows: skin and hair pigment; columns: haircut and iris color.
    cell = FACE_SIZE * zoom
    gap = zoom * 2
    width = height = 9 * (cell + gap) + gap
    rgba = bytearray(bytes((38, 42, 48, 255)) * width * height)
    for skin, pigment, hair, eyes in product(VARIANTS, repeat=4):
        row, col = skin * 3 + pigment, hair * 3 + eyes
        indices = dict.fromkeys(ORDER, 0)
        indices.update(skin=skin, hair=hair, eyes=eyes, face=col % 3, nose=row % 3, eyebrows=(row + col) % 3,
                       lips=(row + col) % 3)
        face = composite_face(assets, palette, indices, pigment)
        for y, x in product(range(cell), repeat=2):
            start = ((y // zoom) * FACE_SIZE + x // zoom) * 4
            dest = ((gap + row * (cell + gap) + y) * width + gap + col * (cell + gap) + x) * 4
            rgba[dest:dest + 4] = face[start:start + 4]
    return png(width, height, rgba)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--zoom", type=int, default=4)
    args = parser.parse_args()
    args.output.write_bytes(contact_sheet(load_assets(ASSET_DIR), renderer_palette(RENDERER.read_text(encoding="utf-8")), args.zoom))
    print("Flat UV proof written:", args.output)


if __name__ == "__main__":
    main()
