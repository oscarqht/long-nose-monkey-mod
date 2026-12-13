"""Minimal, dependency-free *mono* Ogg Vorbis encoder (Python standard library only).

Why this exists: Minecraft only plays sounds positionally (distance attenuation + panning)
when the .ogg is MONO. The only local encoder (Homebrew ffmpeg 9.0.2, built without
libvorbis) ships ffmpeg's native experimental `vorbis` encoder, which refuses anything but
2 channels ("Current FFmpeg Vorbis encoder only supports 2 channels"). Stereo files would
make the monkey equally loud everywhere, so the mod encodes its own mono streams here.

The bitstream is a deliberately simple but fully spec-compliant Vorbis I stream:
  * one mode, both blocksizes = 256 (short blocks only, standard Vorbis power-sine window)
  * floor type 1 with 18 fixed X positions (envelope; also acts as the quantiser step)
  * residue type 1, 3 classifications (silent / fine / coarse+fine cascade)
  * Huffman codebooks built deterministically from a fixed Laplacian model
Output is byte-for-byte deterministic for identical PCM input.
"""

from __future__ import annotations

import math
import struct
from pathlib import Path

# ----------------------------------------------------------------------------- bit packing


class BitWriter:
    """Vorbis/Ogg style LSB-first bit packer."""

    def __init__(self) -> None:
        self.buf = bytearray()
        self.acc = 0
        self.nbits = 0

    def write(self, value: int, bits: int) -> None:
        if bits == 0:
            return
        if value < 0 or value >= (1 << bits):
            raise ValueError(f"value {value} does not fit in {bits} bits")
        self.acc |= value << self.nbits
        self.nbits += bits
        while self.nbits >= 8:
            self.buf.append(self.acc & 0xFF)
            self.acc >>= 8
            self.nbits -= 8

    def write_bytes(self, data: bytes) -> None:
        for b in data:
            self.write(b, 8)

    def getvalue(self) -> bytes:
        out = bytearray(self.buf)
        if self.nbits:
            out.append(self.acc & 0xFF)
        return bytes(out)


def ilog(v: int) -> int:
    n = 0
    while v > 0:
        n += 1
        v >>= 1
    return n


def float32_pack(val: float) -> int:
    """Vorbis codebook float format (21-bit mantissa, 10-bit exponent, sign)."""
    if val == 0:
        return 0
    sign = 0
    if val < 0:
        sign = 0x80000000
        val = -val
    exp = int(math.floor(math.log2(val) + 0.001))
    mant = int(round(math.ldexp(val, 20 - exp)))
    if mant >= (1 << 21):
        mant >>= 1
        exp += 1
    return sign | ((exp + 768) << 21) | mant


# ----------------------------------------------------------------------------- codebooks


def huffman_lengths(weights: list[float]) -> list[int]:
    """Deterministic Huffman code lengths (complete prefix code)."""
    nodes = [(w, i, [i]) for i, w in enumerate(weights)]
    lengths = [0] * len(weights)
    counter = len(weights)
    while len(nodes) > 1:
        nodes.sort(key=lambda n: (n[0], n[1]))
        a, b = nodes[0], nodes[1]
        for s in a[2] + b[2]:
            lengths[s] += 1
        nodes = nodes[2:] + [(a[0] + b[0], counter, a[2] + b[2])]
        counter += 1
    return lengths


def make_codewords(lengths: list[int]) -> list[int]:
    """Vorbis codeword assignment (port of libvorbis _make_words), MSB-first codewords."""
    marker = [0] * 33
    codes = []
    for length in lengths:
        entry = marker[length]
        if length < 32 and (entry >> length):
            raise ValueError("overspecified Huffman lengths")
        codes.append(entry)
        for j in range(length, 0, -1):
            if marker[j] & 1:
                if j == 1:
                    marker[1] += 1
                else:
                    marker[j] = marker[j - 1] << 1
                break
            marker[j] += 1
        for j in range(length + 1, 33):
            if (marker[j] >> 1) == entry:
                entry = marker[j]
                marker[j] = marker[j - 1] << 1
            else:
                break
    return codes


