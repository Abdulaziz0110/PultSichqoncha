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
NAVY = "#151B3D"
NAVY_SOFT = "#AEB6E0"
AMBER = "#FFB52E"
GREEN = "#5FD38A"
PAGE = "#F3F4F9"
CARD = "#FFFFFF"
INK = "#1B2033"
MUTED = "#5C6280"
INDIGO = "#3446B8"
INDIGO_DARK = "#28389B"
LINE = "#D9DCEA"
FONT = "Segoe UI" if sys.platform == "win32" else "DejaVu Sans"
POLL_MS = 250
MAX_MESSAGES = 200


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


def _start_app(make_app, log, minimized):
    """Starts the links. When an older copy is running it is shown, or replaced after a question."""
    try:
        app = make_app(log)
        app.start()
        return app
    except OSError:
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

class FlatButton(tk.Label):
    def __init__(self, parent, text, command, primary=False, **options):
        self.command = command
        self.colors = (INDIGO, INDIGO_DARK, "#FFFFFF") if primary else ("#E7E9F5", "#D8DCF0", INK)
        super().__init__(parent, text=text, bg=self.colors[0], fg=self.colors[2], cursor="hand2", takefocus=1, **options)
        self.bind("<Button-1>", lambda event: self.command())
        self.bind("<Return>", lambda event: self.command())
        self.bind("<space>", lambda event: self.command())
        self.bind("<Enter>", lambda event: self.configure(bg=self.colors[1]))
        self.bind("<Leave>", lambda event: self.configure(bg=self.colors[0]))


