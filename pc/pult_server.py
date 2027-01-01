#!/usr/bin/env python3
"""Pult Sichqoncha - kompyuter dasturi.

Telefondan kelgan buyruqlarni sichqoncha va klaviatura harakatlariga aylantiradi.
Ulanish yo'llari: Wi-Fi, telefon hotspoti, USB modem (TCP) va Bluetooth (RFCOMM, juftlangan telefon).
Hozircha faqat Windows qo'llab-quvvatlanadi (qo'shimcha kutubxona kerak emas).

Protokol (matnli, har qator '\\n' bilan tugaydi):
  PC -> telefon : HELLO <nonce>, OK <nom-base64>, NO
  telefon -> PC : AUTH <hmac-sha256(kod, nonce)>, M dx dy, S v h, B mask 0|1,
                  K modifiers usage, C usage, T <matn-base64>
  UDP qidiruv   : telefon "PULT?" yuboradi, PC "PULT! <tcp-port> <nom-base64>" deb javob beradi.
  Bluetooth     : PC telefondagi xizmatga (BT_SERVICE_UUID) ulanadi, "PCBT <nom-base64>" yuboradi,
                  telefon "READY" deb javob beradi, keyin yuqoridagi buyruqlar keladi (kod kerak emas:
                  telefon va kompyuter Bluetooth orqali juftlangan bo'lishi shart).
  Telefonga     : PC telefonga o'zi ulanadi (Windows xavfsizlik devori chiquvchi ulanishni to'smaydi):
                  telefon "PHONE <nonce>", PC "PC <hmac(kod, 'pc:'+nonce)> <nonce2> <nom-base64>",
                  telefon "AUTH <hmac(kod, nonce2)>" yoki "NO" / "BUSY", PC "OK <nom-base64>", keyin buyruqlar.
                  Telefonni qidirish: PC UDP "PULTPC?" yuboradi, telefon "PULTPHONE! <tcp-port>" deb javob beradi.
  Fayl          : "G <port> <yo'l> <0|1 ochish> <nom-base64>" - PC faylni telefonning HTTP serveridan oladi.
  Aloqa         : telefon "P" yuboradi, PC "P" deb javob beradi (uzilgan aloqani tez sezish uchun).
  3.0 qo'shimchalari (telefon -> PC): "A x y" kursorni ekran nuqtasiga qo'yish (0..65535), "H usage 0|1" tugmani bosib
                  turish, "R <b64>" dastur yoki sayt ochish, "W <amal> <soniya>" quvvat, "V <eni> <sifat> <0|1 albatta>" bitta
                  ekran rasmi, "X <b64>" / "Y" buferni yozish / o'qish, "J 0|1" Windows bilan ochilish.
  4.0: HELLO/PHONE dagi son 64 xonali bo'lsa, u ochiq kalit: javoban "SAFE <ochiq kalit>" keladi va shu yerdan boshlab
                  hamma narsa shifrlanadi (pult_safe.py). Ichida: "AUTH <isbot>", "OK <nom> <isbot>", "PC <isbot> <nom>",
                  "KEY <12 harf>". Yangi buyruqlar: "L [0..100]" va "L m 0|1" ovoz, "Q [raqam focus|close]" oynalar,
                  "N <port> <yo'l> <sha256> <kalit>" dasturni yangilash; "G" va "U" oxirida fayl kaliti.
  PC -> telefon : "I <b64: kalit=qiymat qatorlari>" kompyuter haqida, "F <eni> <bo'yi> <b64 jpeg>" ("=" o'zgarmadi,
                  "-" olib bo'lmadi), "Y <b64>" bufer, "U <n>" telefonga fayl yuborishga ruxsat so'rash
                  (telefon "U <n> <port> <yo'l>" deb javob beradi, fayl HTTP POST bilan ketadi).
"""
import argparse
import base64
import ctypes as _ct
import hashlib
import hmac
import http.client
import os
import re
import secrets
import socket
import struct
import subprocess
import sys
import threading
import time
import uuid
import zlib
from urllib.parse import quote

import pult_pc
import pult_safe

VERSION = 4

DISCOVERY_PORT = 47821
TCP_PORT = 47822
MAX_LINE = 4096
MAX_COMMAND_LINE = 400000
MAX_TEXT_CHARS = 2000
MAX_MOVE = 10000
CODE_LENGTH = 6
KEY_LENGTH = 12
KEY_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
PUBLIC_KEY = re.compile(r"^[0-9a-f]{64}$")
MAX_FAILS = 5
FAIL_WINDOW_SECONDS = 60.0
BT_SERVICE_UUID = "6f1c2a9e-4b7d-4c3a-9f52-7a1d3e8b5c41"
BT_RETRY_SECONDS = 4.0
PHONE_PORT = 47823
PHONE_RETRY_SECONDS = 3.0
PHONE_CONNECT_TIMEOUT = 2.0
PING_TIMEOUT_SECONDS = 20.0
SWEEP_ROUNDS = 3
MAX_PARALLEL_FILES = 3
FILE_PATH = re.compile(r"^/d/[A-Za-z0-9_-]{16,64}$")
UPLOAD_PATH = re.compile(r"^/u/[A-Za-z0-9_-]{16,64}$")
INFO_SECONDS = 60.0
SAME_FRAME_WAIT_SECONDS = 1.0
UPLOAD_TICKET_SECONDS = 10.0
# The phone puts the code and its own address into the file name of the program it hands out.
LAUNCH_NAME = re.compile(r"PultServer-(\d{6})([A-Z2-7]{12})?-(\d{1,3}(?:\.\d{1,3}){3})(?!\d)", re.IGNORECASE)
# Only documents and media are opened on request, never programs or scripts.
OPENABLE = frozenset((
    "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic",
    "mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "mp3", "wav", "ogg", "m4a", "flac", "aac",
    "pdf", "txt", "docx", "xlsx", "pptx", "odt", "ods", "odp",
))

MOD_CTRL = 0x01
MOD_SHIFT = 0x02
MOD_ALT = 0x04
MOD_GUI = 0x08

BUTTON_MASKS = (1, 2, 4)

# Modifier keys that can be held down like ordinary keys: usage -> (virtual key, extended)
HOLD_MODIFIERS = {
    0xE0: (0xA2, False),  # left ctrl
    0xE1: (0xA0, False),  # left shift
    0xE2: (0xA4, False),  # left alt
    0xE3: (0x5B, True),   # left win
}

# HID usage -> (Windows virtual key, extended key flag)
_PUNCTUATION = {
    0x28: (0x0D, False),  # Enter
    0x29: (0x1B, False),  # Escape
    0x2A: (0x08, False),  # Backspace
    0x2B: (0x09, False),  # Tab
    0x2C: (0x20, False),  # Space
    0x2D: (0xBD, False),  # -
    0x2E: (0xBB, False),  # =
    0x2F: (0xDB, False),  # [
    0x30: (0xDD, False),  # ]
    0x31: (0xDC, False),  # backslash
    0x33: (0xBA, False),  # ;
    0x34: (0xDE, False),  # '
    0x35: (0xC0, False),  # `
    0x36: (0xBC, False),  # ,
    0x37: (0xBE, False),  # .
    0x38: (0xBF, False),  # /
    0x4A: (0x24, True),   # Home
    0x4B: (0x21, True),   # Page Up
    0x4C: (0x2E, True),   # Delete
    0x4D: (0x23, True),   # End
    0x4E: (0x22, True),   # Page Down
    0x4F: (0x27, True),   # Right
    0x50: (0x25, True),   # Left
    0x51: (0x28, True),   # Down
    0x52: (0x26, True),   # Up
    0x39: (0x14, False),  # Caps Lock
    0x46: (0x2C, True),   # Print Screen
    0x49: (0x2D, True),   # Insert
    0x65: (0x5D, True),   # Menu (application key)
}

# modifier bit -> (virtual key, extended)
MODIFIER_KEYS = (
    (MOD_CTRL, 0x11, False),
    (MOD_SHIFT, 0x10, False),
    (MOD_ALT, 0x12, False),
    (MOD_GUI, 0x5B, True),
)

# HID consumer usage -> virtual key
CONSUMER_KEYS = {
    0xE9: 0xAF,  # volume up
    0xEA: 0xAE,  # volume down
    0xE2: 0xAD,  # mute
    0xCD: 0xB3,  # play/pause
    0xB5: 0xB0,  # next track
    0xB6: 0xB1,  # previous track
    0xB7: 0xB2,  # stop
    0x223: 0xAC,  # browser home
}


