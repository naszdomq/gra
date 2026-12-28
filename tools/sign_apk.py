#!/usr/bin/env python3
"""Podpisuje APK schematami v2 i v3 bez Android SDK. Klucz prywatny NIGDY nie trafia do repozytorium.

  sign_apk.py --key K.pem --cert C.pem wejscie.apk wyjscie.apk
  sign_apk.py --verify [--cert C.pem] plik.apk

Wpisy ZIP zostają bajt w bajt takie same (także ewentualne pliki v1 w META-INF: przy minSdk 30
system czyta v2/v3 i je pomija). Wymieniany jest tylko blok podpisu przed katalogiem ZIP.
"""
import argparse, hashlib, os, struct, sys
from cryptography import x509
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

MAGIC = b'APK Sig Block 42'
V2, V3, PAD = 0x7109871a, 0xf05368c0, 0x42726577
STRIPPING, RSA_SHA256 = 0xbeeff00d, 0x0103
MIB, PAGE, MAX_SDK = 1 << 20, 4096, 0x7fffffff


class Bad(Exception):
    pass


def need(cond, msg):
    if not cond:
        raise Bad(msg)


# ---------- ZIP ----------
def zip_layout(d):
    """(początek katalogu, początek EOCD)"""
    for p in range(len(d) - 22, max(-1, len(d) - 22 - 65536), -1):
        if d[p:p + 4] == b'PK\5\6' and p + 22 + struct.unpack_from('<H', d, p + 20)[0] == len(d):
            break
    else:
        raise Bad('brak końca katalogu ZIP (EOCD)')
    size, cd = struct.unpack_from('<II', d, p + 12)
    need(0xffffffff not in (size, cd) and d[max(0, p - 20):p][:4] != b'PK\6\7', 'ZIP64 nie jest obsługiwany')
    need(cd + size == p, 'katalog ZIP nie kończy się przy EOCD')
    return cd, p


def find_block(d, cd):
    """Początek bloku podpisu albo None."""
    if cd < 32 or d[cd - 16:cd] != MAGIC:
        return None
    size, = struct.unpack_from('<Q', d, cd - 24)
    start = cd - size - 8
    need(size >= 24 and start >= 0 and struct.unpack_from('<Q', d, start)[0] == size, 'uszkodzony blok podpisu')
    return start


def check_alignment(d):
    cd, p = zip_layout(d)
    count, n = 0, struct.unpack_from('<H', d, p + 10)[0]
    for _ in range(n):
        need(d[cd:cd + 4] == b'PK\1\2', 'uszkodzony katalog ZIP')
        method = struct.unpack_from('<H', d, cd + 10)[0]
        nl, xl, cl = struct.unpack_from('<HHH', d, cd + 28)
        off, = struct.unpack_from('<I', d, cd + 42)
        name = d[cd + 46:cd + 46 + nl].decode('utf-8', 'replace')
        need(d[off:off + 4] == b'PK\3\4', f'zły nagłówek: {name}')
        data = off + 30 + sum(struct.unpack_from('<HH', d, off + 26))
        if method == 0:
            step = PAGE if name.startswith('lib/') and name.endswith('.so') else 4
            need(data % step == 0, f'{name}: przesunięcie {data} niewyrównane do {step}')
            count += 1
        need(name != 'resources.arsc' or method == 0, 'resources.arsc jest skompresowany')
        cd += 46 + nl + xl + cl
    need(cd == p, 'zła liczba wpisów w katalogu ZIP')
    return count


# ---------- podpisywanie ----------
def lp(b):
    return struct.pack('<I', len(b)) + b


def content_digest(sections):
    parts = []
    for s in sections:
        view = memoryview(s)
        for i in range(0, len(view), MIB):
            c = view[i:i + MIB]
            h = hashlib.sha256(b'\xa5' + struct.pack('<I', len(c)))
            h.update(c)
            parts.append(h.digest())
    return hashlib.sha256(b'\x5a' + struct.pack('<I', len(parts)) + b''.join(parts)).digest()