class Codebook:
    def __init__(self, lengths: list[int], lookup: tuple[float, float, int] | None = None):
        self.lengths = lengths
        self.codes = make_codewords(lengths)
        self.lookup = lookup  # (minimum, delta, value_bits) for lookup type 1, dims=1

    def write_setup(self, w: BitWriter) -> None:
        w.write(0x564342, 24)
        w.write(1, 16)  # dimensions
        w.write(len(self.lengths), 24)
        w.write(0, 1)  # ordered
        w.write(0, 1)  # sparse
        for length in self.lengths:
            w.write(length - 1, 5)
        if self.lookup is None:
            w.write(0, 4)
        else:
            minimum, delta, value_bits = self.lookup
            w.write(1, 4)
            w.write(float32_pack(minimum), 32)
            w.write(float32_pack(delta), 32)
            w.write(value_bits - 1, 4)
            w.write(0, 1)  # sequence_p
            for i in range(len(self.lengths)):  # lookup1_values(entries, 1) == entries
                w.write(i, value_bits)

    def write_entry(self, w: BitWriter, entry: int) -> None:
        length, code = self.lengths[entry], self.codes[entry]
        for bit in range(length - 1, -1, -1):  # codewords are read MSB first, one bit at a time
            w.write((code >> bit) & 1, 1)


FINE_MAX = 15                      # fine residue book covers -15..15
COARSE_STEP = 2 * FINE_MAX + 1     # coarse book step (31)
COARSE_MAX = 15                    # coarse book covers -15..15 steps
Q_LIMIT = COARSE_STEP * COARSE_MAX + FINE_MAX


def laplace_weights(n_half: int, decay: float) -> list[float]:
    return [decay ** abs(v) * 1000.0 + 1e-3 for v in range(-n_half, n_half + 1)]


BOOK_CLASS = Codebook([1, 2, 2])
BOOK_FLOOR = Codebook([7] * 128)
BOOK_FINE = Codebook(huffman_lengths(laplace_weights(FINE_MAX, 0.62)), (-FINE_MAX, 1.0, 5))
BOOK_COARSE = Codebook(huffman_lengths(laplace_weights(COARSE_MAX, 0.35)), (-COARSE_STEP * COARSE_MAX, COARSE_STEP, 5))
BOOKS = [BOOK_CLASS, BOOK_FLOOR, BOOK_FINE, BOOK_COARSE]

# ----------------------------------------------------------------------------- stream layout

BLOCK = 256
HALF = BLOCK // 2
MULTIPLIER = 2
FLOOR_RANGE = 128                 # range for multiplier 2
RANGE_BITS = 7                    # X[1] = 2**7 = 128 = HALF
FLOOR_X = [0, 128, 2, 4, 6, 8, 11, 14, 18, 22, 27, 33, 40, 48, 58, 70, 86, 106]
RES_PARTITION = 16
N_PARTITIONS = HALF // RES_PARTITION

# floor1 inverse dB table: geometric, 1.0649863e-07 .. 1.0 (step factor 1.0649863)
INV_DB = [1.0649863e-07 * (1.0649863 ** i) for i in range(256)]