def usage_to_vk(usage):
    """Returns (virtual_key, extended) for a HID keyboard usage, or None."""
    if 0x04 <= usage <= 0x1D:
        return (0x41 + usage - 0x04, False)
    if 0x1E <= usage <= 0x26:
        return (0x31 + usage - 0x1E, False)
    if usage == 0x27:
        return (0x30, False)
    if 0x3A <= usage <= 0x45:
        return (0x70 + usage - 0x3A, False)
    return HOLD_MODIFIERS.get(usage) or _PUNCTUATION.get(usage)


def b64(text):
    return base64.b64encode(text.encode("utf-8")).decode("ascii")


def unb64(value):
    return base64.b64decode(value.encode("ascii"), validate=True).decode("utf-8")


def hmac_hex(code, nonce):
    return hmac.new(code.encode("utf-8"), nonce.encode("utf-8"), hashlib.sha256).hexdigest()


def verify_auth(code, line, nonce):
    try:
        text = line.decode("ascii").strip()
    except UnicodeError:
        return False
    parts = text.split(" ")
    if len(parts) != 2 or parts[0] != "AUTH":
        return False
    return hmac.compare_digest(parts[1], hmac_hex(code, nonce))


def parse_command(line):
    """Parses one command line. Returns a tuple like ('move', dx, dy) or None when invalid."""
    parts = line.strip().split(" ")
    cmd = parts[0]
    try:
        if cmd == "M" and len(parts) == 3:
            dx, dy = int(parts[1]), int(parts[2])
            if abs(dx) > MAX_MOVE or abs(dy) > MAX_MOVE:
                return None
            return ("move", dx, dy)
        if cmd == "S" and len(parts) == 3:
            vertical, horizontal = int(parts[1]), int(parts[2])
            if abs(vertical) > 1000 or abs(horizontal) > 1000:
                return None
            return ("scroll", vertical, horizontal)
        if cmd == "B" and len(parts) == 3:
            mask, down = int(parts[1]), int(parts[2])
            if mask not in BUTTON_MASKS or down not in (0, 1):
                return None
            return ("button", mask, down == 1)
        if cmd == "K" and len(parts) == 3:
            modifiers, usage = int(parts[1]), int(parts[2])
            if not (0 <= modifiers <= 0x0F and 0 <= usage <= 0xFF):
                return None
            return ("key", modifiers, usage)
        if cmd == "C" and len(parts) == 2:
            usage = int(parts[1])
            if usage not in CONSUMER_KEYS:
                return None
            return ("consumer", usage)
        if cmd == "T" and len(parts) == 2:
            text = unb64(parts[1])
            if len(text) > MAX_TEXT_CHARS:
                return None
            return ("text", text)
        if cmd == "P" and len(parts) == 1:
            return ("ping",)
        if cmd == "A" and len(parts) == 3:
            x, y = int(parts[1]), int(parts[2])
            if not (0 <= x <= 65535 and 0 <= y <= 65535):
                return None
            return ("moveto", x, y)
        if cmd == "H" and len(parts) == 3:
            usage, down = int(parts[1]), int(parts[2])
            if usage_to_vk(usage) is None or down not in (0, 1):
                return None
            return ("hold", usage, down == 1)
        if cmd == "R" and len(parts) == 2:
            target = unb64(parts[1])
            return ("run", target) if pult_pc.can_run(target) else None
        if cmd == "W" and len(parts) == 3:
            action, seconds = parts[1], int(parts[2])
            if action not in pult_pc.POWER_ACTIONS or not 0 <= seconds <= pult_pc.MAX_DELAY_SECONDS:
                return None
            return ("power", action, seconds)
        if cmd == "V" and len(parts) == 4:
            width, quality, fresh = int(parts[1]), int(parts[2]), int(parts[3])
            if not (320 <= width <= 2560 and 10 <= quality <= 95 and fresh in (0, 1)):
                return None
            return ("frame", width, quality, fresh == 1)
        if cmd == "X" and len(parts) == 2:
            text = unb64(parts[1])
            return ("setclip", text) if len(text) <= pult_pc.CLIPBOARD_CHARS else None
        if cmd == "Y" and len(parts) == 1:
            return ("getclip",)
        if cmd == "J" and len(parts) == 2 and parts[1] in ("0", "1"):
            return ("autostart", parts[1] == "1")
        if cmd == "U" and len(parts) in (4, 5):
            number, port, path = int(parts[1]), int(parts[2]), parts[3]
            if not 1 <= port <= 65535 or not UPLOAD_PATH.match(path):
                return None
            return ("upload", number, port, path, file_key(parts, 4))
        if cmd == "G" and len(parts) in (5, 6):
            port, path, open_after = int(parts[1]), parts[2], int(parts[3])
            name = unb64(parts[4])
            if not 1 <= port <= 65535 or not FILE_PATH.match(path) or open_after not in (0, 1) or not name:
                return None
            return ("fetch", port, path, open_after == 1, name, file_key(parts, 5))
        if cmd == "N" and len(parts) == 5:
            port, path, digest = int(parts[1]), parts[2], parts[3]
            if not 1 <= port <= 65535 or not FILE_PATH.match(path) or not PUBLIC_KEY.match(digest):
                return None
            return ("update", port, path, digest, file_key(parts, 4))
        if cmd == "L" and len(parts) == 1:
            return ("volume", None)
        if cmd == "L" and len(parts) == 2 and 0 <= int(parts[1]) <= 100:
            return ("volume", int(parts[1]))
        if cmd == "L" and len(parts) == 3 and parts[1] == "m" and parts[2] in ("0", "1"):
            return ("mute", parts[2] == "1")
        if cmd == "Q" and len(parts) == 1:
            return ("windows",)
        if cmd == "Q" and len(parts) == 3 and parts[2] in ("focus", "close"):
            return ("window", int(parts[1]), parts[2])
    except (ValueError, UnicodeError):
        return None
    return None


def file_key(parts, index):
    """The key of a closed file at the end of a command, or None when the file travels open."""
    if len(parts) <= index:
        return None
    if not PUBLIC_KEY.match(parts[index]):
        raise ValueError("fayl kaliti noto'g'ri")
    return parts[index]


def is_secret(text):
    """A code of six digits, with or without the twelve letters that make it impossible to guess."""
    code, key = text[:CODE_LENGTH], text[CODE_LENGTH:]
    return len(code) == CODE_LENGTH and code.isdigit() and \
        (not key or (len(key) == KEY_LENGTH and all(c in KEY_LETTERS for c in key)))


def with_key(text):
    return text if len(text) > CODE_LENGTH else text + "".join(secrets.choice(KEY_LETTERS) for _ in range(KEY_LENGTH))


def parse_launch_name(path):
    """Returns (secret, phone address) written into the program's file name by the phone, or (None, None)."""
    match = LAUNCH_NAME.search(os.path.basename(path.replace("\\", "/")))
    if match is None:
        return (None, None)
    secret = match.group(1) + (match.group(2) or "").upper()
    if any(int(part) > 255 for part in match.group(3).split(".")):
        return (secret, None)
    return (secret, match.group(3))


_RESERVED = re.compile(r"^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\..*)?$", re.IGNORECASE)


def safe_name(name):
    """A file name that is safe on Windows and can never leave the download folder."""
    value = re.sub(r'[\x00-\x1f<>:"/\\|?*]', "_", name).strip(" .")
    if not value:
        value = "fayl"
    if _RESERVED.match(value):
        value = "_" + value
    if len(value) > 120:
        stem, ext = os.path.splitext(value)
        ext = ext[:12]
        value = stem[:120 - len(ext)] + ext
    return value


def free_path(folder, name):
    stem, ext = os.path.splitext(name)
    candidate = os.path.join(folder, name)
    number = 1
    while os.path.exists(candidate) or os.path.exists(candidate + ".part"):
        candidate = os.path.join(folder, "%s (%d)%s" % (stem, number, ext))
        number += 1
    return candidate


def can_open(path):
    return os.path.splitext(path)[1].lower().lstrip(".") in OPENABLE


def download_dir():
    base = None
    if sys.platform == "win32":
        import winreg
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER,
                                r"Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders") as key:
                value, _ = winreg.QueryValueEx(key, "{374DE290-123F-4565-9164-39C4925E467B}")
                base = os.path.expandvars(value)
        except OSError:
            base = None
    if not base or not os.path.isdir(base):
        base = os.path.join(os.path.expanduser("~"), "Downloads")
    return os.path.join(base, "Pult")


def open_file(path):
    if sys.platform == "win32":
        os.startfile(path)


