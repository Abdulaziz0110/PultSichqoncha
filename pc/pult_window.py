# -*- coding: utf-8 -*-
"""The window of the PC program."""
import ctypes
import os
import queue
import subprocess
import sys
import time
import tkinter as tk
from tkinter import filedialog, messagebox

TITLE = "Pult Sichqoncha"
# Ranglar telefondagi ilova bilan bir xil: uzaytirgich va rezina klavishlar.
STRIP, STRIP_EDGE, ON_STRIP = "#FF6A13", "#C24A00", "#17181A"
PAGE, INK, MUTED = "#E4E8EB", "#17181A", "#50575E"
KEY, KEY_EDGE = "#FCFDFD", "#B9C1C8"
MAT, MAT_EDGE, ON_MAT, ON_MAT_MUTED = "#2A2E33", "#17191C", "#F3F5F7", "#B4BCC4"
OFF = "#4A5158"
FONT = "Play"
SCALES = (1.0, 1.25, 1.5, 1.75, 2.0, 2.5)
WIDTH = 480
POLL_MS = 250
MAX_MESSAGES = 200
# run() answers this when the program has to start again: a newer one has come from the phone.
RESTART = 77


def resource(name):
    return os.path.join(getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__))), name)


# ---------------------------------------------------------------------------------------------
# Another copy of the program
# ---------------------------------------------------------------------------------------------

def _windows_of_other_copies():
    """[(window handle, process id, program path)] of running Pult Sichqoncha windows."""
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    user32.FindWindowExW.restype = ctypes.c_void_p
    user32.FindWindowExW.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_wchar_p, ctypes.c_wchar_p]
    user32.GetWindowThreadProcessId.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint32)]
    kernel32.OpenProcess.restype = ctypes.c_void_p
    kernel32.OpenProcess.argtypes = [ctypes.c_uint32, ctypes.c_int, ctypes.c_uint32]
    kernel32.CloseHandle.argtypes = [ctypes.c_void_p]
    kernel32.QueryFullProcessImageNameW.argtypes = [ctypes.c_void_p, ctypes.c_uint32, ctypes.c_wchar_p,
                                                    ctypes.POINTER(ctypes.c_uint32)]
    found = []
    window = None
    while True:
        window = user32.FindWindowExW(None, window, None, TITLE)
        if not window:
            return found
        pid = ctypes.c_uint32()
        user32.GetWindowThreadProcessId(window, ctypes.byref(pid))
        process = kernel32.OpenProcess(0x1000, 0, pid.value)
        if not process or pid.value == os.getpid():
            continue
        path = ctypes.create_unicode_buffer(1024)
        size = ctypes.c_uint32(1024)
        ok = kernel32.QueryFullProcessImageNameW(process, 0, path, ctypes.byref(size))
        kernel32.CloseHandle(process)
        if ok and os.path.basename(path.value).lower().startswith("pultserver"):
            found.append((window, pid.value, path.value))


def _show_window(handle):
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    user32.ShowWindow(ctypes.c_void_p(handle), 9)
    user32.SetForegroundWindow(ctypes.c_void_p(handle))


def _start_app(make_app, log, minimized, after_update):
    """Starts the links. When an older copy is running it is shown, or replaced after a question."""
    # Right after an update the version before is still closing.
    for left in range(40 if after_update else 0, -1, -1):
        try:
            app = make_app(log)
            app.start()
            return app
        except OSError:
            if left:
                time.sleep(0.5)
    if minimized:
        return None
    others = _windows_of_other_copies() if sys.platform == "win32" else []
    if others and os.path.normcase(others[0][2]) == os.path.normcase(sys.executable):
        _show_window(others[0][0])
        return None
    if not others:
        messagebox.showerror(TITLE, "Dastur ochilmadi: uning portini boshqa dastur band qilgan.\n"
                                    "Kompyuterni qayta yoqib, yana urinib ko'ring.")
        return None
    if not messagebox.askyesno(TITLE, "Pult Sichqoncha allaqachon ochiq (boshqa nusxasi).\n\n"
                                      "Uni yopib, shu nusxani ochaymi?"):
        return None
    for _, pid, _ in others:
        subprocess.call(["taskkill", "/PID", str(pid), "/T", "/F"], creationflags=0x08000000)
    for _ in range(12):
        time.sleep(0.5)
        try:
            app = make_app(log)
            app.start()
            return app
        except OSError:
            continue
    messagebox.showerror(TITLE, "Eski nusxani yopib bo'lmadi. Uni qo'lda yoping va qayta oching.")
    return None


