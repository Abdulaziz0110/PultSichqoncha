# -*- coding: utf-8 -*-
"""What the phone can do with the computer besides mouse and keyboard: screen picture, clipboard, power, programs.

Everything uses the Windows API through ctypes, so the program needs no extra packages.
"""
import base64
import ctypes as _ct
import os
import re
import subprocess
import sys
import threading
import time

POWER_ACTIONS = ("lock", "screenoff", "sleep", "restart", "shutdown", "cancel")
MAX_DELAY_SECONDS = 24 * 3600
CLIPBOARD_CHARS = 50000
# A web address, or the plain name of a program ("calc", "ms-settings:display"): never a path or a command line.
RUN_URL = re.compile(r"^https?://[^\s\"<>|^`\\]{1,1000}$", re.IGNORECASE)
RUN_NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9 ._:-]{0,59}$")

# 16x9 one-colour JPEG that the test mode sends instead of a real screen.
TEST_JPEG = base64.b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDABQODxIPDRQSEBIXFRQYHjIhHhwcHj0sLiQySUBMS0dARkVQWnNiUFVtVkVGZIhlbXd7gYKBTmCNl4"
    "x9lnN+gXz/2wBDARUXFx4aHjshITt8U0ZTfHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHz/wAARCAAJ"
    "ABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAAAwX/xA"
    "AUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCWAqBf/9k=")


def can_run(target):
    return bool(RUN_URL.match(target) or RUN_NAME.match(target))


def jpeg_size(data):
    """(width, height) of a JPEG file, or None."""
    i = 2
    while i + 9 < len(data) and data[i] == 0xFF:
        marker = data[i + 1]
        if 0xC0 <= marker <= 0xCF and marker not in (0xC4, 0xC8, 0xCC):
            return ((data[i + 7] << 8) | data[i + 8], (data[i + 5] << 8) | data[i + 6])
        i += 2 + ((data[i + 2] << 8) | data[i + 3])
    return None


def fit(width, height, max_width):
    if width <= max_width:
        return (width, height)
    return (max_width, max(1, int(round(height * max_width / float(width)))))


class DryRunTools(object):
    """Records requests instead of doing them (for tests and --dry-run)."""

    has_screen = True

    def __init__(self, echo=False, frame_file=None):
        self.events = []
        self.echo = echo
        self.clipboard = ""
        self.autostart = False
        self.sound = [35, False]
        self.open_windows = [[101, "Darslik - PowerPoint"], [102, "YouTube - Google Chrome"], [103, "Hisobot.docx - Word"]]
        self._frame = TEST_JPEG
        if frame_file:
            with open(frame_file, "rb") as handle:
                self._frame = handle.read()

    def _add(self, *event):
        self.events.append(event)
        if self.echo:
            print("  =>", event)

    def run(self, target):
        self._add("run", target)

    def power(self, action, seconds):
        self._add("power", action, seconds)

    def get_clipboard(self):
        return self.clipboard

    def set_clipboard(self, text):
        self.clipboard = text
        self._add("clipboard", len(text))

    def frame(self, max_width, quality):
        return jpeg_size(self._frame) + (self._frame,)

    def volume(self):
        return tuple(self.sound)

    def set_volume(self, level):
        self.sound[0] = level
        self._add("volume", level)

    def set_mute(self, on):
        self.sound[1] = on
        self._add("mute", on)

    def windows(self):
        return [tuple(row) for row in self.open_windows]

    def window(self, handle, action):
        self._add("window", handle, action)
        row = next((r for r in self.open_windows if r[0] == handle), None)
        if row is not None:
            self.open_windows.remove(row)
            if action == "focus":
                self.open_windows.insert(0, row)

    def battery(self):
        return (87, True)

    def mac(self, local_ip):
        return "02:00:00:00:00:01"

    def autostart_enabled(self):
        return self.autostart

    def set_autostart(self, enabled):
        self.autostart = enabled
        self._add("autostart", enabled)


# ---------------------------------------------------------------------------------------------
# Windows
# ---------------------------------------------------------------------------------------------

AUTOSTART_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
AUTOSTART_NAME = "PultServer"


def autostart_command():
    if getattr(sys, "frozen", False):
        return '"%s" --min' % sys.executable
    script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "pult_server.py")
    return '"%s" "%s" --min' % (sys.executable, script)