class FileFetcher(object):
    """Downloads files the connected phone offers; runs beside the mouse commands."""

    def __init__(self, log=print, folder=None, opener=open_file):
        self.log = log
        self.folder = folder
        self.opener = opener
        self._slots = threading.Semaphore(MAX_PARALLEL_FILES)
        self._names = threading.Lock()

    def fetch_async(self, host, port, path, open_after, name, key=None):
        thread = threading.Thread(target=self.fetch, args=(host, port, path, open_after, name, key), daemon=True)
        thread.start()
        return thread

    def fetch(self, host, port, path, open_after, name, key=None):
        with self._slots:
            part = None
            connection = http.client.HTTPConnection(host, port, timeout=30)
            try:
                folder = self.folder or download_dir()
                os.makedirs(folder, exist_ok=True)
                connection.request("GET", path)
                response = connection.getresponse()
                if response.status != 200:
                    self.log("Faylni olib bo'lmadi (%d): %s" % (response.status, name))
                    return None
                with self._names:
                    target = free_path(folder, safe_name(name))
                    part = target + ".part"
                    handle = open(part, "wb")
                self.log("Fayl olinmoqda: %s" % os.path.basename(target))
                with handle:
                    copy_body(response, handle, key)
                os.replace(part, target)
                part = None
                self.log("Fayl saqlandi: %s" % target)
                if open_after:
                    if can_open(target):
                        self.opener(target)
                    else:
                        self.log("Bu turdagi fayl o'zi ochilmaydi, papkadan oching.")
                return target
            except (OSError, ValueError, http.client.HTTPException) as exc:
                self.log("Faylni olishda xato: %s" % exc)
                return None
            finally:
                connection.close()
                if part is not None:
                    try:
                        os.remove(part)
                    except OSError:
                        pass


def copy_body(response, handle, key=None):
    """Writes the answer of the phone into a file; a closed file is opened piece by piece. Returns the SHA-256."""
    digest = hashlib.sha256()
    expected = response.getheader("Content-Length")
    total = 0
    if key is not None:
        box = pult_safe.file_box(key)
        while True:
            closed = pult_safe.read_box(response.read, pult_safe.FILE_CHUNK + pult_safe.TAG)
            if not closed:
                raise OSError("fayl to'liq kelmadi")
            chunk = box.open(closed)
            if not chunk:
                return digest.hexdigest()
            handle.write(chunk)
            digest.update(chunk)
    while True:
        chunk = response.read(262144)
        if not chunk:
            break
        handle.write(chunk)
        digest.update(chunk)
        total += len(chunk)
    if expected is not None and total != int(expected):
        raise OSError("fayl to'liq kelmadi")
    return digest.hexdigest()


class Injector(object):
    def move(self, dx, dy):
        raise NotImplementedError

    def scroll(self, vertical, horizontal):
        raise NotImplementedError

    def button(self, mask, down):
        raise NotImplementedError

    def key(self, modifiers, usage):
        raise NotImplementedError

    def move_to(self, x, y):
        raise NotImplementedError

    def hold(self, usage, down):
        raise NotImplementedError

    def consumer(self, usage):
        raise NotImplementedError

    def text(self, text):
        raise NotImplementedError


class DryRunInjector(Injector):
    """Records events instead of pressing keys (for tests and --dry-run)."""

    def __init__(self, echo=False):
        self.events = []
        self.echo = echo
        self._lock = threading.Lock()

    def _add(self, *event):
        with self._lock:
            self.events.append(event)
        if self.echo:
            print("  ->", event)

    def move(self, dx, dy):
        self._add("move", dx, dy)

    def scroll(self, vertical, horizontal):
        self._add("scroll", vertical, horizontal)

    def button(self, mask, down):
        self._add("button", mask, down)

    def key(self, modifiers, usage):
        self._add("key", modifiers, usage)

    def move_to(self, x, y):
        self._add("moveto", x, y)

    def hold(self, usage, down):
        self._add("hold", usage, down)

    def consumer(self, usage):
        self._add("consumer", usage)

    def text(self, text):
        self._add("text", text)

    def snapshot(self):
        with self._lock:
            return list(self.events)


if sys.platform == "win32":
    import ctypes
    from ctypes import wintypes

    _ULONG_PTR = wintypes.WPARAM

    class _MOUSEINPUT(ctypes.Structure):
        _fields_ = [
            ("dx", wintypes.LONG),
            ("dy", wintypes.LONG),
            ("mouseData", wintypes.DWORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", _ULONG_PTR),
        ]

    class _KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", wintypes.WORD),
            ("wScan", wintypes.WORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", _ULONG_PTR),
        ]

    class _HARDWAREINPUT(ctypes.Structure):
        _fields_ = [
            ("uMsg", wintypes.DWORD),
            ("wParamL", wintypes.WORD),
            ("wParamH", wintypes.WORD),
        ]

    class _INPUTUNION(ctypes.Union):
        _fields_ = [("mi", _MOUSEINPUT), ("ki", _KEYBDINPUT), ("hi", _HARDWAREINPUT)]

    class _INPUT(ctypes.Structure):
        _anonymous_ = ("u",)
        _fields_ = [("type", wintypes.DWORD), ("u", _INPUTUNION)]

    class WindowsInjector(Injector):
        INPUT_MOUSE = 0
        INPUT_KEYBOARD = 1
        MOUSEEVENTF_MOVE = 0x0001
        MOUSEEVENTF_WHEEL = 0x0800
        MOUSEEVENTF_HWHEEL = 0x1000
        KEYEVENTF_EXTENDEDKEY = 0x0001
        KEYEVENTF_KEYUP = 0x0002
        KEYEVENTF_UNICODE = 0x0004
        KEYEVENTF_SCANCODE = 0x0008
        MOUSEEVENTF_ABSOLUTE = 0x8000
        BUTTON_FLAGS = {
            1: (0x0002, 0x0004),  # left down, left up
            2: (0x0008, 0x0010),  # right
            4: (0x0020, 0x0040),  # middle
        }

        def __init__(self):
            self._user32 = ctypes.WinDLL("user32", use_last_error=True)
            self._user32.SendInput.argtypes = [wintypes.UINT, ctypes.POINTER(_INPUT), ctypes.c_int]
            self._user32.SendInput.restype = wintypes.UINT
            self._user32.MapVirtualKeyW.argtypes = [wintypes.UINT, wintypes.UINT]
            self._user32.MapVirtualKeyW.restype = wintypes.UINT
            self._lock = threading.Lock()

        def _send(self, inputs):
            count = len(inputs)
            if count == 0:
                return
            array = (_INPUT * count)(*inputs)
            with self._lock:
                self._user32.SendInput(count, array, ctypes.sizeof(_INPUT))

        def _mouse(self, flags, dx=0, dy=0, data=0):
            item = _INPUT()
            item.type = self.INPUT_MOUSE
            item.mi.dx = dx
            item.mi.dy = dy
            item.mi.mouseData = data & 0xFFFFFFFF
            item.mi.dwFlags = flags
            return item

        def _key(self, vk, extended, up, scan=0, unicode_char=False):
            item = _INPUT()
            item.type = self.INPUT_KEYBOARD
            item.ki.wVk = 0 if unicode_char else vk
            item.ki.wScan = scan
            flags = 0
            if extended:
                flags |= self.KEYEVENTF_EXTENDEDKEY
            if up:
                flags |= self.KEYEVENTF_KEYUP
            if unicode_char:
                flags |= self.KEYEVENTF_UNICODE
            item.ki.dwFlags = flags
            return item

        def move(self, dx, dy):
            self._send([self._mouse(self.MOUSEEVENTF_MOVE, dx, dy)])

        def move_to(self, x, y):
            self._send([self._mouse(self.MOUSEEVENTF_MOVE | self.MOUSEEVENTF_ABSOLUTE, x, y)])

        def hold(self, usage, down):
            """Presses or releases one key. Games read scan codes, so the key is sent as one."""
            mapped = usage_to_vk(usage)
            if mapped is None:
                return
            scan = self._user32.MapVirtualKeyW(mapped[0], 0)
            item = self._key(mapped[0], mapped[1], not down, scan=scan)
            if scan:
                item.ki.dwFlags |= self.KEYEVENTF_SCANCODE
            self._send([item])

        def scroll(self, vertical, horizontal):
            events = []
            if vertical:
                events.append(self._mouse(self.MOUSEEVENTF_WHEEL, data=vertical * 120))
            if horizontal:
                events.append(self._mouse(self.MOUSEEVENTF_HWHEEL, data=horizontal * 120))
            self._send(events)

        def button(self, mask, down):
            flags = self.BUTTON_FLAGS.get(mask)
            if flags is None:
                return
            self._send([self._mouse(flags[0] if down else flags[1])])

        def key(self, modifiers, usage):
            events = []
            pressed = []
            for bit, vk, ext in MODIFIER_KEYS:
                if modifiers & bit:
                    events.append(self._key(vk, ext, False))
                    pressed.append((vk, ext))
            mapped = usage_to_vk(usage) if usage else None
            if mapped is not None:
                events.append(self._key(mapped[0], mapped[1], False))
                events.append(self._key(mapped[0], mapped[1], True))
            for vk, ext in reversed(pressed):
                events.append(self._key(vk, ext, True))
            self._send(events)

        def consumer(self, usage):
            vk = CONSUMER_KEYS.get(usage)
            if vk is None:
                return
            self._send([self._key(vk, True, False), self._key(vk, True, True)])

        def text(self, text):
            """Types any characters; line breaks and tabs are pressed as keys, because programs expect them so."""
            for part in re.split("([\n\t])", text.replace("\r\n", "\n")):
                if part in ("\n", "\t"):
                    self.key(0, 0x28 if part == "\n" else 0x2B)
                elif part:
                    self._characters(part)

        def _characters(self, text):
            data = text.encode("utf-16-le")
            events = []
            for i in range(0, len(data), 2):
                unit = data[i] | (data[i + 1] << 8)
                events.append(self._key(0, False, False, scan=unit, unicode_char=True))
                events.append(self._key(0, False, True, scan=unit, unicode_char=True))
            self._send(events)


def allow_quick_restart(sock):
    """SO_REUSEADDR lets two programs share one port on Windows, so there the port is taken exclusively."""
    if sys.platform == "win32":
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
    else:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)