class Window(object):
    def __init__(self, root, app, messages):
        self.root = root
        self.app = app
        self.messages = messages
        self.shown = None
        self.last_status = None
        self.k = max(1.0, root.winfo_fpixels("1i") / 96.0)
        self.build()
        self.poll()

    def px(self, value):
        return int(round(value * self.k))

    def font(self, size, bold=False):
        return (FONT, size, "bold") if bold else (FONT, size)

    def build(self):
        px, root = self.px, self.root
        root.configure(bg=PAGE)
        head = tk.Frame(root, bg=NAVY)
        head.pack(fill="x")
        row = tk.Frame(head, bg=NAVY)
        row.pack(fill="x", padx=px(24), pady=(px(22), px(20)))
        self.lamp = tk.Canvas(row, width=px(44), height=px(44), bg=NAVY, highlightthickness=0)
        self.lamp.pack(side="left", padx=(0, px(16)))
        texts = tk.Frame(row, bg=NAVY)
        texts.pack(side="left", fill="x", expand=True)
        self.title = tk.Label(texts, bg=NAVY, fg="#FFFFFF", font=self.font(16, True), anchor="w")
        self.title.pack(fill="x")
        self.subtitle = tk.Label(texts, bg=NAVY, fg=NAVY_SOFT, font=self.font(10), anchor="w", justify="left",
                                 wraplength=px(360))
        self.subtitle.pack(fill="x")

        self.body = tk.Frame(root, bg=PAGE)
        self.body.pack(fill="both", expand=True, padx=px(20), pady=px(16))

        self.steps = self.card(self.body)
        tk.Label(self.steps, text="Telefonni ulash", bg=CARD, fg=INK, font=self.font(12, True), anchor="w").pack(fill="x")
        tk.Label(self.steps, bg=CARD, fg=INK, font=self.font(10), anchor="w", justify="left", wraplength=px(410),
                 text="1. Telefon va kompyuter bitta Wi-Fi tarmog'ida bo'lsin.\n"
                      "2. Telefonda Pult Sichqoncha ilovasini oching.\n"
                      "Shu yetarli: dastur telefonga o'zi ulanadi.").pack(fill="x", pady=(px(4), px(10)))
        code = self.app.code
        line = tk.Frame(self.steps, bg=CARD)
        line.pack(fill="x")
        tk.Label(line, text="O'zi ulanmasa, telefonda shu kodni kiriting:", bg=CARD, fg=MUTED,
                 font=self.font(9), anchor="w").pack(fill="x")
        tk.Label(line, text=code[:3] + " " + code[3:], bg=CARD, fg=INDIGO, font=self.font(22, True), anchor="w").pack(side="left")
        self.address = tk.Label(line, bg=CARD, fg=MUTED, font=self.font(9), anchor="e", justify="right")
        self.address.pack(side="right")

        self.actions = self.card(self.body)
        FlatButton(self.actions, "Telefonga fayl yuborish", self.choose_files, primary=True, font=self.font(11, True),
                   pady=px(9)).pack(fill="x")
        FlatButton(self.actions, "Telefondan kelgan fayllar", self.open_folder, font=self.font(10),
                   pady=px(8)).pack(fill="x", pady=(px(8), 0))

        self.options = self.card(self.body)
        self.auto = tk.BooleanVar(value=False)
        tk.Checkbutton(self.options, text="Kompyuter yoqilganda dastur o'zi ochilsin", variable=self.auto,
                       command=lambda: self.app.set_autostart(self.auto.get()), bg=CARD, fg=INK, activebackground=CARD,
                       selectcolor=CARD, font=self.font(10), anchor="w", bd=0, highlightthickness=0).pack(fill="x")
        tk.Label(self.options, bg=CARD, fg=MUTED, font=self.font(9), anchor="w", justify="left", wraplength=px(410),
                 text="Yoqsangiz, bu faylni ko'chirmang va o'chirmang.").pack(fill="x")

        self.message = tk.Label(self.body, bg=PAGE, fg=MUTED, font=self.font(9), anchor="w", justify="left",
                                wraplength=px(440))
        self.message.pack(side="bottom", fill="x")

    def card(self, parent):
        outer = tk.Frame(parent, bg=LINE)
        inner = tk.Frame(outer, bg=CARD)
        inner.pack(fill="both", expand=True, padx=1, pady=1)
        content = tk.Frame(inner, bg=CARD)
        content.pack(fill="both", expand=True, padx=self.px(16), pady=self.px(12))
        content.outer = outer
        return content

    def layout(self, connected):
        for part in (self.steps, self.actions, self.options):
            part.outer.pack_forget()
        for part in ((self.actions, self.options) if connected else (self.steps, self.options)):
            part.outer.pack(fill="x", pady=(0, self.px(12)))

    def draw_lamp(self, connected):
        px, lamp = self.px, self.lamp
        color = GREEN if connected else AMBER
        lamp.delete("all")
        lamp.create_oval(px(2), px(2), px(42), px(42), outline=color, width=px(2))
        if connected:
            lamp.create_line(px(13), px(23), px(20), px(30), px(32), px(15), fill=color, width=px(4),
                             capstyle="round", joinstyle="round")
        else:
            for i in range(3):
                x = 13 + 9 * i
                lamp.create_oval(px(x - 2), px(20), px(x + 2), px(24), fill=color, outline=color)

    def poll(self):
        while True:
            try:
                self.message.configure(text=self.messages.get_nowait())
            except queue.Empty:
                break
        status = self.app.status()
        if status != self.last_status:
            self.last_status = status
            connected = status[0] != "wait"
            self.draw_lamp(connected)
            self.title.configure(text="Telefon ulandi" if connected else "Telefon kutilmoqda")
            self.subtitle.configure(text="Endi kompyuterni telefondan boshqaring."
                                    if connected else "Telefonda ilovani ochsangiz, o'zi ulanadi.")
            if connected != self.shown:
                self.shown = connected
                self.layout(connected)
            if not connected:
                self.address.configure(text="\n".join(self.app.addresses()[:3]))
        enabled = self.app.autostart_enabled()
        if self.auto.get() != enabled:
            self.auto.set(enabled)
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


def run(make_app, minimized):
    if sys.platform == "win32":
        try:
            ctypes.WinDLL("shcore").SetProcessDpiAwareness(1)
            ctypes.WinDLL("shell32").SetCurrentProcessExplicitAppUserModelID("uz.pult.sichqoncha")
        except (OSError, AttributeError):
            pass
    messages = queue.Queue(MAX_MESSAGES)

    def log(text):
        try:
            messages.put_nowait(time.strftime("%H:%M  ") + text)
        except queue.Full:
            pass

    root = tk.Tk()
    root.withdraw()
    app = _start_app(make_app, log, minimized)
    if app is None:
        root.destroy()
        return 1
    root.title(TITLE)
    try:
        root.iconphoto(True, tk.PhotoImage(file=resource("pult.png")))
    except tk.TclError:
        pass
    window = Window(root, app, messages)
    root.geometry("%dx%d" % (window.px(480), window.px(420)))
    root.minsize(window.px(480), window.px(420))
    if minimized:
        root.iconify()
    else:
        root.deiconify()
    root.mainloop()
    app.stop()
    return 0