# ---------------------------------------------------------------------------------------------
# Window
# ---------------------------------------------------------------------------------------------

def _mix(a, b, share):
    """Colour between [a] and [b]; share 0 gives a, 1 gives b."""
    pairs = [(int(a[i:i + 2], 16), int(b[i:i + 2], 16)) for i in (1, 3, 5)]
    return "#%02x%02x%02x" % tuple(int(round(x + (y - x) * share)) for x, y in pairs)


def rubber(width, height, face, edge, back, radius, lip=0, sink=0):
    """Picture of a key: rounded, with a lip below it. Tk itself draws round corners with steps."""
    image = tk.PhotoImage(width=width, height=height)
    image.put(back, to=(0, 0, width, height))

    def plate(color, top, bottom, behind):
        image.put(color, to=(0, top + radius, width, bottom - radius))
        image.put(color, to=(radius, top, width - radius, bottom))
        for y in range(radius):
            for x in range(radius):
                away = ((radius - x - 0.5) ** 2 + (radius - y - 0.5) ** 2) ** 0.5
                share = min(1.0, max(0.0, radius - away + 0.5))
                if share <= 0:
                    continue
                for px, py, below in ((x, top + y, behind[0]), (width - 1 - x, top + y, behind[0]),
                                      (x, bottom - 1 - y, behind[1]), (width - 1 - x, bottom - 1 - y, behind[1])):
                    image.put(_mix(below, color, share), to=(px, py))

    if lip:
        plate(edge, lip, height, (back, back))
        plate(face, sink, height - lip + sink, (back, edge))
    else:
        plate(face, 0, height, (back, back))
    return image


