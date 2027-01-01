# -*- coding: utf-8 -*-
"""The closed link of version 4, seen from the side of the phone."""
import hashlib
import http.server
import io
import os
import socket
import struct
import tempfile
import threading
import unittest

import pult_safe as safe
import pult_server as ps
from test_pult_server import wait_for

SECRET = "123456ABCDEFGH2345"


class CryptoTests(unittest.TestCase):
    def test_x25519_vectors(self):
        # RFC 7748, section 5.2 and 6.1
        self.assertEqual(safe.x25519(
            bytes.fromhex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
            bytes.fromhex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")).hex(),
            "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552")
        bob = bytes.fromhex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        self.assertEqual(safe.x25519(bob, (9).to_bytes(32, "little")).hex(),
                         "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")

    def test_gcm_vectors(self):
        # NIST GCM test cases 13 and 14
        gcm = safe.Gcm(bytes(32))
        self.assertEqual(gcm.seal(bytes(12), b"").hex(), "530f8afbc74536b9a963b4f1c4cb738b")
        closed = gcm.seal(bytes(12), bytes(16))
        self.assertEqual(closed.hex(), "cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919")
        self.assertEqual(gcm.open(bytes(12), closed), bytes(16))
        self.assertEqual(gcm.open(bytes(12), gcm.seal(bytes(12), b"")), b"")
        for bad in (closed[:-1], b"", closed[:5] + b"x" + closed[6:]):
            self.assertRaises(safe.Broken, gcm.open, bytes(12), bad)

    def test_same_keys_on_both_sides_and_same_as_in_kotlin(self):
        pc, phone = bytes(range(32)), bytes(range(32, 64))
        base = (9).to_bytes(32, "little")
        pc_public, phone_public = safe.x25519(pc, base), safe.x25519(phone, base)
        a = safe.Keys(pc, pc_public, phone_public, pc=True)
        b = safe.Keys(phone, pc_public, phone_public, pc=False)
        self.assertEqual((a.incoming, a.outgoing), (b.outgoing, b.incoming))
        self.assertEqual(a.proof(SECRET, "pc"), b.proof(SECRET, "pc"))
        self.assertEqual(a.incoming[0].hex(), "0f0116d5da57b1eb7f7a3df9c79d13f9c6a415e329b546567a6da996d5fe0fa3")
        self.assertEqual(a.proof(SECRET, "pc"), "4602cc4304bb6614746ad805d62f3f5969c501d24d7969ef01144712c80ea70b")
        self.assertRaises(safe.Broken, safe.Keys, pc, pc_public, bytes(32), True)

    def test_pieces_can_not_be_repeated_or_swapped(self):
        out, back = safe.Box(b"k" * 32, b"test"), safe.Box(b"k" * 32, b"test")
        one, two = out.close(b"bir"), out.close(b"ikki")
        self.assertEqual(back.open(one[4:]), b"bir")
        self.assertRaises(safe.Broken, back.open, one[4:])
        back = safe.Box(b"k" * 32, b"test")
        self.assertRaises(safe.Broken, back.open, two[4:])

    def test_reading_pieces(self):
        box = safe.Box(b"k" * 32, b"test")
        data = box.close(b"salom")
        self.assertEqual(safe.read_box(io.BytesIO(b"").read), b"")
        self.assertRaises(safe.Broken, safe.read_box, io.BytesIO(data[:-1]).read)
        self.assertRaises(safe.Broken, safe.read_box, io.BytesIO(data[:2]).read)
        self.assertRaises(safe.Broken, safe.read_box, io.BytesIO(b"\xff\xff\xff\xff").read)

    def test_closed_file(self):
        for size in (0, 1, safe.FILE_CHUNK, safe.FILE_CHUNK + 1, 3 * safe.FILE_CHUNK):
            body = os.urandom(size)
            closed = safe.SealedFile(io.BytesIO(body), safe.file_box("ab" * 32))
            parts = []
            while True:
                part = closed.read(10007)
                if not part:
                    break
                parts.append(part)
            data = b"".join(parts)
            self.assertEqual(len(data), safe.sealed_size(size))
            source, box, out = io.BytesIO(data), safe.file_box("ab" * 32), b""
            while True:
                chunk = box.open(safe.read_box(source.read))
                if not chunk:
                    break
                out += chunk
            self.assertEqual(out, body)


class Phone(object):
    """What the app does on its side of the link."""

    def __init__(self, conn):
        self.conn = conn
        self.reader = conn.makefile("rb")
        self.private, self.public = safe.new_pair()
        self.incoming = self.outgoing = self.keys = None
        self.pictures = []

    def close_link(self, pc_public):
        self.keys = safe.Keys(self.private, bytes.fromhex(pc_public), self.public, pc=False)
        self.incoming, self.outgoing = safe.Box(*self.keys.incoming), safe.Box(*self.keys.outgoing)

    def send(self, line):
        self.conn.sendall(self.outgoing.close(b"\x00" + line.encode()))

    def line(self, kind=None):
        while True:
            try:
                closed = safe.read_box(self.reader.read)
            except ConnectionError:      # Windows reports a closed link this way
                return None
            if not closed:
                return None
            data = self.incoming.open(closed)
            if data[0] == safe.PICTURE:
                self.pictures.append(struct.unpack(">HH", data[1:5]) + (data[5:],))
                if kind == "picture":
                    return "picture"
                continue
            text = data[1:].decode()
            if kind is None or text.split(" ")[0] == kind:
                return text

    def dial(self, secret):
        """The phone connects to the computer. Returns the answer to its proof."""
        greeting = self.reader.readline().decode().split()
        assert greeting[0] == "HELLO" and len(greeting[1]) == 64
        self.conn.sendall(("SAFE %s\n" % self.public.hex()).encode())
        self.close_link(greeting[1])
        self.send("AUTH " + self.keys.proof(secret, "phone"))
        return self.line().split()


class ClosedLinkTests(unittest.TestCase):
    def setUp(self):
        self.injector = ps.DryRunInjector()
        self.tools = ps.pult_pc.DryRunTools()
        self.updates = []
        self.messages = []
        self.server = ps.Server(self.injector, SECRET, "Uy-PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                                log=self.messages.append, tools=self.tools, updater=lambda *a: self.updates.append(a))
        self.server.start()
        self.phones = []

    def tearDown(self):
        for phone in self.phones:
            phone.reader.close()
            phone.conn.close()
        self.server.stop()

    def phone(self):
        phone = Phone(socket.create_connection(("127.0.0.1", self.server.tcp_port), timeout=5))
        self.phones.append(phone)
        return phone

    def test_long_secret_and_commands(self):
        phone = self.phone()
        answer = phone.dial(SECRET)
        self.assertEqual(answer[:2], ["OK", ps.b64("Uy-PC")])
        self.assertTrue(phone.keys.proves(SECRET, "pc", answer[2]))
        info = ps.unb64(phone.line("I").split()[1])
        self.assertIn("v=4", info)
        self.assertIn("safe=1", info)
        self.assertIn("update", info)
        phone.send("M 5 -3")
        phone.send("T " + ps.b64("parol\u2018 \u0434\u0443\u043d\u0451"))
        self.assertTrue(wait_for(lambda: self.injector.snapshot() == [("move", 5, -3), ("text", "parol\u2018 \u0434\u0443\u043d\u0451")]))
        phone.send("V 640 50 1")
        self.assertEqual(phone.line("picture"), "picture")
        self.assertEqual(phone.pictures[0], (16, 9, ps.pult_pc.TEST_JPEG))
        phone.send("P")
        self.assertEqual(phone.line(), "P")

    def test_short_code_gets_the_long_one(self):
        phone = self.phone()
        answer = phone.dial("123456")
        self.assertEqual(answer[0], "OK")
        self.assertTrue(phone.keys.proves("123456", "pc", answer[2]))
        self.assertEqual(phone.line("KEY"), "KEY ABCDEFGH2345")

    def test_wrong_secret_is_refused_and_blocked(self):
        for _ in range(ps.MAX_FAILS):
            self.assertEqual(self.phone().dial("654321"), ["NO"])
        last = self.phone()
        self.assertEqual(last.reader.readline(), b"NO\n")

    def test_changed_data_ends_the_link(self):
        phone = self.phone()
        phone.dial(SECRET)
        phone.line("I")
        phone.conn.sendall(struct.pack(">I", 20) + b"x" * 20)
        self.assertIsNone(phone.line())
        self.assertEqual(self.injector.snapshot(), [])

    def test_open_words_after_the_handshake_are_not_understood(self):
        phone = self.phone()
        phone.dial(SECRET)
        phone.line("I")
        phone.conn.sendall(b"M 1 1\nM 1 1\n")
        phone.conn.shutdown(socket.SHUT_WR)
        self.assertIsNone(phone.line())
        self.assertEqual(self.injector.snapshot(), [])

    def test_volume_and_windows(self):
        phone = self.phone()
        phone.dial(SECRET)
        phone.send("L")
        self.assertEqual(phone.line("L"), "L 35 0")
        phone.send("L 60")
        self.assertEqual(phone.line("L"), "L 60 0")
        phone.send("L m 1")
        self.assertEqual(phone.line("L"), "L 60 1")
        phone.send("Q")
        rows = ps.unb64(phone.line("Q").split()[1]).split("\n")
        self.assertEqual(rows[0], "101\tDarslik - PowerPoint")
        phone.send("Q 102 focus")
        self.assertTrue(ps.unb64(phone.line("Q").split()[1]).startswith("102\t"))
        phone.send("Q 102 close")
        self.assertNotIn("102\t", ps.unb64(phone.line("Q").split()[1]))
        self.tools.volume = lambda: None
        phone.send("L")
        self.assertEqual(phone.line("L"), "L - 0")

    def test_only_a_closed_link_may_update_the_program(self):
        command = "N 8080 /d/abcdefghijklmnop %s %s" % ("ab" * 32, "cd" * 32)
        old = socket.create_connection(("127.0.0.1", self.server.tcp_port), timeout=5)
        reader = old.makefile("rb")
        nonce = reader.readline().decode().split()[1]
        old.sendall(("AUTH %s\n%s\nP\n" % (ps.hmac_hex("123456", nonce), command)).encode())
        while reader.readline() != b"P\n":
            pass
        reader.close()
        old.close()
        self.assertEqual(self.updates, [])
        phone = self.phone()
        phone.dial(SECRET)
        phone.send(command)
        self.assertTrue(wait_for(lambda: len(self.updates) == 1))
        self.assertEqual(self.updates[0][1:], (8080, "/d/abcdefghijklmnop", "ab" * 32, "cd" * 32))


class DialTests(unittest.TestCase):
    """The program calls the phone."""

    def setUp(self):
        self.server = ps.Server(ps.DryRunInjector(), SECRET, "Uy-PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                                log=lambda m: None, tools=ps.pult_pc.DryRunTools())
        self.server.start()
        self.listener = socket.create_server(("127.0.0.1", 0))
        self.listener.settimeout(5)
        self.link = ps.PhoneLink(self.server, self.server.code, "127.0.0.1", find=lambda: [],
                                 port=self.listener.getsockname()[1], retry_seconds=0.2)
        self.link.start()

    def tearDown(self):
        self.listener.close()
        self.server.stop()
        self.link.stop()

    def accept(self):
        conn, _ = self.listener.accept()
        conn.settimeout(5)
        phone = Phone(conn)
        conn.sendall(("PHONE %s\n" % phone.public.hex()).encode())
        greeting = phone.reader.readline().decode().split()
        self.assertEqual(greeting[0], "SAFE")
        phone.close_link(greeting[1])
        return phone

    def test_both_sides_prove_themselves(self):
        phone = self.accept()
        kind, proof, name = phone.line().split()
        self.assertEqual((kind, ps.unb64(name)), ("PC", "Uy-PC"))
        self.assertTrue(phone.keys.proves(SECRET, "pc", proof))
        phone.send("AUTH " + phone.keys.proof(SECRET, "phone"))
        self.assertEqual(phone.line(), "OK " + ps.b64("Uy-PC"))
        phone.send("M 1 2")
        self.assertTrue(wait_for(lambda: ("move", 1, 2) in self.server.injector.snapshot()))
        phone.reader.close()
        phone.conn.close()

    def test_a_phone_without_the_secret_gets_no_control(self):
        phone = self.accept()
        phone.line()
        phone.send("AUTH " + phone.keys.proof("123456", "phone"))
        phone.send("M 1 2")
        self.assertIsNone(phone.line())
        self.assertEqual(self.server.injector.snapshot(), [])
        phone.reader.close()
        phone.conn.close()


class FileTests(unittest.TestCase):
    def setUp(self):
        self.body = os.urandom(700000)
        self.key = "5a" * 32
        self.posted = {}
        test = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                data = safe.SealedFile(io.BytesIO(test.body), safe.file_box(test.key)).read()
                if self.path.endswith("short"):
                    data = data[:300000]
                self.send_response(200)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def do_POST(self):
                test.posted[self.path] = self.rfile.read(int(self.headers["Content-Length"]))
                self.send_response(200)
                self.send_header("Content-Length", "0")
                self.end_headers()

            def log_message(self, *args):
                pass

        self.web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.web.server_address[1]
        threading.Thread(target=self.web.serve_forever, daemon=True).start()
        self.temp = tempfile.TemporaryDirectory()
        self.messages = []

    def tearDown(self):
        self.web.shutdown()
        self.web.server_close()
        self.temp.cleanup()

    def test_closed_file_from_the_phone(self):
        fetcher = ps.FileFetcher(log=self.messages.append, folder=self.temp.name, opener=lambda p: None)
        path = fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijklmnop", False, "a.bin", self.key)
        with open(path, "rb") as handle:
            self.assertEqual(handle.read(), self.body)
        os.remove(path)
        self.assertIsNone(fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijklmnop", False, "a.bin", "00" * 32))
        self.assertIsNone(fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijk-short", False, "a.bin", self.key))
        self.assertEqual(os.listdir(self.temp.name), [])

    def test_closed_file_to_the_phone(self):
        path = os.path.join(self.temp.name, "Dars 1.txt")
        with open(path, "wb") as handle:
            handle.write(self.body)
        self.assertTrue(ps.upload_file("127.0.0.1", self.port, "/u/abcdefghijklmnop", path, self.messages.append, self.key))
        (target, data), = self.posted.items()
        query = dict(part.split("=", 1) for part in target.split("?", 1)[1].split("&"))
        self.assertEqual((query["name"], query["size"]), ("Dars%201.txt", "700000"))
        one = ps.hmac.new(bytes.fromhex(self.key), query["sealed"].encode(), hashlib.sha256).hexdigest()
        source, box, out = io.BytesIO(data), safe.file_box(one), b""
        while True:
            chunk = box.open(safe.read_box(source.read))
            if not chunk:
                break
            out += chunk
        self.assertEqual(out, self.body)

    def test_the_program_replaces_itself(self):
        exe = os.path.join(self.temp.name, "PultServer-123456-127.0.0.1.exe")
        with open(exe, "wb") as handle:
            handle.write(b"eski")
        restarted, answers = [], []

        class Session(object):
            peer = "127.0.0.1"
            send = staticmethod(answers.append)

        update = ps.Updater(exe, lambda: restarted.append(1), self.messages.append)
        update(Session, self.port, "/d/abcdefghijklmnop", "00" * 32, self.key)
        self.assertEqual((answers, restarted), (["N 0"], []))
        with open(exe, "rb") as handle:
            self.assertEqual(handle.read(), b"eski")
        update(Session, self.port, "/d/abcdefghijklmnop", hashlib.sha256(self.body).hexdigest(), self.key)
        self.assertEqual((answers, restarted), (["N 0", "N 1"], [1]))
        with open(exe, "rb") as handle:
            self.assertEqual(handle.read(), self.body)
        ps.forget_old_copy(exe)
        self.assertEqual(os.listdir(self.temp.name), [os.path.basename(exe)])


if __name__ == "__main__":
    unittest.main()