class Wire(object):
    """The network link to one phone: open lines first, closed pieces after both sides exchanged keys."""

    def __init__(self, conn):
        self.conn = conn
        self.reader = conn.makefile("rb")
        self._incoming = None
        self._outgoing = None
        self._lock = threading.Lock()

    @property
    def sealed(self):
        return self._outgoing is not None

    def seal(self, keys):
        self._incoming = pult_safe.Box(*keys.incoming)
        self._outgoing = pult_safe.Box(*keys.outgoing)

    def read_line(self, limit=MAX_COMMAND_LINE):
        """Returns b"" when the link is closed or the line is too long."""
        if self._incoming is None:
            line = self.reader.readline(limit + 1)
            return line if len(line) <= limit else b""
        while True:
            closed = pult_safe.read_box(self.reader.read, limit + 64)
            if not closed:
                return b""
            data = self._incoming.open(closed)
            if data[:1] == bytes([pult_safe.LINE]):
                return data[1:] + b"\n"

    def send_line(self, text):
        data = text.encode("ascii")
        self._send(bytes([pult_safe.LINE]) + data if self.sealed else data + b"\n")

    def send_picture(self, width, height, jpeg):
        if self.sealed:
            self._send(struct.pack(">BHH", pult_safe.PICTURE, width, height) + jpeg)
        else:
            self._send(("F %d %d %s\n" % (width, height, base64.b64encode(jpeg).decode("ascii"))).encode("ascii"))

    def _send(self, data):
        with self._lock:
            self.conn.sendall(self._outgoing.close(data) if self.sealed else data)


class BluetoothWire(object):
    """Bluetooth closes the link itself after pairing, so the lines stay as they are."""

    sealed = False

    def __init__(self, send, read_line):
        self._send = send
        self.read_line = read_line
        self._lock = threading.Lock()

    def send_line(self, text):
        with self._lock:
            self._send((text + "\n").encode("ascii"))

    def send_picture(self, width, height, jpeg):
        raise OSError("Bluetooth orqali rasm yuborilmaydi")


class Session(object):
    """One authenticated phone: answers it, sends it pictures of the screen and files, releases held keys at the end."""

    def __init__(self, server, wire, peer=None, local_ip=None, set_timeout=None):
        self.server = server
        self.tools = server.tools
        self.peer = peer
        self.local_ip = local_ip
        self.held = set()
        self.held_keys = set()
        self.wire = wire
        self._set_timeout = set_timeout
        self._closed = threading.Event()
        self._wake = threading.Condition()
        self._wanted = None
        self._info_due = True
        self._last_frame = None
        self._uploads = {}
        self._uploads_lock = threading.Lock()
        self._upload_number = 0
        self._worker = threading.Thread(target=self._work, daemon=True)

    def start(self):
        self._worker.start()

    def close(self):
        self._closed.set()
        with self._wake:
            self._wake.notify_all()
        for key in list(self.held_keys):
            self.server.guard(self.server.injector.hold, key, False)
        self.held_keys.clear()
        self.server.release_buttons(self.held)

    def send(self, line):
        self.wire.send_line(line)

    # ----- answers -----
    def pong(self):
        # Older phone apps never ping; only a phone that pings is expected to keep doing so.
        if self._set_timeout is not None:
            self._set_timeout(PING_TIMEOUT_SECONDS)
        self.send("P")

    def info(self):
        lines = ["v=%d" % VERSION, "os=windows" if sys.platform == "win32" else "os=other"]
        features = ["keys", "clip", "run", "power"]
        if self.peer is not None:
            features.append("files")
            if self.tools.has_screen:
                features.append("screen")
            if self.server.updater is not None and self.wire.sealed:
                features.append("update")
        if self.tools.volume() is not None:
            features.append("volume")
        features.append("windows")
        lines.append("can=" + ",".join(features))
        battery = self.tools.battery()
        if battery is not None:
            lines += ["bat=%d" % battery[0], "ac=%d" % int(battery[1])]
        if self.local_ip:
            mac = self.tools.mac(self.local_ip)
            if mac:
                lines.append("mac=" + mac)
        lines.append("auto=%d" % int(self.tools.autostart_enabled()))
        lines.append("safe=%d" % int(self.wire.sealed))
        return "I " + b64("\n".join(lines))

    def volume(self):
        """"L <0..100> <0|1 muted>", or "L - 0" when the computer has no sound."""
        state = self.server.guard(self.tools.volume)
        return "L - 0" if state is None else "L %d %d" % (state[0], int(state[1]))

    def windows(self):
        rows = self.server.guard(self.tools.windows) or []
        return "Q " + b64("\n".join("%d\t%s" % (handle, " ".join(title.split())[:120]) for handle, title in rows[:40]))

    def refresh_info(self):
        with self._wake:
            self._info_due = True
            self._wake.notify_all()

    def want_frame(self, width, quality, fresh):
        with self._wake:
            self._wanted = (width, quality, fresh)
            self._wake.notify_all()

    def _work(self):
        """Pictures and status go through their own thread, so that the mouse never waits for them."""
        try:
            while not self._closed.is_set():
                with self._wake:
                    if self._wanted is None and not self._info_due:
                        if not self._wake.wait(INFO_SECONDS):
                            self._info_due = True
                    wanted, self._wanted = self._wanted, None
                    info, self._info_due = self._info_due, False
                if self._closed.is_set():
                    return
                if info:
                    self.send(self.info())
                if wanted is not None:
                    self._frame(*wanted)
        except (OSError, ValueError) as exc:
            if not self._closed.is_set():
                self.server.log("Telefonga yuborib bo'lmadi: %s" % exc)

    def _frame(self, width, quality, fresh):
        """One answer for one request. [fresh]: the phone has no picture yet, so an unchanged one must be sent too."""
        if fresh:
            self._last_frame = None
        end = time.monotonic() + SAME_FRAME_WAIT_SECONDS
        while True:
            frame = self.tools.frame(width, quality)
            if frame is None:
                self._last_frame = None
                self.send("F 0 0 -")
                return
            mark = (frame[0], zlib.crc32(frame[2]))
            if mark != self._last_frame:
                self._last_frame = mark
                self.wire.send_picture(*frame)
                return
            if self._closed.is_set() or time.monotonic() >= end:
                self.send("F 0 0 =")
                return
            time.sleep(0.05)

    # ----- files to the phone -----
    def upload(self, paths):
        """Sends files to the phone one after another; returns how many arrived."""
        with self._uploads_lock:
            self._upload_number += 1
            number = self._upload_number
            waiter = [threading.Event(), None]
            self._uploads[number] = waiter
        try:
            self.send("U %d" % number)
            if not waiter[0].wait(UPLOAD_TICKET_SECONDS):
                self.server.log("Telefon fayl qabul qilishga javob bermadi.")
                return 0
        finally:
            with self._uploads_lock:
                self._uploads.pop(number, None)
        port, path, key = waiter[1]
        return sum(1 for item in paths if upload_file(self.peer, port, path, item, self.server.log, key))

    def on_upload_ticket(self, number, port, path, key=None):
        with self._uploads_lock:
            waiter = self._uploads.get(number)
        if waiter is not None:
            waiter[1] = (port, path, key)
            waiter[0].set()


