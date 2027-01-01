#!/usr/bin/env python3
"""Ikonka, shrift va ilova belgisini yasaydi.

python3 tools/art/gen.py PHOSPHOR SHRIFT
  PHOSPHOR: `npm pack @phosphor-icons/core` ichidagi "assets" papkasi (MIT litsenziya)
  SHRIFT:   play-400.ttf va play-700.ttf turgan papka (Play, SIL Open Font License)
"""
import os
import re
import subprocess
import sys

from fontTools import subset
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.svgLib.path import parse_path
from fontTools.ttLib import TTFont

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "res")
HEAD = '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="%gdp" android:height="%gdp" android:viewportWidth="%g" android:viewportHeight="%g">\n'

# Rezina klavishga bosilgan belgilar kabi: to'ldirilgan (fill) uslub.
ICONS = {
    "mouse": "mouse-simple", "keyboard": "keyboard", "player": "play-pause", "screen": "monitor", "tv": "television-simple",
    "more": "dots-nine", "apps": "squares-four", "slides": "presentation", "files": "files", "folder": "folder-open",
    "power": "power", "game": "game-controller", "clipboard": "clipboard-text", "cast": "screencast",
    "settings": "gear-six", "back": "arrow-left", "close": "x", "check": "check-fat", "add": "plus", "minus": "minus", "trash": "trash",
    "edit": "pencil-simple", "search": "magnifying-glass", "volume_up": "speaker-high", "volume_down": "speaker-low", "mute": "speaker-slash",
    "previous": "skip-back", "next": "skip-forward", "rewind": "rewind", "forward": "fast-forward", "stop": "stop", "play": "play",
    "pause": "pause", "full": "corners-out", "full_exit": "corners-in", "up": "caret-up", "down": "caret-down", "left": "caret-left",
    "right": "caret-right", "enter": "arrow-elbow-down-left", "backspace": "backspace", "home": "house-simple", "menu": "list",
    "tv_back": "arrow-u-up-left", "input": "sign-in", "numpad": "numpad", "swipe": "hand-swipe-right", "air": "hand-pointing",
    "mic": "microphone", "send": "paper-plane-tilt", "usb": "usb", "globe": "globe-simple", "laptop": "laptop", "bluetooth": "bluetooth",
    "wifi": "wifi-high", "lock": "lock-simple", "moon": "moon", "restart": "arrow-clockwise", "timer": "timer",
    "screen_off": "eye-slash", "download": "download-simple", "update": "arrows-clockwise", "bug": "bug", "info": "info", "window": "app-window", "desktop": "desktop", "copy": "copy", "link": "link", "note": "note",
    "calculator": "calculator", "star": "star", "heart": "heart", "image": "image", "film": "film-strip", "music": "music-notes",
    "subtitles": "subtitles", "laser": "cursor-click", "theme": "sun", "sliders": "sliders-horizontal",
    "tap": "hand-tap", "undo": "arrow-counter-clockwise", "phone": "device-mobile", "plug": "plug", "plugs": "plugs-connected",
    "wake": "lightning", "shield": "shield-check", "warning": "warning", "book": "book-open",
    "study": "graduation-cap", "slate": "film-slate", "cup": "coffee", "rocket": "rocket", "bulb": "lightbulb",
    "document": "file-text", "table": "table",
    "news": "sparkle", "text": "text-t", "wait": "hourglass-medium", "chart": "chart-bar", "camera": "camera",
    "chevron": "caret-right", "remote": "device-mobile-speaker", "eye": "eye",
}
# Faqat chiziqli ko'rinishi aniq belgilar.
BOLD = {"back", "close", "add", "minus", "enter", "chevron", "restart", "update", "undo", "full", "full_exit", "tv_back", "menu", "search", "power"}


def vector(path, size, viewport, body):
    with open(path, "w", encoding="utf-8") as out:
        out.write(HEAD % (size, size, viewport, viewport) + body + "</vector>\n")


