# -*- coding: utf-8 -*-
"""Shifrlangan aloqa: telefon bilan kompyuter orasidagi yozuvlar, ekran rasmi va fayllarni begona ko'rmaydi.

Kalit har ulanishda yangidan kelishiladi (X25519), ma'lumot AES-256-GCM bilan yopiladi. AES Windows'ning o'zidagi
bcrypt.dll dan (boshqa tizimda OpenSSL'dan) olinadi, qo'shimcha kutubxona kerak emas.

Yopiq bo'lak: 4 bayt uzunlik, keyin shifrlangan matn va 16 baytlik imzo. Ochilgan bo'lakning birinchi bayti turi:
  0 - protokol qatori (UTF-8), 1 - ekran rasmi (2 bayt eni, 2 bayt bo'yi, JPEG).
"""
import ctypes as _ct
import ctypes.util
import hashlib
import hmac
import secrets
import struct
import sys

TAG = 16
LINE, PICTURE = 0, 1
MAX_BOX = 16 * 1024 * 1024
FILE_CHUNK = 256 * 1024
_P = 2 ** 255 - 19


class Broken(ValueError):
    """The data was changed on the way, or the other side has another key."""


# ---------------------------------------------------------------------------------------------
# X25519 (RFC 7748)
# ---------------------------------------------------------------------------------------------

def _ladder(k, u):
    x1, x2, z2, x3, z3, swap = u, 1, 0, u, 1, 0
    for t in range(254, -1, -1):
        bit = (k >> t) & 1
        if swap ^ bit:
            x2, x3, z2, z3 = x3, x2, z3, z2
        swap = bit
        a, b = (x2 + z2) % _P, (x2 - z2) % _P
        aa, bb = a * a % _P, b * b % _P
        e = (aa - bb) % _P
        da, cb = (x3 - z3) * a % _P, (x3 + z3) * b % _P
        x3, z3 = (da + cb) ** 2 % _P, x1 * (da - cb) ** 2 % _P
        x2, z2 = aa * bb % _P, e * (aa + 121665 * e) % _P
    if swap:
        x2, z2 = x3, z3
    return x2 * pow(z2, _P - 2, _P) % _P


def x25519(private, public):
    k = bytearray(private)
    k[0] &= 248
    k[31] = (k[31] & 127) | 64
    u = int.from_bytes(public, "little") & ((1 << 255) - 1)
    return _ladder(int.from_bytes(k, "little"), u % _P).to_bytes(32, "little")


def new_pair():
    private = secrets.token_bytes(32)
    return private, x25519(private, (9).to_bytes(32, "little"))


def _expand(key, label, size):
    out, block, number = b"", b"", 1
    while len(out) < size:
        block = hmac.new(key, block + label + bytes([number]), hashlib.sha256).digest()
        out += block
        number += 1
    return out[:size]


class Keys(object):
    """What both sides compute from their key pairs; [pc] tells which of the two this side is."""

    def __init__(self, private, pc_public, phone_public, pc):
        shared = x25519(private, phone_public if pc else pc_public)
        if not any(shared):
            raise Broken("bo'sh kalit")
        root = hmac.new(hashlib.sha256(b"PULT4" + pc_public + phone_public).digest(), shared, hashlib.sha256).digest()
        material = _expand(root, b"pult-4 keys", 72)
        phone, computer = (material[:32], material[64:68]), (material[32:64], material[68:72])
        self.incoming, self.outgoing = (phone, computer) if pc else (computer, phone)
        self._binding = _expand(root, b"pult-4 auth", 32).hex()

    def proof(self, secret, role):
        """Shows that this side knows [secret], without telling it; the proof is useless in any other connection."""
        return hmac.new(secret.encode("utf-8"), (role + self._binding).encode("ascii"), hashlib.sha256).hexdigest()

    def proves(self, secret, role, text):
        return hmac.compare_digest(self.proof(secret, role), text)


class Box(object):
    """One direction of the link: every piece gets the next number, so pieces can not be repeated or left out."""

    def __init__(self, key, prefix):
        self._gcm = Gcm(key)
        self._prefix = prefix
        self._count = 0

    def _nonce(self):
        nonce = self._prefix + struct.pack(">Q", self._count)
        self._count += 1
        return nonce

    def close(self, data):
        closed = self._gcm.seal(self._nonce(), data)
        return struct.pack(">I", len(closed)) + closed

    def open(self, closed):
        return self._gcm.open(self._nonce(), closed)