def autostart_value():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, AUTOSTART_KEY) as key:
            return winreg.QueryValueEx(key, AUTOSTART_NAME)[0]
    except OSError:
        return None


def write_autostart(enabled):
    import winreg
    with winreg.CreateKeyEx(winreg.HKEY_CURRENT_USER, AUTOSTART_KEY, 0, winreg.KEY_SET_VALUE) as key:
        if enabled:
            winreg.SetValueEx(key, AUTOSTART_NAME, 0, winreg.REG_SZ, autostart_command())
        else:
            try:
                winreg.DeleteValue(key, AUTOSTART_NAME)
            except FileNotFoundError:
                pass


class _GUID(_ct.Structure):
    _fields_ = [("a", _ct.c_uint32), ("b", _ct.c_uint16), ("c", _ct.c_uint16), ("d", _ct.c_ubyte * 8)]


class _EncoderParameter(_ct.Structure):
    _fields_ = [("Guid", _GUID), ("NumberOfValues", _ct.c_uint32), ("Type", _ct.c_uint32), ("Value", _ct.c_void_p)]


class _EncoderParameters(_ct.Structure):
    _fields_ = [("Count", _ct.c_uint32), ("Parameter", _EncoderParameter * 1)]


class _GdiplusStartupInput(_ct.Structure):
    _fields_ = [("Version", _ct.c_uint32), ("Callback", _ct.c_void_p), ("NoThread", _ct.c_int32), ("NoCodecs", _ct.c_int32)]


class _POINT(_ct.Structure):
    _fields_ = [("x", _ct.c_int32), ("y", _ct.c_int32)]


class _CURSORINFO(_ct.Structure):
    _fields_ = [("cbSize", _ct.c_uint32), ("flags", _ct.c_uint32), ("hCursor", _ct.c_void_p), ("pt", _POINT)]


class _ICONINFO(_ct.Structure):
    _fields_ = [("fIcon", _ct.c_int32), ("xHotspot", _ct.c_uint32), ("yHotspot", _ct.c_uint32),
                ("hbmMask", _ct.c_void_p), ("hbmColor", _ct.c_void_p)]


class _POWER(_ct.Structure):
    _fields_ = [("ACLineStatus", _ct.c_ubyte), ("BatteryFlag", _ct.c_ubyte), ("BatteryLifePercent", _ct.c_ubyte),
                ("SystemStatusFlag", _ct.c_ubyte), ("BatteryLifeTime", _ct.c_uint32),
                ("BatteryFullLifeTime", _ct.c_uint32)]


def _guid(a, b, c, *d):
    return _GUID(a, b, c, (_ct.c_ubyte * 8)(*d))


_JPEG_ENCODER = _guid(0x557CF401, 0x1A04, 0x11D3, 0x9A, 0x73, 0x00, 0x00, 0xF8, 0x1E, 0xF3, 0x2E)
_QUALITY = _guid(0x1D5BE4B5, 0xFA4A, 0x452D, 0x9C, 0xDD, 0x5D, 0xB3, 0x51, 0x05, 0xE7, 0xEB)


def _declare(library, table):
    for name, (result, arguments) in table.items():
        function = getattr(library, name)
        function.restype = result
        function.argtypes = arguments