def without_arcs(path):
    """Compose yoylarni biroz xato ulaydi va belgida "dum" qoladi, shuning uchun yoylar Bezier chizig'iga o'giriladi."""
    pen = SVGPathPen(None, ntos=lambda v: ("%.2f" % v).rstrip("0").rstrip(".") or "0")
    parse_path(path, pen)
    return pen.getCommands()


def icons(assets):
    folder = os.path.join(RES, "drawable")
    for name in os.listdir(folder):
        if name.startswith("ic_"):
            os.remove(os.path.join(folder, name))
    for name, source in ICONS.items():
        weight = "bold" if name in BOLD else "fill"
        with open("%s/%s/%s-%s.svg" % (assets, weight, source, weight), encoding="utf-8") as handle:
            svg = handle.read()
        paths = re.findall(r'<path[^>]*\sd="([^"]+)"', svg)
        assert paths and "<circle" not in svg and svg.count("<rect") <= 1, name
        vector("%s/ic_%s.xml" % (folder, name), 24, 256,
               "".join('    <path android:fillColor="#FF000000" android:pathData="%s" />\n' % without_arcs(d) for d in paths))


# Ilova belgisi: qora sichqoncha, simi vilka bilan tugaydi. Koordinatalar 108 x 108 maydonda.
CORD = "M54 47 C54 36 43 38 43 29.5 C43 21.5 54 20.5 62 24.5"
MOUSE = "M54 46 C62.8 46 69 52.2 69 61 V70 C69 78.8 62.8 85 54 85 C45.2 85 39 78.8 39 70 V61 C39 52.2 45.2 46 54 46 Z"
WHEEL = "M54 53 A2.6 2.6 0 0 1 56.6 55.6 V62 A2.6 2.6 0 0 1 51.4 62 V55.6 A2.6 2.6 0 0 1 54 53 Z"
PLUG = "M60.5 17.5 L68 21.2 A2.5 2.5 0 0 1 69.2 24.5 L65.6 31.9 A2.5 2.5 0 0 1 62.2 33 L57.8 30.8 C54.5 29.2 53.2 25.6 54.7 22.6 L57.2 18.6 A2.5 2.5 0 0 1 60.5 17.5 Z"
PRONGS = ("M68.3 23.4 L74.6 26.5", "M65.9 28.4 L72.2 31.5")


def launcher():
    folder = os.path.join(RES, "drawable")

    def art(dark, wheel):
        body = '    <path android:pathData="%s" android:strokeColor="%s" android:strokeWidth="4.6" android:strokeLineCap="round" />\n' % (CORD, dark)
        body += "".join('    <path android:pathData="%s" android:strokeColor="%s" android:strokeWidth="2.8" android:strokeLineCap="round" />\n' % (d, dark) for d in PRONGS)
        body += '    <path android:pathData="%s" android:fillColor="%s" />\n' % (PLUG, dark)
        return body + '    <path android:fillType="evenOdd" android:pathData="%s%s" android:fillColor="%s" />\n' % (MOUSE, "" if wheel else " " + WHEEL, dark) + \
            ('    <path android:pathData="%s" android:fillColor="%s" />\n' % (WHEEL, wheel) if wheel else "")

    vector(folder + "/ic_launcher_foreground.xml", 108, 108, art("#FF17181A", "#FFFF6A13"))
    vector(folder + "/ic_launcher_mono.xml", 108, 108, art("#FF000000", None))
    # Bildirishnoma belgisi: o'sha rasm, chetlarisiz.
    inner = art("#FFFFFFFF", None).replace("    <path", "        <path")
    vector(folder + "/ic_notification.xml", 24, 24,
           '    <group android:scaleX="0.325" android:scaleY="0.325" android:translateX="-5.9" android:translateY="-4.6">\n' + inner + "    </group>\n")


