import socket
import time
import unittest

import pult_server as ps


def wait_for(predicate, timeout=3.0):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        if predicate():
            return True
        time.sleep(0.02)
    return False


class ParseTests(unittest.TestCase):
    def test_commands(self):
        self.assertEqual(ps.parse_command("M 5 -3\n"), ("move", 5, -3))
        self.assertEqual(ps.parse_command("S -2 1"), ("scroll", -2, 1))
        self.assertEqual(ps.parse_command("B 1 1"), ("button", 1, True))
        self.assertEqual(ps.parse_command("B 2 0"), ("button", 2, False))
        self.assertEqual(ps.parse_command("K 1 6"), ("key", 1, 6))
        self.assertEqual(ps.parse_command("C 233"), ("consumer", 233))
        self.assertEqual(ps.parse_command("T U2Fsb20sINCU0YPQvdGRIG/igJg="),
                         ("text", "Salom, \u0414\u0443\u043d\u0451 o\u2018"))

    def test_rejects_garbage(self):
        for bad in ["", "X 1", "M 1", "M a b", "M 99999 0", "B 3 1", "B 1 2", "K 16 0", "K 0 300",
                    "C 7", "T ***", "T", "S 5000 0", "M 1 2 3"]:
            self.assertIsNone(ps.parse_command(bad), bad)

    def test_text_limit(self):
        big = ps.b64("a" * (ps.MAX_TEXT_CHARS + 1))
        self.assertIsNone(ps.parse_command("T " + big))

    def test_hmac_vector_matches_kotlin(self):
        self.assertEqual(
            ps.hmac_hex("123456", "abcdef0123456789"),
            "f0bc21370ffdf01aebadc7c49d33a8e54d3461a6f3d6e117b4c7a5563efad49f",
        )

    def test_key_mapping(self):
        self.assertEqual(ps.usage_to_vk(0x04), (0x41, False))
        self.assertEqual(ps.usage_to_vk(0x1D), (0x5A, False))
        self.assertEqual(ps.usage_to_vk(0x1E), (0x31, False))
        self.assertEqual(ps.usage_to_vk(0x27), (0x30, False))
        self.assertEqual(ps.usage_to_vk(0x28), (0x0D, False))
        self.assertEqual(ps.usage_to_vk(0x3E), (0x74, False))  # F5
        self.assertEqual(ps.usage_to_vk(0x4F), (0x27, True))   # Right
        self.assertEqual(ps.usage_to_vk(0x50), (0x25, True))   # Left
        self.assertEqual(ps.usage_to_vk(0x2A), (0x08, False))  # Backspace
        self.assertIsNone(ps.usage_to_vk(0x00))
        self.assertIsNone(ps.usage_to_vk(0xFF))

    def test_every_phone_key_is_mapped(self):
        # usages the Android app can send (see Keys in engine module)
        for usage in (0x04, 0x05, 0x06, 0x0F, 0x16, 0x19, 0x1A, 0x1B, 0x1D, 0x28, 0x29, 0x2A, 0x2B,
                      0x2C, 0x3E, 0x4A, 0x4B, 0x4C, 0x4D, 0x4E, 0x4F, 0x50, 0x51, 0x52):
            self.assertIsNotNone(ps.usage_to_vk(usage), hex(usage))
        for usage in (0x39, 0x3A, 0x45, 0x46, 0x49, 0x65, 0x07, 0x08, 0x09, 0x11, 0x13, 0x15, 0x17, 0x1C):
            self.assertIsNotNone(ps.usage_to_vk(usage), hex(usage))
        for usage in (0xCD, 0xB5, 0xB6, 0xE2, 0xE9, 0xEA, 0xB7, 0x223):
            self.assertIn(usage, ps.CONSUMER_KEYS)
        self.assertEqual(ps.parse_command("C 547"), ("consumer", 0x223))