class ScreenGrabber(object):
    """Takes pictures of the main screen as JPEG (GDI for the picture, GDI+ for the compression)."""

    def __init__(self):
        P, I, U = _ct.c_void_p, _ct.c_int, _ct.c_uint32
        self.user32 = _ct.WinDLL("user32", use_last_error=True)
        self.gdi32 = _ct.WinDLL("gdi32", use_last_error=True)
        self.gdiplus = _ct.WinDLL("gdiplus", use_last_error=True)
        self.ole32 = _ct.WinDLL("ole32", use_last_error=True)
        self.kernel32 = _ct.WinDLL("kernel32", use_last_error=True)
        _declare(self.user32, {
            "GetDC": (P, [P]), "ReleaseDC": (I, [P, P]), "GetSystemMetrics": (I, [I]),
            "GetCursorInfo": (I, [_ct.POINTER(_CURSORINFO)]),
            "GetIconInfo": (I, [P, _ct.POINTER(_ICONINFO)]),
            "DrawIconEx": (I, [P, I, I, P, I, I, U, P, U]),
        })
        _declare(self.gdi32, {
            "CreateCompatibleDC": (P, [P]), "CreateCompatibleBitmap": (P, [P, I, I]), "SelectObject": (P, [P, P]),
            "DeleteObject": (I, [P]), "DeleteDC": (I, [P]), "SetStretchBltMode": (I, [P, I]),
            "SetBrushOrgEx": (I, [P, I, I, P]),
            "StretchBlt": (I, [P, I, I, I, I, P, I, I, I, I, U]),
        })
        _declare(self.gdiplus, {
            "GdiplusStartup": (I, [_ct.POINTER(_ct.c_size_t), _ct.POINTER(_GdiplusStartupInput), P]),
            "GdipCreateBitmapFromHBITMAP": (I, [P, P, _ct.POINTER(P)]),
            "GdipSaveImageToStream": (I, [P, P, _ct.POINTER(_GUID), _ct.POINTER(_EncoderParameters)]),
            "GdipDisposeImage": (I, [P]),
        })
        _declare(self.ole32, {
            "CreateStreamOnHGlobal": (I, [P, I, _ct.POINTER(P)]),
            "GetHGlobalFromStream": (I, [P, _ct.POINTER(P)]),
        })
        _declare(self.kernel32, {
            "GlobalSize": (_ct.c_size_t, [P]), "GlobalLock": (P, [P]), "GlobalUnlock": (I, [P]),
        })
        self._lock = threading.Lock()
        token = _ct.c_size_t()
        start = _GdiplusStartupInput(1, None, 0, 0)
        if self.gdiplus.GdiplusStartup(_ct.byref(token), _ct.byref(start), None) != 0:
            raise OSError("GDI+ ishga tushmadi")

    def grab(self, max_width, quality):
        """Returns (width, height, jpeg bytes), or None while Windows does not allow it (lock screen)."""
        with self._lock:
            return self._grab(max_width, quality)

    def _grab(self, max_width, quality):
        full_w, full_h = self.user32.GetSystemMetrics(0), self.user32.GetSystemMetrics(1)
        if full_w <= 0 or full_h <= 0:
            return None
        width, height = fit(full_w, full_h, max_width)
        screen = self.user32.GetDC(None)
        if not screen:
            return None
        memory = self.gdi32.CreateCompatibleDC(screen)
        bitmap = self.gdi32.CreateCompatibleBitmap(screen, width, height)
        try:
            if not memory or not bitmap:
                return None
            old = self.gdi32.SelectObject(memory, bitmap)
            self.gdi32.SetStretchBltMode(memory, 4)  # HALFTONE keeps small text readable
            self.gdi32.SetBrushOrgEx(memory, 0, 0, None)
            done = self.gdi32.StretchBlt(memory, 0, 0, width, height, screen, 0, 0, full_w, full_h, 0x00CC0020)
            if done:
                self._draw_cursor(memory, width / float(full_w))
            self.gdi32.SelectObject(memory, old)
            if not done:
                return None
            data = self._jpeg(bitmap, quality)
            return None if data is None else (width, height, data)
        finally:
            if bitmap:
                self.gdi32.DeleteObject(bitmap)
            if memory:
                self.gdi32.DeleteDC(memory)
            self.user32.ReleaseDC(None, screen)

    def _draw_cursor(self, memory, scale):
        info = _CURSORINFO()
        info.cbSize = _ct.sizeof(_CURSORINFO)
        if not self.user32.GetCursorInfo(_ct.byref(info)) or not info.flags & 1 or not info.hCursor:
            return
        spot_x = spot_y = 0
        icon = _ICONINFO()
        if self.user32.GetIconInfo(info.hCursor, _ct.byref(icon)):
            spot_x, spot_y = icon.xHotspot, icon.yHotspot
            for handle in (icon.hbmMask, icon.hbmColor):
                if handle:
                    self.gdi32.DeleteObject(handle)
        full = self.user32.GetSystemMetrics(13)
        size = max(18, int(full * scale))
        ratio = size / float(max(1, full))
        self.user32.DrawIconEx(memory, int(info.pt.x * scale - spot_x * ratio), int(info.pt.y * scale - spot_y * ratio),
                               info.hCursor, size, size, 0, None, 3)

    def _jpeg(self, bitmap, quality):
        image = _ct.c_void_p()
        if self.gdiplus.GdipCreateBitmapFromHBITMAP(bitmap, None, _ct.byref(image)) != 0:
            return None
        stream = _ct.c_void_p()
        try:
            if self.ole32.CreateStreamOnHGlobal(None, 1, _ct.byref(stream)) != 0:
                return None
            value = _ct.c_uint32(quality)
            parameters = _EncoderParameters()
            parameters.Count = 1
            parameters.Parameter[0].Guid = _QUALITY
            parameters.Parameter[0].NumberOfValues = 1
            parameters.Parameter[0].Type = 4  # LONG
            parameters.Parameter[0].Value = _ct.cast(_ct.pointer(value), _ct.c_void_p)
            if self.gdiplus.GdipSaveImageToStream(image, stream, _ct.byref(_JPEG_ENCODER), _ct.byref(parameters)) != 0:
                return None
            handle = _ct.c_void_p()
            if self.ole32.GetHGlobalFromStream(stream, _ct.byref(handle)) != 0:
                return None
            size = self.kernel32.GlobalSize(handle)
            pointer = self.kernel32.GlobalLock(handle)
            if not pointer:
                return None
            try:
                data = _ct.string_at(pointer, size)
            finally:
                self.kernel32.GlobalUnlock(handle)
            end = data.rfind(b"\xff\xd9")  # the memory block may be larger than the picture
            return data[:end + 2] if end > 0 else None
        finally:
            if stream:
                table = _ct.cast(stream, _ct.POINTER(_ct.POINTER(_ct.c_void_p))).contents
                _ct.WINFUNCTYPE(_ct.c_ulong, _ct.c_void_p)(table[2])(stream)  # IUnknown::Release
            self.gdiplus.GdipDisposeImage(image)