def upload_file(host, port, path, item, log, key=None):
    name = os.path.basename(item)
    connection = http.client.HTTPConnection(host, port, timeout=30)
    try:
        size = os.path.getsize(item)
        with open(item, "rb") as handle:
            log("Telefonga yuborilmoqda: %s" % name)
            body, length, target = handle, size, "%s?name=%s" % (path, quote(name, safe=""))
            if key is not None:
                # Each file of a batch gets a key of its own, made from the key of the batch.
                number = secrets.token_hex(16)
                one = hmac.new(bytes.fromhex(key), number.encode("ascii"), hashlib.sha256).hexdigest()
                body, length = pult_safe.SealedFile(handle, pult_safe.file_box(one)), pult_safe.sealed_size(size)
                target += "&sealed=%s&size=%d" % (number, size)
            connection.request("POST", target, body=body,
                               headers={"X-Pult": "1", "Content-Length": str(length),
                                        "Content-Type": "application/octet-stream"})
            status = connection.getresponse().status
        log(("Telefonga yetib bordi: %s" if status == 200 else "Telefon faylni saqlay olmadi: %s") % name)
        return status == 200
    except (OSError, http.client.HTTPException) as exc:
        log("Faylni yuborishda xato: %s (%s)" % (name, exc))
        return False
    finally:
        connection.close()


class Server(object):
    def __init__(self, injector, code, name, tcp_port=TCP_PORT, discovery_port=DISCOVERY_PORT,
                 bind="0.0.0.0", log=print, fetcher=None, tools=None, updater=None):
        self.injector = injector
        self.tools = tools if tools is not None else pult_pc.DryRunTools()
        self.sessions = []
        self.fetcher = fetcher if fetcher is not None else FileFetcher(log)
        self._active_lock = threading.Lock()
        self.updater = updater
        self.secret = with_key(code)
        self.code = self.secret[:CODE_LENGTH]
        self.name = name
        self.bind = bind
        self.tcp_port = tcp_port
        self.discovery_port = discovery_port
        self.log = log
        self._stop = threading.Event()
        self._tcp = None
        self._udp = None
        self._threads = []
        self._fails = {}
        self._fails_lock = threading.Lock()

    # ----- lifecycle -----
    def start(self):
        self._tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        allow_quick_restart(self._tcp)
        self._tcp.bind((self.bind, self.tcp_port))
        self._tcp.listen(5)
        self._tcp.settimeout(0.5)
        self.tcp_port = self._tcp.getsockname()[1]

        self._udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        allow_quick_restart(self._udp)
        self._udp.bind((self.bind, self.discovery_port))
        self._udp.settimeout(0.5)
        self.discovery_port = self._udp.getsockname()[1]

        for target in (self._accept_loop, self._discovery_loop):
            thread = threading.Thread(target=target, daemon=True)
            thread.start()
            self._threads.append(thread)

    def stop(self):
        self._stop.set()
        for sock in (self._tcp, self._udp):
            if sock is not None:
                try:
                    sock.close()
                except OSError:
                    pass
        for thread in self._threads:
            thread.join(timeout=2.0)

    # ----- discovery -----
    def _discovery_loop(self):
        while not self._stop.is_set():
            try:
                data, addr = self._udp.recvfrom(256)
            except socket.timeout:
                continue
            except OSError:
                break
            if data.strip() == b"PULT?":
                reply = "PULT! %d %s" % (self.tcp_port, b64(self.name))
                try:
                    self._udp.sendto(reply.encode("ascii"), addr)
                except OSError:
                    pass

    # ----- tcp -----
    def _accept_loop(self):
        while not self._stop.is_set():
            try:
                conn, addr = self._tcp.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            thread = threading.Thread(target=self._handle_client, args=(conn, addr), daemon=True)
            thread.start()

    def _blocked(self, ip):
        now = time.monotonic()
        with self._fails_lock:
            recent = [t for t in self._fails.get(ip, []) if now - t < FAIL_WINDOW_SECONDS]
            self._fails[ip] = recent
            return len(recent) >= MAX_FAILS

    def _register_fail(self, ip):
        with self._fails_lock:
            self._fails.setdefault(ip, []).append(time.monotonic())

    def _clear_fails(self, ip):
        with self._fails_lock:
            self._fails.pop(ip, None)

    def _handle_client(self, conn, addr):
        ip = addr[0]
        try:
            conn.settimeout(10)
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            if self._blocked(ip):
                conn.sendall(b"NO\n")
                self.log("Juda ko'p xato urinish, bloklandi: %s" % ip)
                return
            wire = Wire(conn)
            if not self._let_in(wire):
                self._register_fail(ip)
                wire.send_line("NO")
                self.log("Noto'g'ri kod: %s" % ip)
                return
            self._clear_fails(ip)
            conn.settimeout(None)
            self.log("Ulandi (tarmoq): %s" % ip)
            self.serve_socket(wire, ip)
        except (OSError, ValueError):
            pass
        finally:
            try:
                conn.close()
            except OSError:
                pass
            self.log("Uzildi: %s" % ip)

    def _let_in(self, wire):
        """Checks the phone that connected to this computer. Phones older than version 4 talk openly."""
        private, public = pult_safe.new_pair()
        wire.send_line("HELLO " + public.hex())
        line = wire.read_line(MAX_LINE)
        parts = line.decode("ascii", "replace").split()
        if len(parts) != 2 or parts[0] != "SAFE" or not PUBLIC_KEY.match(parts[1]):
            if not verify_auth(self.code, line, public.hex()):
                return False
            wire.send_line("OK " + b64(self.name))
            return True
        keys = pult_safe.Keys(private, public, bytes.fromhex(parts[1]), pc=True)
        wire.seal(keys)
        parts = wire.read_line(MAX_LINE).decode("ascii", "replace").split()
        if len(parts) != 2 or parts[0] != "AUTH":
            return False
        known = next((s for s in (self.secret, self.code) if keys.proves(s, "phone", parts[1])), None)
        if known is None:
            return False
        wire.send_line("OK %s %s" % (b64(self.name), keys.proof(known, "pc")))
        if known != self.secret:
            # The user typed the short code once; from now on the phone uses the long one.
            wire.send_line("KEY " + self.secret[CODE_LENGTH:])
        return True

    @property
    def busy(self):
        """True while a phone controls this computer over the network."""
        with self._active_lock:
            return any(session.peer is not None for session in self.sessions)

    def current_session(self, need_files=False):
        with self._active_lock:
            for session in reversed(self.sessions):
                if session.peer is not None or not need_files:
                    return session
        return None

    def serve_socket(self, wire, ip):
        """Runs the commands of one authenticated phone; a phone that goes silent is dropped."""
        conn = wire.conn
        conn.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        self.serve_commands(Session(self, wire, ip, conn.getsockname()[0], conn.settimeout))

    def serve_commands(self, session):
        """Runs commands until the link is closed or the server stops."""
        with self._active_lock:
            self.sessions.append(session)
        session.start()
        try:
            while not self._stop.is_set():
                line = session.wire.read_line()
                if not line:
                    break
                try:
                    command = parse_command(line.decode("utf-8"))
                except UnicodeError:
                    command = None
                if command is not None:
                    self._apply(command, session)
        finally:
            session.close()
            with self._active_lock:
                self.sessions.remove(session)

    def guard(self, action, *arguments):
        """Runs something that talks to the system; an error is shown but never ends the link."""
        try:
            return action(*arguments)
        except (OSError, ValueError) as exc:
            self.log("Buyruqni bajarishda xato: %s" % exc)
            return None

    def release_buttons(self, held):
        for mask in list(held):
            try:
                self.injector.button(mask, False)
            except Exception as exc:  # noqa: BLE001 - never let cleanup crash the thread
                self.log("Tugmani qo'yib yuborishda xato: %s" % exc)
        held.clear()

    @property
    def stopped(self):
        return self._stop.is_set()

    def _apply(self, command, session):
        kind = command[0]
        guard, injector, tools = self.guard, self.injector, self.tools
        if kind == "move":
            guard(injector.move, command[1], command[2])
        elif kind == "ping":
            session.pong()
        elif kind == "moveto":
            guard(injector.move_to, command[1], command[2])
        elif kind == "scroll":
            guard(injector.scroll, command[1], command[2])
        elif kind == "button":
            if command[2]:
                session.held.add(command[1])
            else:
                session.held.discard(command[1])
            guard(injector.button, command[1], command[2])
        elif kind == "key":
            guard(injector.key, command[1], command[2])
        elif kind == "hold":
            if command[2]:
                session.held_keys.add(command[1])
            else:
                session.held_keys.discard(command[1])
            guard(injector.hold, command[1], command[2])
        elif kind == "consumer":
            guard(injector.consumer, command[1])
        elif kind == "text":
            guard(injector.text, command[1])
        elif kind == "frame":
            if session.peer is not None:
                session.want_frame(*command[1:])
        elif kind == "fetch":
            if session.peer is not None:
                self.fetcher.fetch_async(session.peer, *command[1:])
        elif kind == "upload":
            session.on_upload_ticket(*command[1:])
        elif kind == "setclip":
            guard(tools.set_clipboard, command[1])
        elif kind == "getclip":
            text = guard(tools.get_clipboard) or ""
            session.send("Y " + b64(text[:pult_pc.CLIPBOARD_CHARS]))
        elif kind == "volume":
            if command[1] is not None:
                guard(tools.set_volume, command[1])
            session.send(session.volume())
        elif kind == "mute":
            guard(tools.set_mute, command[1])
            session.send(session.volume())
        elif kind == "windows":
            session.send(session.windows())
        elif kind == "window":
            guard(tools.window, command[1], command[2])
            time.sleep(0.15)
            session.send(session.windows())
        elif kind == "update":
            # Only a phone that proved itself over a closed link may replace the program.
            if session.peer is not None and session.wire.sealed and self.updater is not None:
                threading.Thread(target=guard, args=(self.updater, session) + command[1:], daemon=True).start()
        elif kind == "autostart":
            guard(tools.set_autostart, command[1])
            session.refresh_info()
        elif kind == "run":
            threading.Thread(target=guard, args=(tools.run, command[1]), daemon=True).start()
        elif kind == "power":
            threading.Thread(target=guard, args=(tools.power, command[1], command[2]), daemon=True).start()