def sign(src, key, cert, min_sdk):
    cd, eocd_at = zip_layout(src)
    old = find_block(src, cd)
    body = src[:cd if old is None else old]
    body += bytes(-len(body) % PAGE)
    central, eocd = src[cd:eocd_at], bytearray(src[eocd_at:])
    # skrót liczy się tak, jakby katalog zaczynał się tam, gdzie blok podpisu
    struct.pack_into('<I', eocd, 16, len(body))
    digest = content_digest([body, central, eocd])

    digests = lp(lp(struct.pack('<I', RSA_SHA256) + lp(digest)))
    certs = lp(lp(cert.public_bytes(serialization.Encoding.DER)))
    spki = lp(cert.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo))

    def sigs(data):
        return lp(lp(struct.pack('<I', RSA_SHA256) + lp(key.sign(data, padding.PKCS1v15(), hashes.SHA256()))))

    # atrybut v2 "istnieje też v3": nie da się po cichu wyciąć nowszego podpisu
    sd2 = digests + certs + lp(lp(struct.pack('<II', STRIPPING, 3)))
    v2 = lp(lp(lp(sd2) + sigs(sd2) + spki))
    sdk = struct.pack('<II', min_sdk, MAX_SDK)
    sd3 = digests + certs + sdk + lp(b'')
    v3 = lp(lp(lp(sd3) + sdk + sigs(sd3) + spki))

    pairs = b''.join(struct.pack('<QI', len(v) + 4, i) + v for i, v in ((V2, v2), (V3, v3)))
    fill = -(len(pairs) + 32) % PAGE
    if fill:
        if fill < 12:
            fill += PAGE
        pairs += struct.pack('<QI', fill - 8, PAD) + bytes(fill - 12)
    size = struct.pack('<Q', len(pairs) + 24)
    block = size + pairs + size + MAGIC
    struct.pack_into('<I', eocd, 16, len(body) + len(block))
    return body + block + central + bytes(eocd)


# ---------- sprawdzanie (osobna ścieżka, czyta tylko gotowy plik) ----------
class Reader:
    def __init__(self, b):
        self.b, self.i = b, 0

    def take(self, n):
        need(self.i + n <= len(self.b), 'ucięte dane w bloku podpisu')
        self.i += n
        return self.b[self.i - n:self.i]

    def u32(self):
        return int.from_bytes(self.take(4), 'little')

    def field(self):
        return self.take(self.u32())

    def items(self):
        r = Reader(self.field())
        out = []
        while r.i < len(r.b):
            out.append(r.field())
        return out