class MasterVolume(object):
    """The volume of the default loudspeaker (Core Audio, a COM interface called through its function table)."""

    ENUMERATOR = _guid(0xBCDE0395, 0xE52F, 0x467C, 0x8E, 0x3D, 0xC4, 0x57, 0x92, 0x91, 0x69, 0x2E)
    I_ENUMERATOR = _guid(0xA95664D2, 0x9614, 0x4F35, 0xA7, 0x46, 0xDE, 0x8D, 0xB6, 0x36, 0x17, 0xE6)
    I_VOLUME = _guid(0x5CDF2C82, 0x841E, 0x4546, 0x97, 0x22, 0x0C, 0xF7, 0x40, 0x78, 0x22, 0x9A)
    ALL = 23  # CLSCTX_ALL

    def __init__(self):
        P, I, U = _ct.c_void_p, _ct.c_int32, _ct.c_uint32
        self.ole32 = _ct.WinDLL("ole32")
        _declare(self.ole32, {
            "CoInitializeEx": (I, [P, U]), "CoUninitialize": (None, []),
            "CoCreateInstance": (I, [_ct.POINTER(_GUID), P, U, _ct.POINTER(_GUID), _ct.POINTER(P)]),
        })

    @staticmethod
    def _call(thing, index, types, *arguments):
        table = _ct.cast(thing, _ct.POINTER(_ct.POINTER(_ct.c_void_p))).contents
        return _ct.WINFUNCTYPE(_ct.c_int32, _ct.c_void_p, *types)(table[index])(thing, *arguments)

    def _with_endpoint(self, work):
        """Runs work(endpoint volume); returns None when the computer has no loudspeaker."""
        P, U = _ct.c_void_p, _ct.c_uint32
        started = self.ole32.CoInitializeEx(None, 0) in (0, 1)
        things = []
        try:
            enumerator = P()
            if self.ole32.CoCreateInstance(_ct.byref(self.ENUMERATOR), None, self.ALL, _ct.byref(self.I_ENUMERATOR),
                                           _ct.byref(enumerator)) != 0 or not enumerator:
                return None
            things.append(enumerator)
            device = P()
            if self._call(enumerator, 4, [_ct.c_int32, _ct.c_int32, P], 0, 1, _ct.byref(device)) != 0 or not device:
                return None
            things.append(device)
            volume = P()
            if self._call(device, 3, [P, U, P, P], _ct.byref(self.I_VOLUME), self.ALL, None, _ct.byref(volume)) != 0 or not volume:
                return None
            things.append(volume)
            return work(volume)
        finally:
            for thing in reversed(things):
                self._call(thing, 2, [])  # IUnknown::Release
            if started:
                self.ole32.CoUninitialize()

    def get(self):
        def read(volume):
            level, muted = _ct.c_float(), _ct.c_int32()
            if self._call(volume, 9, [_ct.c_void_p], _ct.byref(level)) != 0 or \
                    self._call(volume, 15, [_ct.c_void_p], _ct.byref(muted)) != 0:
                return None
            return (int(round(level.value * 100)), bool(muted.value))
        return self._with_endpoint(read)

    def set(self, level):
        self._with_endpoint(lambda v: self._call(v, 7, [_ct.c_float, _ct.c_void_p], level / 100.0, None))

    def mute(self, on):
        self._with_endpoint(lambda v: self._call(v, 14, [_ct.c_int32, _ct.c_void_p], int(on), None))