def write_setup_header(w: BitWriter) -> None:
    w.write(5, 8)
    w.write_bytes(b"vorbis")
    w.write(len(BOOKS) - 1, 8)
    for book in BOOKS:
        book.write_setup(w)
    w.write(0, 6)   # time domain transforms: 1 ...
    w.write(0, 16)  # ... of type 0
    # floors: one floor type 1
    w.write(0, 6)
    w.write(1, 16)
    partitions = len(FLOOR_X) - 2
    w.write(partitions, 5)
    for _ in range(partitions):
        w.write(0, 4)          # every partition uses class 0
    w.write(0, 3)              # class 0 dimensions - 1 (=1)
    w.write(0, 2)              # class 0 subclasses (0 -> no masterbook)
    w.write(1 + 1, 8)          # subclass book (+1): BOOK_FLOOR is book 1
    w.write(MULTIPLIER - 1, 2)
    w.write(RANGE_BITS, 4)
    for x in FLOOR_X[2:]:
        w.write(x, RANGE_BITS)
    # residues: one residue type 1
    w.write(0, 6)
    w.write(1, 16)
    w.write(0, 24)                     # begin
    w.write(HALF, 24)                  # end
    w.write(RES_PARTITION - 1, 24)     # partition size - 1
    w.write(3 - 1, 6)                  # 3 classifications
    w.write(0, 8)                      # classbook = book 0
    cascades = [0b00, 0b10, 0b11]      # class0 silent, class1 fine (pass 1), class2 coarse (pass 0) + fine
    for c in cascades:
        w.write(c & 7, 3)
        w.write(0, 1)
    for c in cascades:
        for p in range(8):
            if c & (1 << p):
                w.write(3 if p == 0 else 2, 8)
    # mappings: one mapping type 0, one submap, no coupling
    w.write(0, 6)
    w.write(0, 16)
    w.write(0, 1)
    w.write(0, 1)
    w.write(0, 2)
    w.write(0, 8)   # time config (unused)
    w.write(0, 8)   # floor 0
    w.write(0, 8)   # residue 0
    # modes: one short-block mode
    w.write(0, 6)
    w.write(0, 1)
    w.write(0, 16)
    w.write(0, 16)
    w.write(0, 8)
    w.write(1, 1)   # framing


def ident_header(rate: int) -> bytes:
    exp = ilog(BLOCK - 1)
    return (b"\x01vorbis" + struct.pack("<IBIiii", 0, 1, rate, 0, 64000, 0)
            + bytes([exp | (exp << 4), 1]))


def comment_header() -> bytes:
    vendor = b"longnosemonkey stdlib mono vorbis encoder"
    return b"\x03vorbis" + struct.pack("<I", len(vendor)) + vendor + struct.pack("<I", 0) + b"\x01"


# ----------------------------------------------------------------------------- floor 1


def render_point(x0, y0, x1, y1, x):
    dy = y1 - y0
    adx = x1 - x0
    off = abs(dy) * (x - x0) // adx
    return y0 - off if dy < 0 else y0 + off


def render_line(x0, y0, x1, y1, out):
    dy = y1 - y0
    adx = x1 - x0
    ady = abs(dy)
    base = int(dy / adx)  # truncates toward zero, like C
    sy = base - 1 if dy < 0 else base + 1
    ady -= abs(base) * adx
    y, err = y0, 0
    if x0 < len(out):
        out[x0] = y
    for x in range(x0 + 1, min(x1, len(out))):
        err += ady
        if err >= adx:
            err -= adx
            y += sy
        else:
            y += base
        out[x] = y


def _neighbors(i):
    lo = hi = None
    for j in range(i):
        if FLOOR_X[j] < FLOOR_X[i] and (lo is None or FLOOR_X[j] > FLOOR_X[lo]):
            lo = j
        if FLOOR_X[j] > FLOOR_X[i] and (hi is None or FLOOR_X[j] < FLOOR_X[hi]):
            hi = j
    return lo, hi


NEIGHBORS = [None, None] + [_neighbors(i) for i in range(2, len(FLOOR_X))]