def fonts(source):
    folder = os.path.join(RES, "font")
    os.makedirs(folder, exist_ok=True)
    text = "".join(map(chr, list(range(0x20, 0x7F)) + list(range(0xA0, 0x180)) + list(range(0x400, 0x500)))) + "–—‘’‚“”„•…‰‹›€→←↑↓−×·ʻʼ№"
    for weight in ("400", "700"):
        font = TTFont("%s/play-%s.ttf" % (source, weight))
        options = subset.Options()
        options.layout_features = ["kern", "liga", "tnum", "mark", "mkmk", "ccmp", "locl"]
        options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]
        cutter = subset.Subsetter(options)
        cutter.populate(text=text)
        cutter.subset(font)
        font.save("%s/play_%s.ttf" % (folder, weight))


# ---------------------------------------------------------------- kompyuter dasturi

PC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "pc", "art")
SCALES = (100, 125, 150, 175, 200, 250)
PHONE = "M176 16H80A24 24 0 0 0 56 40V216A24 24 0 0 0 80 240H176A24 24 0 0 0 200 216V40A24 24 0 0 0 176 16ZM80 32H176A8 8 0 0 1 184 40V184H72V40A8 8 0 0 1 80 32Z"


def png(svg, path, width):
    subprocess.run(["rsvg-convert", "-w", str(width), "-o", path], input=svg.encode(), check=True)


def computer():
    """Oyna sarlavhasi: ilovadagidek uzaytirgich, vilka faqat telefon ulanganda rozetkada turadi."""
    os.makedirs(PC, exist_ok=True)
    for state, inside in (("in", True), ("out", False)):
        top, shift = (96, 0) if inside else (106, 6)
        x = 54 + shift
        svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 136"><rect width="480" height="136" fill="#E4E8EB"/>'
        svg += '<path d="M0 0H480V78A22 22 0 0 1 458 100H22A22 22 0 0 1 0 78Z" fill="#FF6A13"/>'
        svg += '<circle cx="54" cy="50" r="30" fill="%s"/>' % ("#17191C" if inside else "#E25500")
        svg += '<g transform="translate(36.5 32.5) scale(0.137)"><path d="%s" fill="%s" fill-rule="evenodd"/></g>' % (PHONE, "#FF6A13" if inside else "#17181A")
        svg += '<g stroke="#2A2E33" fill="none" stroke-linecap="round"><path d="M%g %gV%g M%g %gV%g" stroke-width="3"/>' % (x - 5, top - 6, top + 2, x + 5, top - 6, top + 2)
        svg += '<path d="M%g %gC%g 142 %g 132 %g 124C%g 112 236 100 236 140" stroke-width="5"/></g>' % (x, top + 13, x, x + 44, x + 76, x + 116)
        svg += '<rect x="%g" y="%g" width="24" height="13" rx="4.5" fill="#2A2E33"/></svg>' % (x - 12, top)
        for scale in SCALES:
            png(svg, "%s/head-%s-%d.png" % (PC, state, scale), 480 * scale // 100)
    dark = '<path d="%s" fill="none" stroke="#17181A" stroke-width="4.6" stroke-linecap="round"/>' % CORD
    dark += "".join('<path d="%s" stroke="#17181A" stroke-width="2.8" stroke-linecap="round"/>' % d for d in PRONGS)
    dark += '<path d="%s" fill="#17181A"/><path d="%s" fill="#17181A"/><path d="%s" fill="#FF6A13"/>' % (PLUG, MOUSE, WHEEL)
    icon = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="12 9 84 84"><rect x="12" y="9" width="84" height="84" rx="19" fill="#FF6A13"/>%s</svg>' % dark
    from PIL import Image
    sizes = (16, 20, 24, 32, 40, 48, 64, 128, 256)
    pictures = []
    for size in sizes:
        png(icon, "/tmp/pult-%d.png" % size, size)
        pictures.append(Image.open("/tmp/pult-%d.png" % size).convert("RGBA"))
    pictures[-1].save(os.path.join(PC, "..", "pult.ico"), sizes=[(s, s) for s in sizes], append_images=pictures[:-1])
    png(icon, os.path.join(PC, "..", "pult.png"), 64)


if __name__ == "__main__":
    icons(sys.argv[1])
    launcher()
    fonts(sys.argv[2])
    computer()