class ServerTests(unittest.TestCase):
    def setUp(self):
        self.injector = ps.DryRunInjector()
        self.server = ps.Server(self.injector, "123456", "Test-PC", tcp_port=0, discovery_port=0,
                                bind="127.0.0.1", log=lambda message: None)
        self.server.start()

    def tearDown(self):
        self.server.stop()

    def connect(self, code="123456"):
        sock = socket.create_connection(("127.0.0.1", self.server.tcp_port), timeout=3)
        reader = sock.makefile("rb")
        hello = reader.readline().decode().strip()
        self.assertTrue(hello.startswith("HELLO "))
        nonce = hello.split(" ")[1]
        sock.sendall(("AUTH %s\n" % ps.hmac_hex(code, nonce)).encode())
        reply = reader.readline().decode().strip()
        return sock, reader, reply

    def test_wrong_code_is_rejected(self):
        sock, reader, reply = self.connect("000000")
        self.assertEqual(reply, "NO")
        sock.sendall(b"M 1 1\n")
        time.sleep(0.2)
        self.assertEqual(self.injector.snapshot(), [])
        sock.close()

    def test_commands_are_applied(self):
        sock, reader, reply = self.connect()
        self.assertEqual(reply, "OK " + ps.b64("Test-PC"))
        lines = ["M 5 -3", "S -2 1", "B 1 1", "B 1 0", "K 1 6", "C 233",
                 "T " + ps.b64("\u0414\u0443\u043d\u0451"), "garbage", "M 1 2"]
        sock.sendall(("\n".join(lines) + "\n").encode())
        expected = [
            ("move", 5, -3), ("scroll", -2, 1), ("button", 1, True), ("button", 1, False),
            ("key", 1, 6), ("consumer", 233), ("text", "\u0414\u0443\u043d\u0451"), ("move", 1, 2),
        ]
        self.assertTrue(wait_for(lambda: len(self.injector.snapshot()) >= len(expected)))
        self.assertEqual(self.injector.snapshot(), expected)
        sock.close()

    def test_held_button_is_released_on_disconnect(self):
        sock, reader, reply = self.connect()
        sock.sendall(b"B 2 1\n")
        self.assertTrue(wait_for(lambda: ("button", 2, True) in self.injector.snapshot()))
        reader.close()
        sock.close()
        self.assertTrue(wait_for(lambda: ("button", 2, False) in self.injector.snapshot()))

    def test_discovery_reply(self):
        udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        udp.settimeout(3)
        udp.sendto(b"PULT?", ("127.0.0.1", self.server.discovery_port))
        data, _ = udp.recvfrom(256)
        udp.close()
        self.assertEqual(data.decode(), "PULT! %d %s" % (self.server.tcp_port, ps.b64("Test-PC")))

    def test_too_many_wrong_codes_are_blocked(self):
        for _ in range(ps.MAX_FAILS):
            sock, reader, reply = self.connect("111111")
            self.assertEqual(reply, "NO")
            sock.close()
        sock = socket.create_connection(("127.0.0.1", self.server.tcp_port), timeout=3)
        reader = sock.makefile("rb")
        self.assertEqual(reader.readline().decode().strip(), "NO")
        sock.close()

    def test_good_code_after_failures_clears_counter(self):
        sock, reader, reply = self.connect("111111")
        sock.close()
        sock, reader, reply = self.connect()
        self.assertTrue(reply.startswith("OK"))
        sock.close()


class CodeFileTests(unittest.TestCase):
    def test_code_is_created_and_reused(self):
        import os
        import tempfile
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "pult_code.txt")
            first = ps.load_or_create_secret(path)
            self.assertTrue(ps.is_secret(first) and len(first) == 18, first)
            self.assertEqual(ps.load_or_create_secret(path), first)
            with open(path, "w") as handle:
                handle.write("abc")
            self.assertTrue(ps.is_secret(ps.load_or_create_secret(path)))
            # The file of version 3 holds only the digits: they stay, the letters are added.
            with open(path, "w") as handle:
                handle.write("482913\n")
            grown = ps.load_or_create_secret(path)
            self.assertTrue(grown.startswith("482913") and len(grown) == 18)
            self.assertEqual(ps.load_or_create_secret(path), grown)