class OpenWindows(object):
    """The windows a person sees on the task bar: their names, bringing one to the front, closing one."""

    def __init__(self):
        P, I, U = _ct.c_void_p, _ct.c_int, _ct.c_uint32
        self.user32 = _ct.WinDLL("user32", use_last_error=True)
        self.callback = _ct.WINFUNCTYPE(_ct.c_int, P, _ct.c_ssize_t)
        _declare(self.user32, {
            "EnumWindows": (I, [self.callback, _ct.c_ssize_t]), "IsWindowVisible": (I, [P]), "IsWindow": (I, [P]),
            "GetWindowTextLengthW": (I, [P]), "GetWindowTextW": (I, [P, _ct.c_wchar_p, I]), "GetWindow": (P, [P, U]),
            "GetWindowLongW": (_ct.c_int32, [P, I]), "IsIconic": (I, [P]), "ShowWindow": (I, [P, I]),
            "SetForegroundWindow": (I, [P]), "keybd_event": (None, [_ct.c_ubyte, _ct.c_ubyte, U, _ct.c_size_t]),
            "PostMessageW": (I, [P, U, _ct.c_size_t, _ct.c_ssize_t]),
        })
        try:
            self.cloaked = _ct.WinDLL("dwmapi").DwmGetWindowAttribute
            self.cloaked.argtypes = [P, U, P, U]
        except (OSError, AttributeError):
            self.cloaked = None

    def _hidden(self, handle):
        if self.cloaked is None:
            return False
        value = _ct.c_int32()
        return self.cloaked(handle, 14, _ct.byref(value), 4) == 0 and value.value != 0

    def list(self):
        rows = []

        def one(handle, _):
            size = self.user32.GetWindowTextLengthW(handle)
            if size and self.user32.IsWindowVisible(handle) and not self.user32.GetWindow(handle, 4) and \
                    not self.user32.GetWindowLongW(handle, -20) & 0x80 and not self._hidden(handle):
                text = _ct.create_unicode_buffer(size + 1)
                self.user32.GetWindowTextW(handle, text, size + 1)
                rows.append((int(handle), text.value))
            return 1

        self.user32.EnumWindows(self.callback(one), 0)
        return [row for row in rows if row[1].strip() and row[1] != "Program Manager"]

    def act(self, handle, action):
        if not self.user32.IsWindow(handle):
            return
        if action == "close":
            self.user32.PostMessageW(handle, 0x0010, 0, 0)
            return
        if self.user32.IsIconic(handle):
            self.user32.ShowWindow(handle, 9)
        # Windows lets a program change the front window only after a key press of its own.
        self.user32.keybd_event(0x12, 0, 0, 0)
        self.user32.SetForegroundWindow(handle)
        self.user32.keybd_event(0x12, 0, 2, 0)


