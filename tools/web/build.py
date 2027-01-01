#!/usr/bin/env python3
"""Telefon brauzerga beradigan sahifalarni yasaydi: shu papkadagi *.html + style.css + Play shrifti -> assets/web.

python3 tools/web/build.py
"""
import base64
import io
import os
import re

from fontTools import subset
from fontTools.ttLib import TTFont

HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, "..", "..", "app", "src", "main")
PHONE = "M176 16H80A24 24 0 0 0 56 40V216A24 24 0 0 0 80 240H176A24 24 0 0 0 200 216V40A24 24 0 0 0 176 16ZM80 32H176A8 8 0 0 1 184 40V184H72V40A8 8 0 0 1 80 32Z"
CORD = ('<svg class="cord" viewBox="0 0 230 34" fill="none" stroke="#2a2e33" stroke-linecap="round"><path d="M23 1v6M33 1v6" stroke-width="3"/>'
        '<path d="M28 18C28 42 60 32 100 20C140 8 180 2 180 36" stroke-width="5"/><rect x="16" y="6" width="24" height="12" rx="4" fill="#2a2e33" stroke="none"/></svg>')


def face(weight):
    font = TTFont(os.path.join(MAIN, "res", "font", "play_%d.ttf" % weight))
    options = subset.Options()
    options.flavor = "woff2"
    cutter = subset.Subsetter(options)
    cutter.populate(text="".join(map(chr, list(range(0x20, 0x7F)) + list(range(0x410, 0x450)))) + "«»Ёё×·…‘’")
    cutter.subset(font)
    font.flavor = "woff2"
    out = io.BytesIO()
    font.save(out)
    return '@font-face{font-family:Play;font-weight:%d;src:url(data:font/woff2;base64,%s) format("woff2")}' % (weight, base64.b64encode(out.getvalue()).decode())


def main():
    with open(os.path.join(HERE, "style.css"), encoding="utf-8") as handle:
        style = re.sub(r"\n", "", handle.read())
    style = face(400) + face(700) + style
    for name in ("main.html", "pin.html"):
        with open(os.path.join(HERE, name), encoding="utf-8") as handle:
            page = handle.read()
        page = page.replace("{STYLE}", style).replace("{PHONE}", PHONE).replace("{CORD}", CORD)
        with open(os.path.join(MAIN, "assets", "web", name), "w", encoding="utf-8") as handle:
            handle.write(page)
        print(name, len(page))


if __name__ == "__main__":
    main()
