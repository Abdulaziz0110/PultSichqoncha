"""Starts the built PultServer.exe under the name the phone gives it and checks that it connects, works and updates.

Usage: python smoke_exe.py dist/PultServer.exe
Saves pictures of the screen that the program sent next to the exe.
"""
import ctypes
import hashlib
import http.server
import io
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time

import pult_pc
import pult_safe
import pult_server as ps
from test_pult_safe import Phone

SECRET = "482913ABCDEFGHJKLM"


def cursor():
    point = pult_pc._POINT()
    ctypes.WinDLL("user32").GetCursorPos(ctypes.byref(point))
    return point.x, point.y


def welcome(listener):
    """The program calls the phone: both prove that they know the secret."""
    conn, _ = listener.accept()
    conn.settimeout(20)
    phone = Phone(conn)
    conn.sendall(("PHONE %s\n" % phone.public.hex()).encode())
    kind, public = phone.reader.readline().decode().split()
    assert kind == "SAFE", "an open link"
    phone.close_link(public)
    kind, proof, _name = phone.line().split()
    assert kind == "PC" and phone.keys.proves(SECRET, "pc", proof), "wrong secret"
    phone.send("AUTH " + phone.keys.proof(SECRET, "phone"))
    assert phone.line().startswith("OK "), "no OK"
    info = ps.unb64(phone.line("I").split()[1])
    print(info)
    assert "v=4" in info and "safe=1" in info and "screen" in info and "update" in info, "something is missing"
    return phone


def picture(phone, name):
    phone.pictures.clear()
    phone.send("V 1280 80 1")
    assert phone.line("picture") == "picture"
    width, height, data = phone.pictures[0]
    assert pult_pc.jpeg_size(data) == (width, height), "bad picture"
    with open(os.path.join(os.path.dirname(sys.argv[1]), name), "wb") as handle:
        handle.write(data)
    print("screen picture %s x %s, %d bytes: OK" % (width, height, len(data)))


def serve(body, key):
    """The web server of the phone with the newer program."""
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            data = pult_safe.SealedFile(io.BytesIO(body), pult_safe.file_box(key)).read()
            self.send_response(200)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *args):
            pass

    web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=web.serve_forever, daemon=True).start()
    return web.server_address[1]


def main():
    folder = tempfile.mkdtemp()
    exe = os.path.join(folder, "PultServer-%s-127.0.0.1.exe" % SECRET)
    shutil.copy(sys.argv[1], exe)
    listener = socket.create_server(("127.0.0.1", ps.PHONE_PORT))
    listener.settimeout(120)
    process = subprocess.Popen([exe, "--no-bluetooth"])
    try:
        phone = welcome(listener)
        print("connected by itself over a closed link: OK")

        time.sleep(3)
        phone.send("A 20000 60000")
        time.sleep(0.5)
        before = cursor()
        phone.send("M 40 -30")
        time.sleep(0.5)
        after = cursor()
        print("cursor", before, after)
        assert after != before, "the mouse does not move"
        picture(phone, "screen.jpg")

        text = "Salom, o\u2018zbek \u0434\u0443\u043d\u0451"
        phone.send("X " + ps.b64(text))
        phone.send("Y")
        assert ps.unb64(phone.line("Y").split()[1]) == text, "clipboard"
        print("clipboard: OK")

        phone.send("Q")
        answer = phone.line("Q")
        print("windows:", answer[:200])
        phone.send("P")
        assert phone.line("P") == "P"

        second = subprocess.run([exe, "--no-bluetooth", "--min"], timeout=90)
        assert second.returncode == 1, "a second copy must close itself"
        print("second copy closes itself: OK")

        with open(sys.argv[1], "rb") as handle:
            body = handle.read()
        # A few bytes more at the end: another file, the same program.
        newer, key = body + b"\0" * 64, "5a" * 32
        port = serve(newer, key)
        phone.send("N %d /d/abcdefghijklmnop %s %s" % (port, hashlib.sha256(newer).hexdigest(), key))
        assert phone.line("N") == "N 1", "the new program was not taken"
        phone = welcome(listener)
        with open(exe, "rb") as handle:
            assert hashlib.sha256(handle.read()).digest() == hashlib.sha256(newer).digest(), "the old file is still there"
        for _ in range(60):
            if not os.path.exists(exe + ".old"):
                break
            time.sleep(0.5)
        assert not os.path.exists(exe + ".old"), "the old program was not removed"
        print("the program replaced itself and came back: OK")
        picture(phone, "screen-yangi.jpg")
    finally:
        subprocess.call(["taskkill", "/IM", os.path.basename(exe), "/T", "/F"])
        process.wait(20)


if __name__ == "__main__":
    main()