def verify(d, expected=None):
    cd, eocd_at = zip_layout(d)
    start = find_block(d, cd)
    need(start is not None, 'brak bloku podpisu APK')
    r, found = Reader(d[start + 8:cd - 24]), {}
    while r.i < len(r.b):
        n = int.from_bytes(r.take(8), 'little')
        need(n >= 4, 'zła długość pary')
        pair = r.take(n)
        ident = int.from_bytes(pair[:4], 'little')
        need(ident not in found, 'powtórzony wpis w bloku podpisu')
        found[ident] = pair[4:]

    # treść liczona z pliku na nowo: 3 sekcje po 1 MiB, EOCD z przesunięciem na blok podpisu
    tail = d[eocd_at:eocd_at + 16] + start.to_bytes(4, 'little') + d[eocd_at + 20:]
    leaves, count = b'', 0
    for a, b, buf in ((0, start, d), (cd, eocd_at, d), (0, len(tail), tail)):
        while a < b:
            e = min(a + MIB, b)
            leaves += hashlib.sha256(b'\xa5' + (e - a).to_bytes(4, 'little') + buf[a:e]).digest()
            a, count = e, count + 1
    actual = hashlib.sha256(b'\x5a' + count.to_bytes(4, 'little') + leaves).digest()

    result, stripped = {}, None
    for scheme, ident in ((2, V2), (3, V3)):
        if ident not in found:
            continue
        outer = Reader(found[ident])
        signers = outer.items()
        need(len(signers) == 1 and outer.i == len(outer.b), f'v{scheme}: oczekiwano jednego podpisującego')
        s = Reader(signers[0])
        signed = s.field()
        sdk = (s.u32(), s.u32()) if scheme == 3 else None
        sigs = s.items()
        spki = s.field()
        pub = serialization.load_der_public_key(spki)
        need(isinstance(pub, rsa.RSAPublicKey), 'obsługiwany jest tylko RSA')
        algs = {}
        for x in sigs:
            q = Reader(x)
            a = q.u32()
            algs[a] = q.field()
        need(list(algs) == [RSA_SHA256], f'v{scheme}: nieobsługiwane algorytmy {list(map(hex, algs))}')
        try:
            pub.verify(algs[RSA_SHA256], signed, padding.PKCS1v15(), hashes.SHA256())
        except InvalidSignature:
            raise Bad(f'v{scheme}: podpis nieprawidłowy') from None
        sd = Reader(signed)
        digests = {}
        for x in sd.items():
            q = Reader(x)
            a = q.u32()
            digests[a] = q.field()
        need(list(digests) == list(algs), f'v{scheme}: algorytmy skrótów i podpisów się różnią')
        need(digests[RSA_SHA256] == actual, f'v{scheme}: treść APK zmieniona po podpisaniu')
        certs = sd.items()
        need(certs, f'v{scheme}: brak certyfikatu')
        cert = x509.load_der_x509_certificate(certs[0])
        need(cert.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo) == spki,
             f'v{scheme}: klucz nie pasuje do certyfikatu')
        if scheme == 3:
            need((sd.u32(), sd.u32()) == sdk and sdk[0] <= sdk[1], 'v3: niezgodny zakres SDK')
        for x in sd.items():
            q = Reader(x)
            if q.u32() == STRIPPING and scheme == 2:
                stripped = q.u32()
        result[scheme] = (cert.fingerprint(hashes.SHA256()).hex(), sdk)
    need(result, 'brak podpisu v2 i v3')
    need(stripped != 3 or 3 in result, 'podpis v3 został usunięty')
    prints = {f for f, _ in result.values()}
    need(len(prints) == 1, 'v2 i v3 mają różne certyfikaty')
    need(expected is None or prints == {expected}, 'APK podpisany innym kluczem niż oczekiwany')
    return result, check_alignment(d)


def main():
    p = argparse.ArgumentParser(description='Podpis APK v2+v3')
    p.add_argument('--verify', action='store_true')
    p.add_argument('--key')
    p.add_argument('--cert')
    p.add_argument('--min-sdk', type=int, default=30)
    p.add_argument('files', nargs='+', metavar='apk')
    a = p.parse_args()
    if len(a.files) != (1 if a.verify else 2) or not (a.verify or (a.key and a.cert)):
        p.error('podaj --key, --cert, wejście i wyjście albo --verify i jeden plik')
    cert = x509.load_pem_x509_certificate(open(a.cert, 'rb').read()) if a.cert else None
    expected = cert.fingerprint(hashes.SHA256()).hex() if cert else None
    data = open(a.files[0], 'rb').read()
    if not a.verify:
        key = serialization.load_pem_private_key(open(a.key, 'rb').read(), None)
        need(isinstance(key, rsa.RSAPrivateKey), 'klucz musi być RSA')
        need(key.public_key() == cert.public_key(), 'klucz i certyfikat nie są parą')
        check_alignment(data)
        data = sign(data, key, cert, a.min_sdk)
    result, n = verify(data, expected)
    if not a.verify:
        need(set(result) == {2, 3}, 'wynik nie ma obu podpisów')
        tmp = a.files[1] + '.tmp'
        with open(tmp, 'wb') as f:
            f.write(data)
        os.replace(tmp, a.files[1])
    for s, (fp, sdk) in result.items():
        print(f'v{s}: OK, cert SHA-256 {fp}' + (f', SDK {sdk[0]}..{sdk[1]}' if sdk else ''))
    print(f'wyrównanie: OK ({n} nieskompresowanych wpisów)')


if __name__ == '__main__':
    try:
        main()
    except Bad as e:
        sys.exit(f'BŁĄD: {e}')