class RubberKey(tk.Canvas):
    def __init__(self, window, parent, text, command, main=False, height=54):
        px = window.px
        self.command, self.window = command, window
        self.size = (px(WIDTH - 32), px(height))
        face, edge = (STRIP, STRIP_EDGE) if main else (KEY, KEY_EDGE)
        self.up = rubber(self.size[0], self.size[1], face, edge, PAGE, px(10), px(3))
        self.down = rubber(self.size[0], self.size[1], face, edge, PAGE, px(10), px(3), px(3))
        super().__init__(parent, width=self.size[0], height=self.size[1], bg=PAGE, highlightthickness=0, bd=0,
                         cursor="hand2", takefocus=1)
        self.face = self.create_image(0, 0, image=self.up, anchor="nw")
        self.words = self.create_text(self.size[0] // 2, (self.size[1] - px(3)) // 2, text=text, fill=INK,
                                      font=window.font(17, True))
        self.bind("<ButtonPress-1>", lambda event: self.press(True))
        self.bind("<ButtonRelease-1>", self.release)
        self.bind("<Return>", lambda event: self.command())
        self.bind("<space>", lambda event: self.command())
        # The keyboard user sees where he is.
        self.bind("<FocusIn>", lambda event: self.itemconfigure(self.words, font=window.font(17, True) + ("underline",)))
        self.bind("<FocusOut>", lambda event: self.itemconfigure(self.words, font=window.font(17, True)))

    def press(self, down):
        self.itemconfigure(self.face, image=self.down if down else self.up)
        self.coords(self.words, self.size[0] // 2, (self.size[1] - self.window.px(3)) // 2 + (self.window.px(3) if down else 0))

    def release(self, event):
        self.press(False)
        if 0 <= event.x < self.size[0] and 0 <= event.y < self.size[1]:
            self.command()


class RockerLine(tk.Canvas):
    """A line with the switch of a power strip."""

    def __init__(self, window, parent, text, command):
        px = window.px
        self.command, self.on = command, None
        width, height = px(WIDTH - 32), px(56)
        super().__init__(parent, width=width, height=height, bg=PAGE, highlightthickness=0, bd=0, cursor="hand2", takefocus=1)
        self.plate = rubber(width, height, KEY, KEY, PAGE, px(10))
        self.create_image(0, 0, image=self.plate, anchor="nw")
        self.words = self.create_text(px(14), height // 2, text=text, fill=INK, font=window.font(16, True), anchor="w")
        w, h, pad = px(58), px(32), px(3)
        self.frame = rubber(w, h, MAT_EDGE, MAT_EDGE, KEY, px(8))
        half = (w - 2 * pad) // 2
        x, y = width - px(14) - w, (height - h) // 2
        self.create_image(x, y, image=self.frame, anchor="nw")
        self.states = {}
        for on in (False, True):
            face = STRIP if on else OFF
            self.states[on] = (rubber(2 * half, h - 2 * pad, face, face, MAT_EDGE, px(5)),
                               rubber(half, h - 2 * pad, _mix(face, "#000000", 0.28), face, MAT_EDGE, px(5)),
                               x + pad + (half if on else 0), ON_STRIP if on else ON_MAT)
        self.back = self.create_image(x + pad, y + pad, anchor="nw")
        self.half = self.create_image(x + pad, y + pad, anchor="nw")
        r = px(5)
        cx, cy = x + pad + half // 2, y + h // 2
        self.ring = self.create_oval(cx - r, cy - r, cx + r, cy + r, width=px(2))
        cx += half
        self.line = self.create_line(cx, cy - r, cx, cy + r, width=px(2))
        self.top = y + pad
        for event in ("<Button-1>", "<Return>", "<space>"):
            self.bind(event, lambda e: self.command(not self.on))

    def show(self, on):
        if on == self.on:
            return
        self.on = on
        back, half, x, mark = self.states[on]
        self.itemconfigure(self.back, image=back)
        self.itemconfigure(self.half, image=half)
        self.coords(self.half, x, self.top)
        self.itemconfigure(self.ring, outline=mark)
        self.itemconfigure(self.line, fill=mark)


class Window(object):
    def __init__(self, root, app, messages):
        self.root, self.app, self.messages = root, app, messages
        self.shown = self.last_status = None
        k = root.winfo_fpixels("1i") / 96.0
        self.k = min(SCALES, key=lambda scale: abs(scale - k))
        self.code = 0
        self.build()
        self.poll()

    def px(self, value):
        return int(round(value * self.k))

    def font(self, size, bold=False):
        # A negative size is in pixels: letters and pictures grow together.
        return (FONT, -self.px(size)) + (("bold",) if bold else ())

    def build(self):
        px, root = self.px, self.root
        root.configure(bg=PAGE)
        self.heads = {state: tk.PhotoImage(file=resource(os.path.join("art", "head-%s-%d.png" % (state, round(self.k * 100)))))
                      for state in ("in", "out")}
        self.head = tk.Canvas(root, width=px(WIDTH), height=px(136), bg=PAGE, highlightthickness=0, bd=0)
        self.head.pack()
        self.strip = self.head.create_image(0, 0, anchor="nw")
        self.title = self.head.create_text(px(102), px(40), anchor="w", fill=ON_STRIP, font=self.font(23, True))
        self.subtitle = self.head.create_text(px(102), px(68), anchor="w", fill=ON_STRIP, font=self.font(15))
        self.body = tk.Frame(root, bg=PAGE)
        self.body.pack(fill="both", expand=True, padx=px(16), pady=(0, px(12)))

        # While waiting: what to do in the phone, and the code for the other way.
        width, height = px(WIDTH - 32), px(122)
        self.waiting = tk.Canvas(self.body, width=width, height=height, bg=PAGE, highlightthickness=0, bd=0)
        self.mat = rubber(width, height, MAT, MAT, PAGE, px(16))
        self.waiting.create_image(0, 0, image=self.mat, anchor="nw")
        self.waiting.create_text(px(18), px(26), text="O'zi ulanmasa, telefonda shu kodni yozing", anchor="w",
                                 fill=ON_MAT_MUTED, font=self.font(14))
        code = self.app.code
        self.waiting.create_text(px(18), px(74), text=code[:3] + " " + code[3:], anchor="w", fill=ON_MAT, font=self.font(44, True))
        self.address = self.waiting.create_text(width - px(18), px(74), anchor="e", justify="right", fill=ON_MAT_MUTED,
                                                font=self.font(14))

        self.send = RubberKey(self, self.body, "Telefonga fayl yuborish", self.choose_files, main=True, height=58)
        self.folder = RubberKey(self, self.body, "Kelgan fayllar", self.open_folder, height=52)
        self.auto = RockerLine(self, self.body, "Windows bilan birga ochilsin", self.app.set_autostart)
        self.message = tk.Label(self.body, bg=PAGE, fg=MUTED, font=self.font(13), anchor="w", justify="left",
                                wraplength=px(WIDTH - 36))
        self.message.pack(side="bottom", fill="x")

    def layout(self, connected):
        for part in (self.waiting, self.send, self.folder, self.auto):
            part.pack_forget()
        for part in ((self.send, self.folder, self.auto) if connected else (self.waiting, self.auto)):
            part.pack(pady=(0, self.px(10)))

    def poll(self):
        while True:
            try:
                self.message.configure(text=self.messages.get_nowait())
            except queue.Empty:
                break
        if self.app.restarting.is_set():
            self.code = RESTART
            self.root.quit()
            return
        status = self.app.status()
        if status != self.last_status:
            self.last_status = status
            connected = status[0] != "wait"
            self.head.itemconfigure(self.strip, image=self.heads["in" if connected else "out"])
            self.head.itemconfigure(self.title, text="Telefon ulandi" if connected else "Telefon kutilmoqda")
            self.head.itemconfigure(self.subtitle, text="Kompyuterni telefondan boshqaring" if connected
                                    else "Telefonda Pult Sichqoncha ilovasini oching")
            if connected != self.shown:
                self.shown = connected
                self.layout(connected)
            if not connected:
                self.waiting.itemconfigure(self.address, text="\n".join(self.app.addresses()[:3]))
        self.auto.show(self.app.autostart_enabled())
        self.root.after(POLL_MS, self.poll)

    def choose_files(self):
        paths = filedialog.askopenfilenames(parent=self.root, title="Telefonga yuboriladigan fayllar")
        if paths:
            self.app.send_files(list(paths))

    def open_folder(self):
        folder = self.app.downloads()
        os.makedirs(folder, exist_ok=True)
        if sys.platform == "win32":
            os.startfile(folder)


def _load_fonts():
    """Play comes with the program and is known only to it."""
    if sys.platform != "win32":
        return
    gdi32 = ctypes.WinDLL("gdi32")
    for name in ("play_400.ttf", "play_700.ttf"):
        for folder in ("", os.path.join("..", "app", "src", "main", "res", "font")):
            path = resource(os.path.join(folder, name))
            if os.path.exists(path):
                gdi32.AddFontResourceExW(ctypes.c_wchar_p(path), 0x10, None)
                break


def run(make_app, minimized, after_update=False):
    """Shows the window until it is closed (0) or the program has to start again (RESTART)."""
    if sys.platform == "win32":
        try:
            ctypes.WinDLL("shcore").SetProcessDpiAwareness(1)
            ctypes.WinDLL("shell32").SetCurrentProcessExplicitAppUserModelID("uz.pult.sichqoncha")
        except (OSError, AttributeError):
            pass
    _load_fonts()
    messages = queue.Queue(MAX_MESSAGES)

    def log(text):
        try:
            messages.put_nowait(time.strftime("%H:%M  ") + text)
        except queue.Full:
            pass

    root = tk.Tk()
    root.withdraw()
    app = _start_app(make_app, log, minimized, after_update)
    if app is None:
        root.destroy()
        return 1
    root.title(TITLE)
    try:
        root.iconphoto(True, tk.PhotoImage(file=resource("pult.png")))
    except tk.TclError:
        pass
    window = Window(root, app, messages)
    # High enough for everything that is shown while connected.
    size = (window.px(WIDTH), window.px(136 + 58 + 52 + 56 + 3 * 10 + 46))
    root.geometry("%dx%d" % size)
    root.resizable(False, False)
    if minimized:
        root.iconify()
    else:
        root.deiconify()
    root.mainloop()
    app.stop()
    root.destroy()
    return window.code
