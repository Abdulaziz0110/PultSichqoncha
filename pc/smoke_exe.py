"""Starts the built PultServer.exe under the name the phone gives it and checks that it connects and works.

Usage: python smoke_exe.py dist/PultServer.exe
Saves the picture of the screen that the program sent to dist/screen.jpg.
"""
import base64
import ctypes
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time

import pult_pc
import pult_server as ps


def next_line(reader, kind):
    while True:
        line = reader.readline().decode("ascii")
        assert line, "the program closed the link"
        if line.startswith(kind + " ") or line.strip() == kind:
            return line.split()


def cursor():
    point = pult_pc._POINT()
    ctypes.WinDLL("user32").GetCursorPos(ctypes.byref(point))
    return point.x, point.y


def main():
    folder = tempfile.mkdtemp()
    exe = os.path.join(folder, "PultServer-482913-127.0.0.1.exe")
    shutil.copy(sys.argv[1], exe)
    listener = socket.create_server(("127.0.0.1", ps.PHONE_PORT))
    listener.settimeout(90)
    process = subprocess.Popen([exe, "--no-bluetooth"])
    try:
        conn, _ = listener.accept()
        conn.settimeout(20)
        reader = conn.makefile("rb")
        conn.sendall(b"PHONE 0011223344556677\n")
        kind, proof, nonce, _name = reader.readline().decode().split()
        assert kind == "PC" and proof == ps.hmac_hex("482913", "pc:0011223344556677"), "wrong code"
        conn.sendall(("AUTH %s\nP\n" % ps.hmac_hex("482913", nonce)).encode())
        assert reader.readline().startswith(b"OK "), "no OK"
        info = ps.unb64(next_line(reader, "I")[1])
        print(info)
        assert "v=3" in info and "screen" in info, "no screen"
        print("connected by itself: OK")

        time.sleep(2)
        conn.sendall(b"A 20000 20000\n")
        time.sleep(0.5)
        before = cursor()
        conn.sendall(b"M 40 30\n")
        time.sleep(0.5)
        after = cursor()
        print("cursor", before, after)
        assert after != before, "the mouse does not move"

        conn.sendall(b"V 1280 70 1\n")
        _, width, height, data = next_line(reader, "F")
        picture = base64.b64decode(data)
        assert pult_pc.jpeg_size(picture) == (int(width), int(height)), "bad picture"
        with open(os.path.join(os.path.dirname(sys.argv[1]), "screen.jpg"), "wb") as handle:
            handle.write(picture)
        print("screen picture %s x %s, %d bytes: OK" % (width, height, len(picture)))

        text = "Salom, o\u2018zbek \u0434\u0443\u043d\u0451"
        conn.sendall(("X %s\nY\n" % ps.b64(text)).encode())
        assert ps.unb64(next_line(reader, "Y")[1]) == text, "clipboard"
        print("clipboard: OK")

        second = subprocess.run([exe, "--no-bluetooth", "--min"], timeout=60)
        assert second.returncode == 1, "a second copy must close itself"
        print("second copy closes itself: OK")
    finally:
        subprocess.call(["taskkill", "/PID", str(process.pid), "/T", "/F"])


if __name__ == "__main__":
    main()
