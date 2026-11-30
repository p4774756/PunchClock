#!/usr/bin/env python3
"""Generate a macOS Big Sur+ Dock icon from a square PNG.

The official grid is a 1024×1024 transparent canvas with ~824×824 squircle
artwork centered (about 100px padding) and a soft drop shadow. This script
reuses the shape and shadow of the default app-icon.png so the swimsuit Dock
icon matches the already-corrected terminal icon.

If the source already has transparent corners, it is treated as a finished
template and only resized into the iconset / .icns outputs.
"""
from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

CANVAS = 1024
ART = 824
PAD = (CANVAS - ART) // 2  # 100
SHADOW_LUMA_MAX = 8
ICON_SIZES = (16, 32, 64, 128, 256, 512)
ICONSET_ENTRIES = (
    (16, "icon_16x16.png"),
    (32, "icon_16x16@2x.png"),
    (32, "icon_32x32.png"),
    (64, "icon_32x32@2x.png"),
    (128, "icon_128x128.png"),
    (256, "icon_128x128@2x.png"),
    (256, "icon_256x256.png"),
    (512, "icon_256x256@2x.png"),
    (512, "icon_512x512.png"),
    (1024, "icon_512x512@2x.png"),
)


def load_rgba(path: Path) -> Image.Image:
    return Image.open(path).convert("RGBA")


def is_full_bleed(image: Image.Image, threshold: int = 200) -> bool:
    w, h = image.size
    pix = image.load()
    corners = (
        pix[0, 0][3],
        pix[w - 1, 0][3],
        pix[0, h - 1][3],
        pix[w - 1, h - 1][3],
    )
    mid = (
        pix[w // 2, 0][3],
        pix[0, h // 2][3],
        pix[w - 1, h // 2][3],
        pix[w // 2, h - 1][3],
    )
    return min(corners + mid) >= threshold


def split_template(template: Image.Image) -> tuple[Image.Image, Image.Image]:
    """Split a padded template into coverage (body) and black-shadow alphas."""
    w, h = template.size
    pix = template.load()
    coverage = Image.new("L", (w, h), 0)
    shadow = Image.new("L", (w, h), 0)
    cp, sp = coverage.load(), shadow.load()
    for y in range(h):
        for x in range(w):
            r, g, b, a = pix[x, y]
            if a == 0:
                continue
            if max(r, g, b) <= SHADOW_LUMA_MAX:
                sp[x, y] = a
            else:
                cp[x, y] = a
    return coverage, shadow


def apply_template(source: Image.Image, template: Image.Image) -> Image.Image:
    coverage, shadow = split_template(template)
    coverage = coverage.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)
    shadow = shadow.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)

    art = source.resize((ART, ART), Image.Resampling.LANCZOS)
    body = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    body.paste(art, (PAD, PAD))

    body_px = body.load()
    cov_px = coverage.load()
    for y in range(CANVAS):
        for x in range(CANVAS):
            r, g, b, a = body_px[x, y]
            cov = cov_px[x, y]
            if a == 0 or cov == 0:
                body_px[x, y] = (0, 0, 0, 0)
            else:
                body_px[x, y] = (r, g, b, (a * cov) // 255)

    shadow_img = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    sh_px = shadow_img.load()
    sa_px = shadow.load()
    for y in range(CANVAS):
        for x in range(CANVAS):
            a = sa_px[x, y]
            if a:
                sh_px[x, y] = (0, 0, 0, a)
    return Image.alpha_composite(shadow_img, body)


def as_canvas(image: Image.Image) -> Image.Image:
    if image.size == (CANVAS, CANVAS):
        return image
    return image.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def save_sized(master: Image.Image, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    master.save(dest, "PNG")


def write_icon_sizes(master: Image.Image, out_dir: Path, prefix: str) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    for size in ICON_SIZES:
        resized = master.resize((size, size), Image.Resampling.LANCZOS)
        resized.save(out_dir / f"{prefix}-{size}.png", "PNG")


def write_icns(master: Image.Image, icns_path: Path) -> None:
    iconutil = shutil.which("iconutil")
    if not iconutil:
        print("iconutil not found; skipping .icns", file=sys.stderr)
        return
    icns_path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        iconset = Path(tmp) / "AppIcon.iconset"
        iconset.mkdir()
        for size, name in ICONSET_ENTRIES:
            master.resize((size, size), Image.Resampling.LANCZOS).save(
                iconset / name, "PNG"
            )
        subprocess.run([iconutil, "-c", "icns", str(iconset), "-o", str(icns_path)], check=True)


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--source", type=Path, required=True, help="Square source PNG")
    p.add_argument(
        "--template",
        type=Path,
        help="Existing padded macOS icon to copy shape and shadow from",
    )
    p.add_argument(
        "--already-templated",
        action="store_true",
        help="Source already has the Big Sur grid; only resize",
    )
    p.add_argument("--out-master", type=Path, help="Write 1024×1024 macOS template PNG")
    p.add_argument("--out-icons-dir", type=Path, help="Write sized PNGs here")
    p.add_argument("--icon-prefix", default="app-icon")
    p.add_argument("--icns", type=Path, help="Write .icns via iconutil")
    return p.parse_args()


def main() -> int:
    args = parse_args()
    source = load_rgba(args.source)
    already = args.already_templated or not is_full_bleed(source)
    if already:
        master = as_canvas(source)
    else:
        if not args.template:
            print("full-bleed source needs --template", file=sys.stderr)
            return 2
        master = apply_template(source, load_rgba(args.template))
    if args.out_master:
        save_sized(master, args.out_master)
    if args.out_icons_dir:
        write_icon_sizes(master, args.out_icons_dir, args.icon_prefix)
    if args.icns:
        write_icns(master, args.icns)
    return 0


if __name__ == "__main__":
    sys.exit(main())