def read_box(read, limit=MAX_BOX):
    """Reads one closed piece with read(n); returns b"" at the end of the stream."""
    head = _exactly(read, 4)
    if not head:
        return b""
    size = struct.unpack(">I", head)[0]
    if not TAG <= size <= limit:
        raise Broken("bo'lak uzunligi noto'g'ri")
    data = _exactly(read, size)
    if len(data) != size:
        raise Broken("bo'lak chala keldi")
    return data


def _exactly(read, size):
    data = bytearray()
    while len(data) < size:
        part = read(size - len(data))
        if not part:
            if data:
                raise Broken("bo'lak chala keldi")
            return b""
        data.extend(part)
    return bytes(data)


def file_box(key_hex):
    """Files travel over HTTP; each has a key of its own that came over the closed link."""
    key = bytes.fromhex(key_hex)
    if len(key) != 32:
        raise Broken("fayl kaliti noto'g'ri")
    return Box(key, b"file")


def sealed_size(size):
    """Length of a file of [size] bytes after closing: an empty last piece marks the end."""
    chunks = (size + FILE_CHUNK - 1) // FILE_CHUNK + 1
    return size + chunks * (4 + TAG)


class SealedFile(object):
    """Reads a file as closed pieces (body of an HTTP request)."""

    def __init__(self, handle, box):
        self._handle, self._box, self._rest, self._ended = handle, box, b"", False

    def read(self, size=-1):
        out = bytearray()
        while size < 0 or len(out) < size:
            if not self._rest:
                if self._ended:
                    break
                chunk = self._handle.read(FILE_CHUNK)
                self._ended = not chunk
                self._rest = self._box.close(chunk)
            take = len(self._rest) if size < 0 else min(len(self._rest), size - len(out))
            out += self._rest[:take]
            self._rest = self._rest[take:]
        return bytes(out)


# ---------------------------------------------------------------------------------------------
# AES-256-GCM of the system
# ---------------------------------------------------------------------------------------------

class _CngGcm(object):
    """Windows: Cryptography API Next Generation."""

    class _Info(_ct.Structure):
        _fields_ = [("cbSize", _ct.c_uint32), ("dwInfoVersion", _ct.c_uint32), ("pbNonce", _ct.c_void_p),
                    ("cbNonce", _ct.c_uint32), ("pbAuthData", _ct.c_void_p), ("cbAuthData", _ct.c_uint32),
                    ("pbTag", _ct.c_void_p), ("cbTag", _ct.c_uint32), ("pbMacContext", _ct.c_void_p),
                    ("cbMacContext", _ct.c_uint32), ("cbAAD", _ct.c_uint32), ("cbData", _ct.c_uint64),
                    ("dwFlags", _ct.c_uint32)]

    _library = None
    _algorithm = None

    @classmethod
    def _load(cls):
        if cls._library is None:
            P, U = _ct.c_void_p, _ct.c_uint32
            library = _ct.WinDLL("bcrypt")
            library.BCryptOpenAlgorithmProvider.argtypes = [_ct.POINTER(P), _ct.c_wchar_p, _ct.c_wchar_p, U]
            library.BCryptSetProperty.argtypes = [P, _ct.c_wchar_p, P, U, U]
            library.BCryptGenerateSymmetricKey.argtypes = [P, _ct.POINTER(P), P, U, P, U, U]
            library.BCryptDestroyKey.argtypes = [P]
            for function in (library.BCryptEncrypt, library.BCryptDecrypt):
                function.argtypes = [P, P, U, P, P, U, P, U, _ct.POINTER(U), U]
            for function in (library.BCryptOpenAlgorithmProvider, library.BCryptSetProperty,
                             library.BCryptGenerateSymmetricKey, library.BCryptEncrypt, library.BCryptDecrypt):
                function.restype = U
            algorithm = P()
            mode = _ct.create_unicode_buffer("ChainingModeGCM")
            if library.BCryptOpenAlgorithmProvider(_ct.byref(algorithm), "AES", None, 0) != 0 or \
                    library.BCryptSetProperty(algorithm, "ChainingMode", mode, _ct.sizeof(mode), 0) != 0:
                raise OSError("AES topilmadi")
            cls._library, cls._algorithm = library, algorithm
        return cls._library

    def __init__(self, key):
        self._api = self._load()
        self._key = _ct.c_void_p()
        data = _ct.create_string_buffer(key, len(key))
        if self._api.BCryptGenerateSymmetricKey(self._algorithm, _ct.byref(self._key), None, 0, data, len(key), 0) != 0:
            raise OSError("AES kaliti tayyorlanmadi")

    def _run(self, function, nonce, data, tag):
        nonce_buffer = _ct.create_string_buffer(nonce, len(nonce))
        info = self._Info()
        info.cbSize, info.dwInfoVersion = _ct.sizeof(info), 1
        info.pbNonce, info.cbNonce = _ct.cast(nonce_buffer, _ct.c_void_p), len(nonce)
        info.pbTag, info.cbTag = _ct.cast(tag, _ct.c_void_p), TAG
        out = _ct.create_string_buffer(max(1, len(data)))
        done = _ct.c_uint32()
        source = _ct.create_string_buffer(data, max(1, len(data)))
        status = function(self._key, source, len(data), _ct.byref(info), None, 0, out, len(data), _ct.byref(done), 0)
        return status, out.raw[:done.value]

    def seal(self, nonce, data):
        tag = _ct.create_string_buffer(TAG)
        status, out = self._run(self._api.BCryptEncrypt, nonce, data, tag)
        if status != 0:
            raise OSError("shifrlashda xato %08x" % status)
        return out + tag.raw

    def open(self, nonce, closed):
        if len(closed) < TAG:
            raise Broken("bo'lak juda qisqa")
        tag = _ct.create_string_buffer(closed[-TAG:], TAG)
        status, out = self._run(self._api.BCryptDecrypt, nonce, closed[:-TAG], tag)
        if status != 0:
            raise Broken("imzo mos emas")
        return out

    def __del__(self):
        if getattr(self, "_key", None):
            self._api.BCryptDestroyKey(self._key)


