"""picture.py shot.ppm reference.png... : same picture as any reference, whatever the exact colours?"""
import struct, sys, zlib
def png(path):
    d = open(path, 'rb').read(); i = 8; data = b''
    while i < len(d):
        n, = struct.unpack('>I', d[i:i+4]); kind, body = d[i+4:i+8], d[i+8:i+8+n]; i += 12 + n
        if kind == b'IHDR': w, h, bits, ct = struct.unpack('>IIBB', body[:10])
        elif kind == b'IDAT': data += body
    ch = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ct]; bpp = max(1, ch * bits // 8); row = (w * ch * bits + 7) // 8
    raw = zlib.decompress(data); prev = bytearray(row); out = []
    for y in range(h):
        f = raw[y * (row + 1)]; r = bytearray(raw[y * (row + 1) + 1:(y + 1) * (row + 1)])
        for x in range(row):
            a = r[x-bpp] if x >= bpp else 0; b = prev[x]; c = prev[x-bpp] if x >= bpp else 0; q = a + b - c
            pa, pb, pc = abs(q - a), abs(q - b), abs(q - c)
            r[x] = (r[x] + [0, a, b, (a + b) // 2, a if pa <= pb and pa <= pc else b if pb <= pc else c][f]) & 255
        prev = r
        if bits < 8: out += [(r[x * bits // 8] >> (8 - bits - (x * bits) % 8)) & ((1 << bits) - 1) for x in range(w)]
        else: out += [bytes(r[x * bpp:(x + 1) * bpp]) for x in range(w)]
    return out
def shape(px): m = {}; return [m.setdefault(c, len(m)) for c in px]
if __name__ == '__main__':
    d = open(sys.argv[1], 'rb').read()[-160*144*3:]; me = shape([d[i:i+3] for i in range(0, len(d), 3)])
    wrong = min(sum(a != b for a, b in zip(me, shape(png(p)))) for p in sys.argv[2:])
    print('matches' if wrong == 0 else '%d pixels differ' % wrong); sys.exit(wrong != 0)