def floor_encode(target_y: list[int]) -> tuple[list[int], list[int]]:
    """Return (coded values, decoder-identical floor curve indices for bins 0..HALF-1)."""
    final = list(target_y)
    coded = [final[0], final[1]]
    used = [True, True] + [False] * (len(FLOOR_X) - 2)
    for i in range(2, len(FLOOR_X)):
        lo, hi = NEIGHBORS[i]
        pred = render_point(FLOOR_X[lo], final[lo], FLOOR_X[hi], final[hi], FLOOR_X[i])
        hiroom, loroom = FLOOR_RANGE - pred, pred
        room = hiroom * 2 if hiroom < loroom else loroom * 2
        y = final[i]
        if y == pred:
            val = 0
        else:
            d = y - pred
            val = 2 * d if d > 0 else -2 * d - 1
            if val >= room:
                val = (y - pred + loroom) if hiroom > loroom else (pred - y + hiroom - 1)
        if val:
            used[lo] = used[hi] = used[i] = True
        else:
            final[i] = pred
        coded.append(val)
    # synthesize exactly like the decoder does
    order = sorted(range(len(FLOOR_X)), key=lambda k: FLOOR_X[k])
    curve = [0] * HALF
    lx, ly, hx, hy = 0, final[0] * MULTIPLIER, 0, 0
    for k in order[1:]:
        if used[k]:
            hy, hx = final[k] * MULTIPLIER, FLOOR_X[k]
            render_line(lx, ly, hx, hy, curve)
            lx, ly = hx, hy
    if hx < HALF:
        render_line(hx, hy, HALF, hy, curve)
    return coded, curve


# ----------------------------------------------------------------------------- transform

WINDOW = [math.sin(math.pi / 2 * math.sin((i + 0.5) / BLOCK * math.pi) ** 2) for i in range(BLOCK)]
COS = [[math.cos(2 * math.pi / BLOCK * (i + 0.5 + BLOCK / 4) * (k + 0.5)) for i in range(BLOCK)] for k in range(HALF)]


def mdct(frame: list[float]) -> list[float]:
    xw = [frame[i] * WINDOW[i] for i in range(BLOCK)]
    return [sum(c * v for c, v in zip(row, xw)) for row in COS]


# The decoder's inverse MDCT is unnormalised; dividing by this makes decoded PCM match the
# input amplitude (calibrated against ffmpeg's and JOrbis' decoders, see encoder self-test).
GAIN = HALF / 2