class _OpenSslGcm(object):
    """Other systems: libcrypto (used for tests and the test mode)."""

    _library = None

    @classmethod
    def _load(cls):
        if cls._library is None:
            library = _ct.CDLL(ctypes.util.find_library("crypto") or "libcrypto.so.3")
            P, I = _ct.c_void_p, _ct.c_int
            library.EVP_CIPHER_CTX_new.restype = P
            library.EVP_CIPHER_CTX_free.argtypes = [P]
            library.EVP_aes_256_gcm.restype = P
            library.EVP_CipherInit_ex.argtypes = [P, P, P, _ct.c_char_p, _ct.c_char_p, I]
            library.EVP_CipherUpdate.argtypes = [P, P, _ct.POINTER(I), _ct.c_char_p, I]
            library.EVP_CipherFinal_ex.argtypes = [P, P, _ct.POINTER(I)]
            library.EVP_CIPHER_CTX_ctrl.argtypes = [P, I, I, P]
            cls._library = library
        return cls._library

    def __init__(self, key):
        self._api = self._load()
        self._key = key

    def _run(self, nonce, data, encrypt, tag=None):
        api = self._api
        context = api.EVP_CIPHER_CTX_new()
        try:
            if api.EVP_CipherInit_ex(context, api.EVP_aes_256_gcm(), None, self._key, nonce, encrypt) != 1:
                raise OSError("AES ishga tushmadi")
            out = _ct.create_string_buffer(len(data) + 16)
            size = _ct.c_int()
            api.EVP_CipherUpdate(context, out, _ct.byref(size), data, len(data))
            total = size.value
            if tag is not None:
                api.EVP_CIPHER_CTX_ctrl(context, 0x11, TAG, _ct.create_string_buffer(tag, TAG))
            if api.EVP_CipherFinal_ex(context, _ct.byref(out, total), _ct.byref(size)) != 1:
                raise Broken("imzo mos emas")
            result = out.raw[:total + size.value]
            if encrypt:
                made = _ct.create_string_buffer(TAG)
                api.EVP_CIPHER_CTX_ctrl(context, 0x10, TAG, made)
                result += made.raw
            return result
        finally:
            api.EVP_CIPHER_CTX_free(context)

    def seal(self, nonce, data):
        return self._run(nonce, data, 1)

    def open(self, nonce, closed):
        if len(closed) < TAG:
            raise Broken("bo'lak juda qisqa")
        return self._run(nonce, closed[:-TAG], 0, closed[-TAG:])


Gcm = _CngGcm if sys.platform == "win32" else _OpenSslGcm