class FakeBtApi(object):
    """Pretends to be Windows: one paired phone whose 'RFCOMM socket' is a local socket pair."""

    def __init__(self, devices, accept_address):
        self.devices = devices
        self.accept_address = accept_address
        self.phone_side = None
        self.attempts = []

    def paired_devices(self):
        return list(self.devices)

    def connect(self, address, service_uuid):
        self.attempts.append(address)
        if address != self.accept_address or self.phone_side is not None:
            return None
        pc, phone = socket.socketpair()
        self.phone_side = phone
        return pc

    def send(self, handle, data):
        try:
            handle.sendall(data)
            return True
        except OSError:
            return False

    def recv(self, handle, size):
        try:
            return handle.recv(size)
        except OSError:
            return b""

    def close(self, handle):
        try:
            handle.close()
        except OSError:
            pass


class BluetoothTests(unittest.TestCase):
    def test_structure_sizes_match_windows_x64(self):
        import ctypes
        if ctypes.sizeof(ctypes.c_void_p) == 8:
            self.assertEqual(ctypes.sizeof(ps.BLUETOOTH_DEVICE_INFO), 560)
            self.assertEqual(ctypes.sizeof(ps.BLUETOOTH_DEVICE_SEARCH_PARAMS), 40)
        self.assertEqual(ctypes.sizeof(ps.SOCKADDR_BTH), 30)

    def test_guid_layout(self):
        raw = ps.guid_bytes("00112233-4455-6677-8899-aabbccddeeff")
        self.assertEqual(raw, bytes([0x33, 0x22, 0x11, 0x00, 0x55, 0x44, 0x77, 0x66,
                                     0x88, 0x99, 0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF]))

    def test_device_name_and_address(self):
        info = ps.BLUETOOTH_DEVICE_INFO()
        name = "Redmi Note А"
        data = name.encode("utf-16-le")
        for i in range(0, len(data), 2):
            info.szName[i // 2] = data[i] | (data[i + 1] << 8)
        self.assertEqual(ps.device_name(info), name)
        d = ps.PairedDevice("x", 0x001A7DDA7113, 0x5A020C, False)
        self.assertEqual(d.address_text, "00:1A:7D:DA:71:13")
        self.assertTrue(d.is_phone)
        self.assertFalse(ps.PairedDevice("headset", 1, 0x240404, True).is_phone)

    def test_candidates_prefer_phones_and_last_used(self):
        a = ps.PairedDevice("Zeta phone", 1, 0x5A020C, False)
        b = ps.PairedDevice("Alpha phone", 2, 0x5A020C, False)
        h = ps.PairedDevice("Headset", 3, 0x240404, True)
        self.assertEqual([d.address for d in ps.order_candidates([a, b, h])], [2, 1])
        self.assertEqual([d.address for d in ps.order_candidates([a, b, h], last_address=1)], [1, 2])
        self.assertEqual([d.address for d in ps.order_candidates([h])], [3])

    def test_link_greets_and_runs_commands(self):
        injector = ps.DryRunInjector()
        server = ps.Server(injector, "123456", "Ofis-PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                           log=lambda message: None)
        headset = ps.PairedDevice("Headset", 7, 0x240404, True)
        phone = ps.PairedDevice("Redmi", 9, 0x5A020C, False)
        api = FakeBtApi([headset, phone], accept_address=9)
        link = ps.BluetoothLink(server, api, retry_seconds=0.1)
        link.start()
        try:
            self.assertTrue(wait_for(lambda: api.phone_side is not None))
            phone_sock = api.phone_side
            phone_sock.settimeout(3)
            reader = phone_sock.makefile("rb")
            greeting = reader.readline().decode().strip()
            self.assertEqual(greeting, "PCBT " + ps.b64("Ofis-PC"))
            phone_sock.sendall(b"READY\nM 3 4\nB 1 1\nK 1 6\n")
            self.assertTrue(wait_for(lambda: len(injector.snapshot()) >= 3))
            self.assertEqual(injector.snapshot()[:3], [("move", 3, 4), ("button", 1, True), ("key", 1, 6)])
            self.assertNotIn(7, api.attempts)
            reader.close()
            phone_sock.shutdown(socket.SHUT_RDWR)
            phone_sock.close()
            # the held left button must be released when the link drops
            self.assertTrue(wait_for(lambda: ("button", 1, False) in injector.snapshot()))
        finally:
            server.stop()
            link.stop()

    def test_wrong_answer_is_rejected(self):
        injector = ps.DryRunInjector()
        server = ps.Server(injector, "123456", "PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                           log=lambda message: None)
        api = FakeBtApi([ps.PairedDevice("Phone", 9, 0x5A020C, False)], accept_address=9)
        link = ps.BluetoothLink(server, api, retry_seconds=0.1)
        link.start()
        try:
            self.assertTrue(wait_for(lambda: api.phone_side is not None))
            api.phone_side.sendall(b"NOPE\nM 1 1\n")
            time.sleep(0.3)
            self.assertEqual(injector.snapshot(), [])
            api.phone_side.close()
        finally:
            server.stop()
            link.stop()


def next_line(reader, skip=(b"I ",)):
    """Next line from the program without the status lines it sends on its own."""
    while True:
        line = reader.readline()
        if not line.startswith(skip):
            return line


class LaunchNameTests(unittest.TestCase):
    def test_code_and_address_from_file_name(self):
        for name in ("PultServer-482913-192.168.1.5.exe", r"C:\\Users\\A\\Downloads\\PultServer-482913-192.168.1.5.exe",
                     "PultServer-482913-192.168.1.5 (2).exe", "/tmp/pultserver-482913-192.168.1.5.exe"):
            self.assertEqual(ps.parse_launch_name(name), ("482913", "192.168.1.5"), name)

    def test_letters_of_version_4(self):
        for name in ("PultServer-482913ABCDEFGH2345-192.168.1.5.exe", "pultserver-482913abcdefgh2345-192.168.1.5 (3).exe"):
            self.assertEqual(ps.parse_launch_name(name), ("482913ABCDEFGH2345", "192.168.1.5"), name)
        self.assertEqual(ps.parse_launch_name("PultServer-482913ABC-192.168.1.5.exe"), (None, None))

    def test_other_names(self):
        self.assertEqual(ps.parse_launch_name("PultServer.exe"), (None, None))
        self.assertEqual(ps.parse_launch_name("PultServer-12-1.2.3.4.exe"), (None, None))
        self.assertEqual(ps.parse_launch_name("PultServer-482913-999.1.1.1.exe"), ("482913", None))
        self.assertEqual(ps.parse_launch_name(""), (None, None))


class FileNameTests(unittest.TestCase):
    def test_safe_name(self):
        self.assertEqual(ps.safe_name("../../a.txt"), "_.._a.txt")
        self.assertEqual(ps.safe_name("a:b?.txt"), "a_b_.txt")
        self.assertEqual(ps.safe_name("..."), "fayl")
        self.assertEqual(ps.safe_name("nul.txt"), "_nul.txt")
        self.assertLessEqual(len(ps.safe_name("x" * 500 + ".pdf")), 120)
        self.assertTrue(ps.safe_name("x" * 500 + ".pdf").endswith(".pdf"))

    def test_programs_are_not_opened(self):
        for name in ("a.exe", "a.bat", "a.lnk", "a.html", "a.docm", "a", "a.pdf.exe", "a.js"):
            self.assertFalse(ps.can_open(name), name)
        for name in ("a.PDF", "b.mp4", "c.pptx"):
            self.assertTrue(ps.can_open(name), name)


class FakePhone(object):
    """Phone side of the link that the PC program opens."""

    def __init__(self, code="123456"):
        self.code = code
        self.listener = socket.create_server(("127.0.0.1", 0))
        self.listener.settimeout(5)
        self.port = self.listener.getsockname()[1]

    def accept(self):
        conn, _ = self.listener.accept()
        conn.settimeout(5)
        reader = conn.makefile("rb")
        conn.sendall(b"PHONE 0011223344556677\n")
        kind, proof, nonce, name = reader.readline().decode().split()
        good = kind == "PC" and proof == ps.hmac_hex(self.code, "pc:0011223344556677")
        if not good:
            conn.sendall(b"NO\n")
            return conn, reader, None
        conn.sendall(("AUTH %s\n" % ps.hmac_hex(self.code, nonce)).encode())
        return conn, reader, reader.readline().decode().strip()

    def close(self):
        self.listener.close()


class PhoneLinkTests(unittest.TestCase):
    def setUp(self):
        self.messages = []
        self.injector = ps.DryRunInjector()
        self.server = ps.Server(self.injector, "123456", "Uy-PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                                log=self.messages.append)
        self.phone = FakePhone()
        self.links = []

    def tearDown(self):
        self.server.stop()
        for link in self.links:
            link.stop()
        self.phone.close()

    def link(self, code="123456", address="127.0.0.1", find=lambda: []):
        self.seen = []
        link = ps.PhoneLink(self.server, code, address, on_connected=self.seen.append, find=find,
                            port=self.phone.port, retry_seconds=0.1)
        self.links.append(link)
        link.start()

    def test_connects_answers_ping_and_reconnects(self):
        self.link()
        conn, reader, reply = self.phone.accept()
        self.assertEqual(reply, "OK " + ps.b64("Uy-PC"))
        conn.sendall(b"M 3 4\nP\nB 1 1\n")
        self.assertEqual(next_line(reader), b"P\n")
        self.assertTrue(wait_for(lambda: len(self.injector.snapshot()) == 2))
        self.assertTrue(self.server.busy)
        self.assertEqual(self.seen, ["127.0.0.1"])
        reader.close()
        conn.close()
        self.assertTrue(wait_for(lambda: ("button", 1, False) in self.injector.snapshot()))
        conn, reader, reply = self.phone.accept()
        self.assertTrue(reply.startswith("OK"))
        reader.close()
        conn.close()

    def test_silent_phone_is_dropped(self):
        original = ps.PING_TIMEOUT_SECONDS
        ps.PING_TIMEOUT_SECONDS = 0.3
        try:
            self.link()
            conn, reader, _ = self.phone.accept()
            conn.sendall(b"B 1 1\nP\n")
            self.assertTrue(wait_for(lambda: ("button", 1, False) in self.injector.snapshot()))
            reader.close()
            conn.close()
        finally:
            ps.PING_TIMEOUT_SECONDS = original

    def test_finds_phone_when_address_is_unknown(self):
        self.link(address=None, find=lambda: [("127.0.0.1", self.phone.port)])
        conn, reader, reply = self.phone.accept()
        self.assertTrue(reply.startswith("OK"))
        reader.close()
        conn.close()

    def test_wrong_code(self):
        self.link(code="999999")
        conn, reader, reply = self.phone.accept()
        self.assertIsNone(reply)
        self.assertTrue(wait_for(lambda: any("999999" in m for m in self.messages)))
        reader.close()
        conn.close()

    def test_phone_that_does_not_know_the_code_gets_no_control(self):
        self.link()
        conn, _ = self.phone.listener.accept()
        conn.settimeout(5)
        conn.sendall(b"PHONE 0011223344556677\nAUTH 00\nM 1 1\n")
        time.sleep(0.3)
        self.assertEqual(self.injector.snapshot(), [])
        conn.close()

    def test_phone_reply(self):
        self.assertEqual(ps.parse_phone_reply(b"PULTPHONE! 47823"), 47823)
        for bad in (b"PULTPHONE!", b"PULTPHONE! x", b"PULTPHONE! 0", b"HI 5", b"\xff"):
            self.assertIsNone(ps.parse_phone_reply(bad))


class FetchTests(unittest.TestCase):
    def setUp(self):
        import http.server
        import tempfile
        self.body = bytes(range(256)) * 3000
        body = self.body

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                short = self.path.endswith("short")
                known = self.path.startswith("/d/")
                self.send_response(200 if known else 404)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body[:1000] if short else body)

            def log_message(self, *args):
                pass

        self.http = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.http.server_address[1]
        ps.threading.Thread(target=self.http.serve_forever, daemon=True).start()
        self.temp = tempfile.TemporaryDirectory()
        self.opened = []
        self.fetcher = ps.FileFetcher(log=lambda m: None, folder=self.temp.name, opener=self.opened.append)

    def tearDown(self):
        self.http.shutdown()
        self.http.server_close()
        self.temp.cleanup()

    def test_command(self):
        line = "G 8080 /d/abcdefghijklmnop 1 " + ps.b64("Dars 1.pptx")
        self.assertEqual(ps.parse_command(line), ("fetch", 8080, "/d/abcdefghijklmnop", True, "Dars 1.pptx", None))
        self.assertEqual(ps.parse_command(line + " " + "a1" * 32)[5], "a1" * 32)
        self.assertIsNone(ps.parse_command(line + " a1"))
        for bad in ("G 0 /d/abcdefghijklmnop 1 YQ==", "G 80 /etc/passwd 1 YQ==", "G 80 /d/abcdefghijklmnop 2 YQ==",
                    "G 80 /d/../../abcdefghijklmnop 1 YQ==", "G 80 /d/abcdefghijklmnop 1"):
            self.assertIsNone(ps.parse_command(bad), bad)

    def test_saves_opens_and_never_overwrites(self):
        import os
        first = self.fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijklmnop", True, "rasm.jpg")
        second = self.fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijklmnop", False, "rasm.jpg")
        self.assertEqual(os.path.basename(first), "rasm.jpg")
        self.assertEqual(os.path.basename(second), "rasm (1).jpg")
        with open(first, "rb") as handle:
            self.assertEqual(handle.read(), self.body)
        self.assertEqual(self.opened, [first])
        self.fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijklmnop", True, "x.exe")
        self.assertEqual(self.opened, [first])

    def test_broken_transfer_leaves_nothing(self):
        import os
        self.assertIsNone(self.fetcher.fetch("127.0.0.1", self.port, "/d/abcdefghijk-short", False, "a.bin"))
        self.assertIsNone(self.fetcher.fetch("127.0.0.1", self.port, "/missing", False, "a.bin"))
        self.assertEqual(os.listdir(self.temp.name), [])


class ExtraCommandTests(unittest.TestCase):
    def test_parse(self):
        run = "R " + ps.b64("https://www.youtube.com/watch?v=1&t=2")
        self.assertEqual(ps.parse_command("A 0 65535"), ("moveto", 0, 65535))
        self.assertEqual(ps.parse_command("H 26 1"), ("hold", 26, True))
        self.assertEqual(ps.parse_command("H 225 0"), ("hold", 225, False))
        self.assertEqual(ps.parse_command(run), ("run", "https://www.youtube.com/watch?v=1&t=2"))
        self.assertEqual(ps.parse_command("W shutdown 1800"), ("power", "shutdown", 1800))
        self.assertEqual(ps.parse_command("V 1280 60 1"), ("frame", 1280, 60, True))
        self.assertEqual(ps.parse_command("X " + ps.b64("salom")), ("setclip", "salom"))
        self.assertEqual(ps.parse_command("Y"), ("getclip",))
        self.assertEqual(ps.parse_command("J 1"), ("autostart", True))
        self.assertEqual(ps.parse_command("U 3 8080 /u/abcdefghijklmnop"), ("upload", 3, 8080, "/u/abcdefghijklmnop", None))
        self.assertEqual(ps.parse_command("L"), ("volume", None))
        self.assertEqual(ps.parse_command("L 45"), ("volume", 45))
        self.assertEqual(ps.parse_command("L m 1"), ("mute", True))
        self.assertEqual(ps.parse_command("Q"), ("windows",))
        self.assertEqual(ps.parse_command("Q 101 focus"), ("window", 101, "focus"))
        self.assertEqual(ps.parse_command("N 8080 /d/abcdefghijklmnop %s %s" % ("ab" * 32, "cd" * 32)),
                         ("update", 8080, "/d/abcdefghijklmnop", "ab" * 32, "cd" * 32))

    def test_bad_values(self):
        bad = ["A 65536 0", "A -1 0", "H 26 2", "H 0 1", "W format 0", "W shutdown -1", "W shutdown 999999", "V 100 50 0", "V 1280 60",
               "V 1280 100 0", "J 2", "L 101", "L -1", "L m 2", "Q 1 open", "N 8080 /d/abcdefghijklmnop ab cd", "U 1 0 /u/abcdefghijklmnop", "U 1 80 /d/abcdefghijklmnop", "R !!"]
        for target in (r"C:\Windows\x.exe", r"\\host\share\x.exe", "file:///c:/x.exe", "cmd /c dir", "../x", "", "a|b"):
            bad.append("R " + ps.b64(target))
        bad.append("X " + ps.b64("x" * 50001))
        for line in bad:
            self.assertIsNone(ps.parse_command(line), line)

    def test_every_held_key_has_a_scan_source(self):
        for usage in (0x04, 0x1A, 0x16, 0x07, 0x2C, 0x4F, 0x52, 0xE0, 0xE1, 0xE2, 0xE3):
            self.assertIsNotNone(ps.usage_to_vk(usage), usage)


class SessionTests(unittest.TestCase):
    def setUp(self):
        self.injector = ps.DryRunInjector()
        self.tools = ps.pult_pc.DryRunTools()
        self.messages = []
        self.server = ps.Server(self.injector, "123456", "Uy-PC", tcp_port=0, discovery_port=0, bind="127.0.0.1",
                                log=self.messages.append, tools=self.tools)
        self.server.start()
        self.conn = socket.create_connection(("127.0.0.1", self.server.tcp_port), timeout=5)
        self.reader = self.conn.makefile("rb")
        nonce = self.reader.readline().decode().split()[1]
        self.conn.sendall(("AUTH %s\n" % ps.hmac_hex("123456", nonce)).encode())
        self.assertTrue(self.reader.readline().startswith(b"OK "))

    def tearDown(self):
        self.reader.close()
        self.conn.close()
        self.server.stop()

    def send(self, line):
        self.conn.sendall((line + "\n").encode())

    def info(self):
        line = self.reader.readline().decode()
        self.assertTrue(line.startswith("I "), line)
        return dict(item.split("=", 1) for item in ps.unb64(line.split()[1]).split("\n"))

    def test_info_comes_first_and_follows_changes(self):
        info = self.info()
        self.assertEqual((info["v"], info["bat"], info["ac"], info["auto"]), ("4", "87", "1", "0"))
        self.assertEqual(info["mac"], "02:00:00:00:00:01")
        self.assertEqual(set(info["can"].split(",")), {"keys", "clip", "run", "power", "files", "screen", "volume", "windows"})
        self.send("J 1")
        self.assertEqual(self.info()["auto"], "1")

    def test_screen_pictures(self):
        original = ps.SAME_FRAME_WAIT_SECONDS
        ps.SAME_FRAME_WAIT_SECONDS = 0.1
        try:
            self.send("V 640 50 0")
            kind, width, height, data = next_line(self.reader).decode().split()
            self.assertEqual((kind, width, height), ("F", "16", "9"))
            self.assertEqual(ps.base64.b64decode(data), ps.pult_pc.TEST_JPEG)
            self.send("V 640 50 0")
            self.assertEqual(next_line(self.reader), b"F 0 0 =\n")
            self.send("V 640 50 1")
            self.assertTrue(next_line(self.reader).startswith(b"F 16 9 "))
            self.tools.frame = lambda width, quality: None
            self.send("V 640 50 0")
            self.assertEqual(next_line(self.reader), b"F 0 0 -\n")
        finally:
            ps.SAME_FRAME_WAIT_SECONDS = original

    def test_clipboard_run_and_power(self):
        self.send("X " + ps.b64("Salom, \u0434\u0443\u043d\u0451"))
        self.send("Y")
        self.assertEqual(ps.unb64(next_line(self.reader).decode().split()[1]), "Salom, \u0434\u0443\u043d\u0451")
        self.send("R " + ps.b64("calc"))
        self.send("W lock 0")
        self.assertTrue(wait_for(lambda: ("run", "calc") in self.tools.events and ("power", "lock", 0) in self.tools.events))

    def test_held_keys_and_buttons_are_released_when_the_link_ends(self):
        self.send("H 26 1")
        self.send("B 1 1")
        self.assertTrue(wait_for(lambda: len(self.injector.snapshot()) == 2))
        self.reader.close()
        self.conn.close()
        self.assertTrue(wait_for(lambda: ("hold", 26, False) in self.injector.snapshot()))
        self.assertTrue(wait_for(lambda: ("button", 1, False) in self.injector.snapshot()))

    def test_a_failing_tool_does_not_end_the_link(self):
        def broken():
            raise OSError("band")
        self.tools.get_clipboard = broken
        self.send("Y")
        self.assertEqual(next_line(self.reader), b"Y \n")
        self.send("P")
        self.assertEqual(next_line(self.reader), b"P\n")
        self.assertTrue(any("band" in m for m in self.messages))

    def test_file_to_the_phone(self):
        import http.server
        import os
        import tempfile
        got = {}

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_POST(self):
                got[self.path] = (self.headers["X-Pult"], self.rfile.read(int(self.headers["Content-Length"])))
                self.send_response(200)
                self.send_header("Content-Length", "0")
                self.end_headers()

            def log_message(self, *args):
                pass

        web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        ps.threading.Thread(target=web.serve_forever, daemon=True).start()
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "Dars 1 & 2.txt")
            with open(path, "wb") as handle:
                handle.write(b"x" * 100000)
            result = []
            session = self.server.current_session(need_files=True)
            worker = ps.threading.Thread(target=lambda: result.append(session.upload([path])))
            worker.start()
            number = next_line(self.reader).decode().split()[1]
            self.send("U %s %d /u/abcdefghijklmnop" % (number, web.server_address[1]))
            worker.join(10)
        web.shutdown()
        web.server_close()
        self.assertEqual(result, [1])
        self.assertEqual(got, {"/u/abcdefghijklmnop?name=Dars%201%20%26%202.txt": ("1", b"x" * 100000)})


@unittest.skipUnless(ps.sys.platform == "win32", "Windows only")
class WindowsTests(unittest.TestCase):
    """Runs on the build server: the parts that talk to Windows itself."""

    def setUp(self):
        self.tools = ps.pult_pc.WindowsTools()

    def test_screen_picture(self):
        frame = self.tools.frame(800, 60)
        self.assertIsNotNone(frame)
        width, height, data = frame
        self.assertLessEqual(width, 800)
        self.assertEqual(data[:2], b"\xff\xd8")
        self.assertEqual(data[-2:], b"\xff\xd9")
        self.assertEqual(ps.pult_pc.jpeg_size(data), (width, height))
        started = time.monotonic()
        for _ in range(20):
            self.tools.frame(1280, 60)
        print("screen picture: %.0f ms, %d bytes" % ((time.monotonic() - started) * 50, len(data)))

    def test_clipboard(self):
        self.tools.set_clipboard("Salom\n\u0434\u0443\u043d\u0451 \U0001f600")
        self.assertEqual(self.tools.get_clipboard(), "Salom\n\u0434\u0443\u043d\u0451 \U0001f600")

    def test_mac_and_battery(self):
        self.tools.battery()
        addresses = ps.local_addresses()
        if addresses:
            self.assertRegex(self.tools.mac(addresses[0]) or "", r"^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

    def test_autostart(self):
        before = self.tools.autostart_enabled()
        self.tools.set_autostart(True)
        self.assertTrue(self.tools.autostart_enabled())
        self.tools.set_autostart(before)
        self.assertEqual(self.tools.autostart_enabled(), before)

    def test_cursor_goes_to_a_point(self):
        import ctypes
        point = ps.pult_pc._POINT()
        injector = ps.WindowsInjector()
        injector.move_to(32768, 32768)
        time.sleep(0.2)
        ctypes.WinDLL("user32").GetCursorPos(ctypes.byref(point))
        width = ctypes.WinDLL("user32").GetSystemMetrics(0)
        self.assertLess(abs(point.x - width / 2), 5)


if __name__ == "__main__":
    unittest.main()
