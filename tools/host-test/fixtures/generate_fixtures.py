#!/usr/bin/env python3
"""Generates the synthetic image fixtures used by the host probe test and device checks.

All fixtures are produced by this script from scratch: no third-party images, no user documents.
They are covered by the project license (GPL-2.0-or-later).

    python3 tools/host-test/fixtures/generate_fixtures.py

Requires Pillow (used only for generation; tests do not need it).
"""
import os
import sys

from PIL import Image, ImageChops, ImageDraw, ImageOps, ImageStat

HERE = os.path.dirname(os.path.abspath(__file__))


def upright_page():
    """A page-like image: border, text lines and a corner marker in the top-left."""
    w, h = 480, 640
    im = Image.new("RGB", (w, h), "white")
    d = ImageDraw.Draw(im)
    d.rectangle([10, 10, w - 11, h - 11], outline="black", width=3)
    d.rectangle([20, 20, 60, 60], fill="black")             # top-left marker
    d.text((80, 24), "M1132 OTG Print fixture", fill="black")
    for i in range(14):
        y = 100 + i * 30
        d.rectangle([40, y, w - 60 - (i % 5) * 40, y + 10], fill=(90, 90, 90))
    d.ellipse([w // 3, h - 220, 2 * w // 3, h - 80], fill=(160, 160, 160))
    return im


def orientation_source():
    """Small image with an unmistakable top-left marker and an arrow to the right."""
    w, h = 120, 80
    im = Image.new("RGB", (w, h), "white")
    d = ImageDraw.Draw(im)
    d.rectangle([4, 4, 28, 28], fill="black")               # top-left marker
    d.polygon([(w - 10, h // 2), (w - 40, h // 2 - 12), (w - 40, h // 2 + 12)], fill=(200, 30, 30))
    for i in range(6):
        d.line([40 + i * 10, 60, 45 + i * 10, 72], fill="black")
    return im


# Pillow's ImageOps.exif_transpose() applies these operations for each EXIF orientation tag.
DECODE_OP = {
    2: Image.FLIP_LEFT_RIGHT,
    3: Image.ROTATE_180,
    4: Image.FLIP_TOP_BOTTOM,
    5: Image.TRANSPOSE,
    6: Image.ROTATE_270,      # 270 CCW == 90 CW, which brings a tag-6 image upright
    7: Image.TRANSVERSE,
    8: Image.ROTATE_90,       # 90 CCW == 270 CW
}
INVERSE_OP = {
    2: Image.FLIP_LEFT_RIGHT,
    3: Image.ROTATE_180,
    4: Image.FLIP_TOP_BOTTOM,
    5: Image.TRANSPOSE,
    6: Image.ROTATE_90,
    7: Image.TRANSVERSE,
    8: Image.ROTATE_270,
}


def main():
    os.makedirs(HERE, exist_ok=True)
    upright = orientation_source()

    # One fixture per EXIF orientation: the stored pixels are the inverse transform of the upright image,
    # so a correct reader shows all eight identically.
    for tag in range(1, 9):
        stored = upright if tag == 1 else upright.transpose(INVERSE_OP[tag])
        exif = Image.Exif()
        exif[0x0112] = tag
        stored.save(os.path.join(HERE, "orient-%d.jpg" % tag), exif=exif, quality=88)

    # A page-like PNG and a photo-like JPEG without orientation.
    page = upright_page()
    page.save(os.path.join(HERE, "page.png"))
    page.convert("RGB").save(os.path.join(HERE, "photo.jpg"), quality=88)
    page.convert("RGB").save(os.path.join(HERE, "photo.webp"), quality=88)
    # BMP is uncompressed, so keep this fixture small on purpose.
    page.convert("RGB").resize((160, 120)).save(os.path.join(HERE, "photo.bmp"))

    # Animated GIF: first frame black marker on white, second frame inverted. The app prints the first frame.
    frame1 = Image.new("RGB", (160, 120), "white")
    d = ImageDraw.Draw(frame1)
    d.rectangle([6, 6, 40, 40], fill="black")
    d.text((60, 50), "frame 1", fill="black")
    frame2 = Image.new("RGB", (160, 120), "black")
    d = ImageDraw.Draw(frame2)
    d.rectangle([6, 6, 40, 40], fill="white")
    d.text((60, 50), "frame 2", fill="white")
    frame1.save(os.path.join(HERE, "animated.gif"), save_all=True,
                append_images=[frame2], duration=200, loop=0)

    # Verify the orientation fixtures against Pillow's own reader: every one must decode back to upright.
    for tag in range(1, 9):
        path = os.path.join(HERE, "orient-%d.jpg" % tag)
        with Image.open(path) as im:
            fixed = ImageOps.exif_transpose(im).convert("RGB")
            # JPEG is lossy, so compare with a small tolerance instead of exact pixels.
            mean = sum(ImageStat.Stat(ImageChops.difference(fixed, upright)).mean) / 3.0
            if mean > 8:
                sys.exit("orientation fixture %d does not decode upright (mean diff %.1f)" % (tag, mean))
    print("fixtures written to", HERE)


if __name__ == "__main__":
    main()