class WindowsTools(object):
    CF_UNICODETEXT = 13
    GMEM_MOVEABLE = 2
    NO_WINDOW = 0x08000000

    def __init__(self):
        P, I, U = _ct.c_void_p, _ct.c_int, _ct.c_uint32
        self.user32 = _ct.WinDLL("user32", use_last_error=True)
        self.kernel32 = _ct.WinDLL("kernel32", use_last_error=True)
        _declare(self.user32, {
            "OpenClipboard": (I, [P]), "CloseClipboard": (I, []), "EmptyClipboard": (I, []),
            "GetClipboardData": (P, [U]), "SetClipboardData": (P, [U, P]), "LockWorkStation": (I, []),
            "PostMessageW": (I, [P, U, _ct.c_size_t, _ct.c_ssize_t]),
        })
        _declare(self.kernel32, {
            "GlobalAlloc": (P, [U, _ct.c_size_t]), "GlobalLock": (P, [P]), "GlobalUnlock": (I, [P]),
            "GlobalFree": (P, [P]), "GlobalSize": (_ct.c_size_t, [P]),
            "GetSystemPowerStatus": (I, [_ct.POINTER(_POWER)]),
        })
        self._screen = None
        try:
            self._screen = ScreenGrabber()
        except (OSError, AttributeError):
            self._screen = None
        self._volume = MasterVolume()
        self._windows = OpenWindows()

    def volume(self):
        try:
            return self._volume.get()
        except OSError:
            return None

    def set_volume(self, level):
        self._volume.set(level)

    def set_mute(self, on):
        self._volume.mute(on)

    def windows(self):
        return self._windows.list()

    def window(self, handle, action):
        self._windows.act(handle, action)

    @property
    def has_screen(self):
        return self._screen is not None

    def frame(self, max_width, quality):
        return None if self._screen is None else self._screen.grab(max_width, quality)

    def run(self, target):
        os.startfile(target)

    def power(self, action, seconds):
        if action == "lock":
            self.user32.LockWorkStation()
        elif action == "screenoff":
            self.user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2)
        elif action == "sleep":
            _ct.WinDLL("powrprof").SetSuspendState(0, 0, 0)
        elif action in ("restart", "shutdown"):
            self._shutdown("/r" if action == "restart" else "/s", "/t", str(seconds))
        elif action == "cancel":
            self._shutdown("/a")

    def _shutdown(self, *arguments):
        program = os.path.join(os.environ.get("SystemRoot", r"C:\Windows"), "System32", "shutdown.exe")
        subprocess.call([program] + list(arguments), creationflags=self.NO_WINDOW)

    def _open_clipboard(self):
        for _ in range(10):  # another program may hold it for a moment
            if self.user32.OpenClipboard(None):
                return True
            time.sleep(0.03)
        return False

    def get_clipboard(self):
        if not self._open_clipboard():
            return ""
        try:
            handle = self.user32.GetClipboardData(self.CF_UNICODETEXT)
            pointer = self.kernel32.GlobalLock(handle) if handle else None
            if not pointer:
                return ""
            try:
                size = self.kernel32.GlobalSize(handle)
                text = _ct.string_at(pointer, size).decode("utf-16-le", "replace")
            finally:
                self.kernel32.GlobalUnlock(handle)
            return text.split("\x00", 1)[0].replace("\r\n", "\n")
        finally:
            self.user32.CloseClipboard()

    def set_clipboard(self, text):
        data = (text.replace("\r\n", "\n").replace("\n", "\r\n") + "\x00").encode("utf-16-le")
        handle = self.kernel32.GlobalAlloc(self.GMEM_MOVEABLE, len(data))
        if not handle:
            raise OSError("bufer uchun xotira yetmadi")
        pointer = self.kernel32.GlobalLock(handle)
        _ct.memmove(pointer, data, len(data))
        self.kernel32.GlobalUnlock(handle)
        if not self._open_clipboard():
            self.kernel32.GlobalFree(handle)
            raise OSError("bufer band")
        try:
            self.user32.EmptyClipboard()
            if not self.user32.SetClipboardData(self.CF_UNICODETEXT, handle):
                self.kernel32.GlobalFree(handle)
                raise OSError("buferga yozib bo'lmadi")
        finally:
            self.user32.CloseClipboard()

    def battery(self):
        status = _POWER()
        if not self.kernel32.GetSystemPowerStatus(_ct.byref(status)):
            return None
        if status.BatteryFlag & 128 or status.BatteryLifePercent > 100:
            return None  # a desktop computer
        return (int(status.BatteryLifePercent), status.ACLineStatus == 1)

    def mac(self, local_ip):
        """Hardware address of the network card with [local_ip]: the phone needs it to switch the computer on."""
        import socket
        buffer = (_ct.c_ubyte * 8)()
        length = _ct.c_uint32(8)
        address = _ct.c_uint32(int.from_bytes(socket.inet_aton(local_ip), "little"))
        if _ct.WinDLL("iphlpapi").SendARP(address, 0, _ct.byref(buffer), _ct.byref(length)) != 0 or length.value != 6:
            return None
        return ":".join("%02X" % buffer[i] for i in range(6))

    def autostart_enabled(self):
        return autostart_value() is not None

    def set_autostart(self, enabled):
        write_autostart(enabled)