# ---------------------------------------------------------------------------------------------
# Network link opened by this program: the phone listens, so the Windows firewall does not matter.
# ---------------------------------------------------------------------------------------------

def broadcast_targets(addresses):
    """(local address, broadcast address) pairs, assuming /24 networks."""
    return [(ip, ip.rsplit(".", 1)[0] + ".255") for ip in addresses]


def sweep_targets(ip):
    prefix, own = ip.rsplit(".", 1)
    return ["%s.%d" % (prefix, last) for last in range(1, 255) if str(last) != own]


def find_phones(addresses, port=PHONE_PORT, sweep=False, listen_seconds=1.0):
    """Asks the local networks for a phone that waits for this program. Returns [(ip, tcp port)]."""
    socks = []
    found = []
    try:
        for local, broadcast in broadcast_targets(addresses):
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            socks.append(sock)
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
                sock.bind((local, 0))
                sock.settimeout(0.1)
                targets = [broadcast, "255.255.255.255"] + (sweep_targets(local) if sweep else [])
                for target in targets:
                    try:
                        sock.sendto(b"PULTPC?", (target, port))
                    except OSError:
                        continue
            except OSError:
                continue
        end = time.monotonic() + listen_seconds
        while socks and time.monotonic() < end:
            for sock in socks:
                try:
                    data, addr = sock.recvfrom(256)
                except OSError:
                    time.sleep(0.01)
                    continue
                phone_port = parse_phone_reply(data)
                if phone_port is not None and (addr[0], phone_port) not in found:
                    found.append((addr[0], phone_port))
            if found:
                break
    finally:
        for sock in socks:
            sock.close()
    return found


def parse_phone_reply(data):
    try:
        parts = data.decode("ascii").strip().split(" ")
    except UnicodeError:
        return None
    if len(parts) != 2 or parts[0] != "PULTPHONE!" or not parts[1].isdigit():
        return None
    port = int(parts[1])
    return port if 1 <= port <= 65535 else None


class PhoneLink(object):
    """Connects to the phone by itself and reconnects after every interruption."""

    def __init__(self, server, code, address=None, on_connected=None, find=None, port=PHONE_PORT,
                 retry_seconds=PHONE_RETRY_SECONDS):
        self.server = server
        self.code = code
        self.address = address
        self.port = port
        self.on_connected = on_connected
        self.find = find if find is not None else self._default_find
        self.retry_seconds = retry_seconds
        self._round = 0
        self._thread = None
        self._conn = None
        self._lock = threading.Lock()
        self._told_bad_code = False

    def _default_find(self):
        sweep = self._round < SWEEP_ROUNDS
        self._round += 1
        return find_phones(local_addresses(), self.port, sweep)

    def start(self):
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._thread.start()

    def stop(self):
        with self._lock:
            conn = self._conn
        if conn is not None:
            try:
                conn.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
        if self._thread is not None:
            self._thread.join(timeout=4.0)

    def _run(self):
        while not self.server.stopped:
            if not self.server.busy:
                served = self.address is not None and self.dial(self.address, self.port)
                if not served and not self.server.stopped:
                    for address, port in self.find():
                        if self.dial(address, port):
                            break
            end = time.monotonic() + self.retry_seconds
            while time.monotonic() < end and not self.server.stopped:
                time.sleep(0.1)

    def dial(self, address, port):
        """One connection attempt. Returns True when the phone accepted this computer (and is gone again)."""
        accepted = False
        try:
            conn = socket.create_connection((address, port), timeout=PHONE_CONNECT_TIMEOUT)
        except OSError:
            return False
        with self._lock:
            self._conn = conn
        try:
            conn.settimeout(10)
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            wire = Wire(conn)
            parts = wire.read_line(MAX_LINE).decode("ascii", "replace").split()
            if len(parts) != 2 or parts[0] != "PHONE":
                return False
            if not (self._introduce(wire, parts[1]) if PUBLIC_KEY.match(parts[1]) else self._introduce_openly(wire, parts[1])):
                return False
            conn.settimeout(None)
            accepted = True
            self._told_bad_code = False
            self.address = address
            self.port = port
            if self.on_connected is not None:
                self.on_connected(address)
            self.server.log("Telefonga ulandi: %s" % address)
            self.server.serve_socket(wire, address)
        except (OSError, ValueError):
            pass
        finally:
            with self._lock:
                self._conn = None
            try:
                conn.close()
            except OSError:
                pass
            if accepted:
                self.server.log("Telefon uzildi: %s" % address)
        return accepted

    def _introduce(self, wire, phone_public):
        private, public = pult_safe.new_pair()
        wire.send_line("SAFE " + public.hex())
        keys = pult_safe.Keys(private, public, bytes.fromhex(phone_public), pc=True)
        wire.seal(keys)
        wire.send_line("PC %s %s" % (keys.proof(self.server.secret, "pc"), b64(self.server.name)))
        parts = wire.read_line(MAX_LINE).decode("ascii", "replace").split()
        if len(parts) != 2 or parts[0] != "AUTH" or not keys.proves(self.server.secret, "phone", parts[1]):
            self._refused(parts)
            return False
        wire.send_line("OK " + b64(self.server.name))
        return True

    def _introduce_openly(self, wire, phone_nonce):
        """Phones older than version 4."""
        nonce = secrets.token_hex(8)
        wire.send_line("PC %s %s %s" % (hmac_hex(self.code, "pc:" + phone_nonce), nonce, b64(self.server.name)))
        line = wire.read_line(MAX_LINE)
        if not verify_auth(self.code, line, nonce):
            self._refused(line.decode("ascii", "replace").split())
            return False
        wire.send_line("OK " + b64(self.server.name))
        return True

    def _refused(self, answer):
        if answer[:1] == ["NO"] and not self._told_bad_code:
            self._told_bad_code = True
            self.server.log("Telefon kodi boshqacha. Dasturni telefondan qayta yuboring yoki "
                            "telefonda shu kodni kiriting: %s" % self.code)


# ---------------------------------------------------------------------------------------------
# Bluetooth (RFCOMM) - the phone listens, this program connects to the paired phone.
# ---------------------------------------------------------------------------------------------

class PairedDevice(object):
    def __init__(self, name, address, device_class, connected):
        self.name = name
        self.address = address          # 48-bit integer
        self.device_class = device_class
        self.connected = connected

    @property
    def is_phone(self):
        # major device class 0x02 = phone
        return (self.device_class >> 8) & 0x1F == 0x02

    @property
    def address_text(self):
        return ":".join("%02X" % ((self.address >> (8 * i)) & 0xFF) for i in range(5, -1, -1))


def order_candidates(devices, last_address=None):
    """Phones first, the last successful one at the very front; other devices only when there is no phone."""
    phones = [d for d in devices if d.is_phone]
    pool = phones if phones else list(devices)
    pool.sort(key=lambda d: (d.address != last_address, not d.connected, d.name.lower()))
    return pool