def y_for(value: float) -> int:
    """Largest floor Y whose amplitude does not exceed `value` (multiplier 2)."""
    if value <= INV_DB[0]:
        return 0
    idx = int(math.floor(math.log(value / INV_DB[0]) / math.log(1.0649863)))
    return max(0, min(FLOOR_RANGE - 1, idx // MULTIPLIER))


def encode_block(w: BitWriter, coeffs: list[float], quality: float) -> None:
    w.write(0, 1)  # audio packet
    # 0 mode bits (single mode)
    mags = [abs(c) / GAIN for c in coeffs]
    peak = max(mags) if mags else 0.0
    if peak < 2e-5:
        w.write(0, 1)  # floor unused -> silent block
        return
    # envelope at each floor X: local max over the neighbourhood, divided by `quality` (step size)
    target = []
    for x in FLOOR_X:
        lo, hi = max(0, x - 3), min(HALF, x + 4)
        env = max(mags[lo:hi])
        step = max(env / quality, peak / 3000.0, 1.5e-5)
        target.append(y_for(step))
    coded, curve = floor_encode(target)
    w.write(1, 1)
    w.write(coded[0], ilog(FLOOR_RANGE - 1))
    w.write(coded[1], ilog(FLOOR_RANGE - 1))
    for v in coded[2:]:
        BOOK_FLOOR.write_entry(w, v)
    # residue: quantise against the exact decoder floor
    q = []
    for k in range(HALF):
        step = INV_DB[curve[k]]
        v = int(round(coeffs[k] / GAIN / step))
        q.append(max(-Q_LIMIT, min(Q_LIMIT, v)))
    classes, coarse, fine = [], [], []
    for p in range(N_PARTITIONS):
        part = q[p * RES_PARTITION:(p + 1) * RES_PARTITION]
        m = max(abs(v) for v in part)
        cls = 0 if m == 0 else (1 if m <= FINE_MAX else 2)
        classes.append(cls)
        if cls == 2:
            a = [max(-COARSE_MAX, min(COARSE_MAX, int(round(v / COARSE_STEP)))) for v in part]
            coarse.append(a)
            fine.append([v - COARSE_STEP * ai for v, ai in zip(part, a)])
        else:
            coarse.append(None)
            fine.append(part)
    # pass 0: classword + coarse vectors, partition by partition
    for p in range(N_PARTITIONS):
        BOOK_CLASS.write_entry(w, classes[p])
        if classes[p] == 2:
            for a in coarse[p]:
                BOOK_COARSE.write_entry(w, a + COARSE_MAX)
    # pass 1: fine vectors
    for p in range(N_PARTITIONS):
        if classes[p] >= 1:
            for b in fine[p]:
                BOOK_FINE.write_entry(w, max(-FINE_MAX, min(FINE_MAX, b)) + FINE_MAX)


# ----------------------------------------------------------------------------- ogg


def _crc_table():
    table = []
    for i in range(256):
        r = i << 24
        for _ in range(8):
            r = ((r << 1) ^ 0x04C11DB7) if r & 0x80000000 else (r << 1)
        table.append(r & 0xFFFFFFFF)
    return table


CRC = _crc_table()


def ogg_crc(data: bytes) -> int:
    c = 0
    for b in data:
        c = ((c << 8) & 0xFFFFFFFF) ^ CRC[((c >> 24) & 0xFF) ^ b]
    return c


def ogg_page(packets: list[bytes], granule: int, serial: int, seq: int, flags: int) -> bytes:
    lacing = bytearray()
    body = bytearray()
    for pkt in packets:
        n = len(pkt)
        while n >= 255:
            lacing.append(255)
            n -= 255
        lacing.append(n)
        body += pkt
    header = (b"OggS" + bytes([0, flags]) + struct.pack("<qIII", granule, serial, seq, 0)
              + bytes([len(lacing)]) + bytes(lacing))
    page = bytearray(header + body)
    struct.pack_into("<I", page, 22, ogg_crc(bytes(page)))
    return bytes(page)


def encode(samples: list[float], rate: int, quality: float = 12.0, serial: int = 0x4C4E4D) -> bytes:
    """Encode mono float samples in [-1, 1] to an Ogg Vorbis byte string."""
    setup = BitWriter()
    write_setup_header(setup)
    out = bytearray()
    out += ogg_page([ident_header(rate)], 0, serial, 0, 0x02)
    out += ogg_page([comment_header(), setup.getvalue()], 0, serial, 1, 0x00)

    total = len(samples)
    # block j covers input [(j-1)*HALF, (j+1)*HALF); decoder output then starts at sample 0
    n_blocks = (total + HALF - 1) // HALF + 1
    padded = [0.0] * HALF + list(samples) + [0.0] * (BLOCK + HALF)
    packets, granules = [], []
    for j in range(n_blocks):
        frame = padded[j * HALF:j * HALF + BLOCK]
        w = BitWriter()
        encode_block(w, mdct(frame), quality)
        packets.append(w.getvalue())
        granules.append(min(total, j * HALF))
    seq = 2
    i = 0
    while i < len(packets):
        page, size = [], 0
        while i < len(packets) and len(page) < 40 and size + len(packets[i]) < 4000:
            page.append(packets[i])
            size += len(packets[i])
            i += 1
        last = i >= len(packets)
        granule = total if last else granules[i - 1]
        out += ogg_page(page, granule, serial, seq, 0x04 if last else 0x00)
        seq += 1
    return bytes(out)


def write_ogg(path: Path, samples: list[float], rate: int, quality: float = 12.0) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(encode(samples, rate, quality))