class BluetoothLink(object):
    """Keeps trying to reach the phone's RFCOMM service and feeds its commands to the server."""

    def __init__(self, server, api, retry_seconds=BT_RETRY_SECONDS):
        self.server = server
        self.api = api
        self.retry_seconds = retry_seconds
        self.last_address = None
        self.connected_name = None
        self._thread = None
        self._handle = None
        self._lock = threading.Lock()

    def start(self):
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._thread.start()

    def stop(self):
        with self._lock:
            handle = self._handle
        if handle is not None:
            self.api.close(handle)
        if self._thread is not None:
            self._thread.join(timeout=3.0)

    def _run(self):
        reported_empty = False
        while not self.server.stopped:
            try:
                devices = self.api.paired_devices()
            except OSError as exc:
                self.server.log("Bluetooth ro'yxatini o'qib bo'lmadi: %s" % exc)
                devices = []
            candidates = order_candidates(devices, self.last_address)
            if not candidates and not reported_empty:
                self.server.log("Bluetooth: juftlangan telefon yo'q. Telefonni Windows Bluetooth sozlamalarida juftlang.")
                reported_empty = True
            for device in candidates:
                if self.server.stopped:
                    return
                handle = self.api.connect(device.address, BT_SERVICE_UUID)
                if handle is None:
                    continue
                reported_empty = False
                self._serve(device, handle)
                break
            self._sleep(self.retry_seconds)

    def _sleep(self, seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end and not self.server.stopped:
            time.sleep(0.1)

    def _serve(self, device, handle):
        with self._lock:
            self._handle = handle
        buffer = bytearray()

        def read_line():
            while True:
                index = buffer.find(b"\n")
                if index >= 0:
                    line = bytes(buffer[:index + 1])
                    del buffer[:index + 1]
                    return line
                if len(buffer) > MAX_COMMAND_LINE:
                    return b""
                chunk = self.api.recv(handle, 1024)
                if not chunk:
                    return b""
                buffer.extend(chunk)

        def send(data):
            if not self.api.send(handle, data):
                raise OSError("Bluetooth aloqasi uzildi")

        try:
            if not self.api.send(handle, ("PCBT %s\n" % b64(self.server.name)).encode("ascii")):
                return
            first = read_line()
            if first.strip() != b"READY":
                self.server.log("Bluetooth: %s javob bermadi" % device.name)
                return
            self.last_address = device.address
            self.connected_name = device.name
            self.server.log("Ulandi (Bluetooth): %s" % device.name)
            self.server.serve_commands(Session(self.server, BluetoothWire(send, read_line)))
        finally:
            with self._lock:
                self._handle = None
            self.api.close(handle)
            if self.connected_name is not None:
                self.server.log("Bluetooth uzildi: %s" % device.name)
            self.connected_name = None


def guid_bytes(text):
    """Memory layout of a Windows GUID for the given UUID string (little-endian first three fields)."""
    return uuid.UUID(text).bytes_le


class SOCKADDR_BTH(_ct.Structure):
    _pack_ = 1
    _fields_ = [
        ("addressFamily", _ct.c_uint16),
        ("btAddr", _ct.c_uint64),
        ("serviceClassId", _ct.c_ubyte * 16),
        ("port", _ct.c_uint32),
    ]


class SYSTEMTIME(_ct.Structure):
    _fields_ = [(name, _ct.c_uint16) for name in
                ("wYear", "wMonth", "wDayOfWeek", "wDay", "wHour", "wMinute", "wSecond", "wMilliseconds")]


class BLUETOOTH_DEVICE_INFO(_ct.Structure):
    _fields_ = [
        ("dwSize", _ct.c_uint32),
        ("Address", _ct.c_uint64),
        ("ulClassofDevice", _ct.c_uint32),
        ("fConnected", _ct.c_int32),
        ("fRemembered", _ct.c_int32),
        ("fAuthenticated", _ct.c_int32),
        ("stLastSeen", SYSTEMTIME),
        ("stLastUsed", SYSTEMTIME),
        ("szName", _ct.c_uint16 * 248),
    ]


class BLUETOOTH_DEVICE_SEARCH_PARAMS(_ct.Structure):
    _fields_ = [
        ("dwSize", _ct.c_uint32),
        ("fReturnAuthenticated", _ct.c_int32),
        ("fReturnRemembered", _ct.c_int32),
        ("fReturnUnknown", _ct.c_int32),
        ("fReturnConnected", _ct.c_int32),
        ("fIssueInquiry", _ct.c_int32),
        ("cTimeoutMultiplier", _ct.c_ubyte),
        ("hRadio", _ct.c_void_p),
    ]


def device_name(info):
    raw = bytes(bytearray(info.szName))
    text = raw.decode("utf-16-le", errors="replace")
    return text.split("\x00", 1)[0] or "Bluetooth"


class WindowsBluetoothApi(object):
    """Paired devices (BluetoothApis.dll) and RFCOMM sockets (ws2_32) through ctypes."""

    AF_BTH = 32
    SOCK_STREAM = 1
    BTHPROTO_RFCOMM = 3

    def __init__(self):
        self.ws2 = _ct.WinDLL("ws2_32", use_last_error=True)
        data = (_ct.c_ubyte * 512)()
        self.ws2.WSAStartup(0x0202, data)
        self.invalid = _ct.c_size_t(-1).value
        self.ws2.socket.argtypes = [_ct.c_int, _ct.c_int, _ct.c_int]
        self.ws2.socket.restype = _ct.c_size_t
        self.ws2.connect.argtypes = [_ct.c_size_t, _ct.POINTER(SOCKADDR_BTH), _ct.c_int]
        self.ws2.connect.restype = _ct.c_int
        self.ws2.recv.argtypes = [_ct.c_size_t, _ct.c_char_p, _ct.c_int, _ct.c_int]
        self.ws2.recv.restype = _ct.c_int
        self.ws2.send.argtypes = [_ct.c_size_t, _ct.c_char_p, _ct.c_int, _ct.c_int]
        self.ws2.send.restype = _ct.c_int
        self.ws2.closesocket.argtypes = [_ct.c_size_t]
        self.ws2.closesocket.restype = _ct.c_int
        self.bt = None
        for name in ("BluetoothApis", "bthprops.cpl"):
            try:
                self.bt = _ct.WinDLL(name, use_last_error=True)
                break
            except OSError:
                continue
        if self.bt is not None:
            self.bt.BluetoothFindFirstDevice.argtypes = [_ct.POINTER(BLUETOOTH_DEVICE_SEARCH_PARAMS),
                                                         _ct.POINTER(BLUETOOTH_DEVICE_INFO)]
            self.bt.BluetoothFindFirstDevice.restype = _ct.c_void_p
            self.bt.BluetoothFindNextDevice.argtypes = [_ct.c_void_p, _ct.POINTER(BLUETOOTH_DEVICE_INFO)]
            self.bt.BluetoothFindNextDevice.restype = _ct.c_int
            self.bt.BluetoothFindDeviceClose.argtypes = [_ct.c_void_p]
            self.bt.BluetoothFindDeviceClose.restype = _ct.c_int

    def paired_devices(self):
        if self.bt is None:
            return []
        params = BLUETOOTH_DEVICE_SEARCH_PARAMS()
        params.dwSize = _ct.sizeof(BLUETOOTH_DEVICE_SEARCH_PARAMS)
        params.fReturnAuthenticated = 1
        params.fReturnRemembered = 1
        params.fReturnConnected = 1
        params.fReturnUnknown = 0
        params.fIssueInquiry = 0
        params.cTimeoutMultiplier = 0
        params.hRadio = None
        info = BLUETOOTH_DEVICE_INFO()
        info.dwSize = _ct.sizeof(BLUETOOTH_DEVICE_INFO)
        found = []
        handle = self.bt.BluetoothFindFirstDevice(_ct.byref(params), _ct.byref(info))
        if not handle:
            return found
        try:
            while True:
                if info.fAuthenticated or info.fRemembered:
                    found.append(PairedDevice(device_name(info), int(info.Address), int(info.ulClassofDevice),
                                              bool(info.fConnected)))
                info = BLUETOOTH_DEVICE_INFO()
                info.dwSize = _ct.sizeof(BLUETOOTH_DEVICE_INFO)
                if not self.bt.BluetoothFindNextDevice(handle, _ct.byref(info)):
                    break
        finally:
            self.bt.BluetoothFindDeviceClose(handle)
        return found

    def connect(self, address, service_uuid):
        sock = self.ws2.socket(self.AF_BTH, self.SOCK_STREAM, self.BTHPROTO_RFCOMM)
        if sock == self.invalid or sock == 0:
            return None
        addr = SOCKADDR_BTH()
        addr.addressFamily = self.AF_BTH
        addr.btAddr = address
        _ct.memmove(addr.serviceClassId, guid_bytes(service_uuid), 16)
        addr.port = 0  # 0 = ask the phone (SDP) on which channel the service listens
        if self.ws2.connect(sock, _ct.byref(addr), _ct.sizeof(SOCKADDR_BTH)) != 0:
            self.ws2.closesocket(sock)
            return None
        return sock

    def send(self, handle, data):
        sent = 0
        while sent < len(data):
            chunk = data[sent:]
            n = self.ws2.send(handle, chunk, len(chunk), 0)
            if n <= 0:
                return False
            sent += n
        return True

    def recv(self, handle, size):
        buf = _ct.create_string_buffer(size)
        n = self.ws2.recv(handle, buf, size, 0)
        if n <= 0:
            return b""
        return buf.raw[:n]

    def close(self, handle):
        try:
            self.ws2.closesocket(handle)
        except OSError:
            pass


def base_dir():
    if getattr(sys, "frozen", False):
        return os.path.dirname(sys.executable)
    return os.path.dirname(os.path.abspath(__file__))


def read_small(path):
    try:
        with open(path, "r", encoding="ascii") as handle:
            return handle.read(100).strip()
    except (OSError, UnicodeError):
        return ""


def write_small(path, value):
    try:
        with open(path, "w", encoding="ascii") as handle:
            handle.write(value + "\n")
    except OSError:
        pass


def load_or_create_secret(path):
    value = read_small(path)
    if not is_secret(value):
        value = "".join(secrets.choice("0123456789") for _ in range(CODE_LENGTH))
    full = with_key(value)
    if full != read_small(path):
        write_small(path, full)
    return full


class Updater(object):
    """Replaces the running program with a newer one that the phone hands out, and starts it again."""

    def __init__(self, executable, restart, log):
        self.executable = executable
        self.restart = restart
        self.log = log
        self._lock = threading.Lock()

    def __call__(self, session, port, path, digest, key):
        with self._lock:
            self._update(session, port, path, digest, key)

    def _update(self, session, port, path, digest, key):
        fresh, old = self.executable + ".new", self.executable + ".old"
        connection = http.client.HTTPConnection(session.peer, port, timeout=30)
        try:
            self.log("Yangi versiya olinmoqda")
            connection.request("GET", path)
            response = connection.getresponse()
            if response.status != 200:
                raise OSError("telefon faylni bermadi (%d)" % response.status)
            with open(fresh, "wb") as handle:
                found = copy_body(response, handle, key)
            if not hmac.compare_digest(found, digest):
                raise OSError("fayl buzilib keldi")
            if os.path.exists(old):
                os.remove(old)
            # Windows lets a running program be renamed, only not overwritten.
            os.rename(self.executable, old)
            try:
                os.rename(fresh, self.executable)
            except OSError:
                os.rename(old, self.executable)
                raise
        except (OSError, ValueError, http.client.HTTPException) as exc:
            self.log("Yangilab bo'lmadi: %s" % exc)
            try:
                os.remove(fresh)
            except OSError:
                pass
            session.send("N 0")
            return
        finally:
            connection.close()
        session.send("N 1")
        self.restart()


def start_again(executable, arguments):
    """Starts the new copy; it waits until this one has let go of its ports."""
    environment = {k: v for k, v in os.environ.items() if not k.startswith("_PYI") and k != "_MEIPASS2"}
    environment["PYINSTALLER_RESET_ENVIRONMENT"] = "1"
    subprocess.Popen([executable] + arguments, env=environment, close_fds=True,
                     creationflags=0x00000208 if sys.platform == "win32" else 0)


def forget_old_copy(executable):
    """Removes the version before the last update; it may still be closing."""
    for _ in range(40):
        try:
            os.remove(executable + ".old")
            return
        except FileNotFoundError:
            return
        except OSError:
            time.sleep(0.5)


def local_addresses():
    found = []
    try:
        probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        probe.connect(("10.255.255.255", 1))
        found.append(probe.getsockname()[0])
        probe.close()
    except OSError:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            found.append(info[4][0])
    except OSError:
        pass
    result = []
    for ip in found:
        if ip not in result and not ip.startswith("127.") and not ip.startswith("169.254."):
            result.append(ip)
    return result


class App(object):
    """The running program: network links, Bluetooth and the messages the window shows."""

    def __init__(self, args, log):
        self.log = log
        self.code_file = os.path.join(base_dir(), "pult_code.txt")
        self.phone_file = os.path.join(base_dir(), "pult_phone.txt")
        frozen = getattr(sys, "frozen", False)
        name_secret, name_phone = parse_launch_name(sys.executable if frozen else "")
        secret = args.code or name_secret
        if secret is None or not is_secret(secret):
            secret = load_or_create_secret(self.code_file)
        elif name_secret == secret:
            write_small(self.code_file, secret)
        self.name = args.name
        self.restarting = threading.Event()
        updater = Updater(sys.executable, self.restarting.set, log) if frozen and sys.platform == "win32" else None
        if args.dry_run:
            injector, self.tools = DryRunInjector(echo=args.no_window), pult_pc.DryRunTools(args.no_window, args.frame)
        else:
            injector, self.tools = WindowsInjector(), pult_pc.WindowsTools()
        self.server = Server(injector, secret, args.name, tcp_port=args.port, log=log, tools=self.tools, updater=updater)
        self.code = self.server.code
        self.use_bluetooth = sys.platform == "win32" and not args.no_bluetooth
        phone = args.phone or read_small(self.phone_file) or name_phone
        self.phone_link = PhoneLink(self.server, self.code, phone or None,
                                    on_connected=lambda ip: write_small(self.phone_file, ip))
        if name_phone and name_phone != phone:
            search = self.phone_link.find
            self.phone_link.find = lambda: [(name_phone, PHONE_PORT)] + search()
        self.bluetooth = None

    def start(self):
        """Raises OSError when another copy of the program already uses the port."""
        try:
            self.server.start()
        except OSError:
            self.server.stop()
            raise
        self.phone_link.start()
        if self.use_bluetooth:
            try:
                self.bluetooth = BluetoothLink(self.server, WindowsBluetoothApi())
                self.bluetooth.start()
            except OSError as exc:
                self.log("Bluetooth ishga tushmadi: %s" % exc)
        if getattr(sys, "frozen", False):
            threading.Thread(target=forget_old_copy, args=(sys.executable,), daemon=True).start()
            if self.tools.autostart_enabled():
                # A newer copy of the program takes over the start with Windows.
                self.server.guard(self.tools.set_autostart, True)

    def stop(self):
        self.server.stop()
        self.phone_link.stop()
        if self.bluetooth is not None:
            self.bluetooth.stop()

    def status(self):
        """("wait" | "net" | "bt", detail) for the window."""
        session = self.server.current_session()
        if session is None:
            return ("wait", "")
        return ("net", session.peer) if session.peer is not None else ("bt", "Bluetooth")

    def send_files(self, paths):
        session = self.server.current_session(need_files=True)
        if session is None:
            self.log("Avval telefonni Wi-Fi orqali ulang.")
            return
        threading.Thread(target=self.server.guard, args=(session.upload, paths), daemon=True).start()

    def addresses(self):
        return ["%s:%d" % (ip, self.server.tcp_port) for ip in local_addresses()]

    @staticmethod
    def downloads():
        return download_dir()

    def autostart_enabled(self):
        return bool(self.server.guard(self.tools.autostart_enabled))

    def set_autostart(self, enabled):
        self.server.guard(self.tools.set_autostart, enabled)
        session = self.server.current_session()
        if session is not None:
            session.refresh_info()


def main(argv=None):
    parser = argparse.ArgumentParser(description="Pult Sichqoncha kompyuter dasturi")
    parser.add_argument("--dry-run", action="store_true", help="tugmalarni bosmasdan faqat ko'rsatadi")
    parser.add_argument("--code", help="6 xonali kod (bo'lmasa pult_code.txt dan olinadi)")
    parser.add_argument("--name", default=socket.gethostname(), help="telefonda ko'rinadigan nom")
    parser.add_argument("--port", type=int, default=TCP_PORT)
    parser.add_argument("--phone", help="telefon manzili (bo'lmasa fayl nomidan yoki tarmoqdan topiladi)")
    parser.add_argument("--min", action="store_true", help="oynani yig'ilgan holda ochadi")
    parser.add_argument("--after-update", action="store_true", help="yangilanishdan keyin: eski nusxa yopilishini kutadi")
    parser.add_argument("--no-bluetooth", action="store_true", help="Bluetooth orqali ulanishni o'chiradi")
    parser.add_argument("--no-window", action="store_true", help="oynasiz ishlaydi (sinov uchun)")
    parser.add_argument("--frame", help="sinov rejimida ekran o'rniga yuboriladigan JPEG fayl")
    args = parser.parse_args(argv)

    if not args.dry_run and sys.platform != "win32":
        print("Bu dastur hozircha faqat Windows uchun. Sinash uchun --dry-run dan foydalaning.")
        return 1
    if args.no_window:
        app = App(args, print)
        app.start()
        print("Pult Sichqoncha ishlayapti. Kod: %s" % app.code)
        try:
            while True:
                time.sleep(1)
        except KeyboardInterrupt:
            app.stop()
        return 0
    import pult_window
    code = pult_window.run(lambda log: App(args, log), args.min, args.after_update)
    if code == pult_window.RESTART:
        keep = [a for a in ("--min", "--no-bluetooth") if a in (argv if argv is not None else sys.argv[1:])]
        start_again(sys.executable, keep + ["--after-update"])
        return 0
    return code


if __name__ == "__main__":
    sys.exit(main())
