"""Writes an invented saved game, in the format of the real one, for the made-up cartridge."""
import struct, sys
ORDER = ["GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG", "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG"]
enc = lambda t: bytes(0xA1+ord(c)-48 if c.isdigit() else 0xBB+ord(c)-65 if c.isupper() else 0xD5+ord(c)-97 for c in t)+b'\xff'
OWNER, KEY = 0x12345678, 0xA1B2C3D4
def mon(pid, species, exp, item, nick, moves, level=None, ball=4, ivs=(1, 2, 3, 4, 5, 6), evs=(10, 20, 30, 40, 50, 60), friend=99):
    bits = sum(v << i*5 for i, v in enumerate(ivs))
    parts = {'G': struct.pack('<HHIBBH', species, item, exp, 0, friend, 0), 'A': struct.pack('<4H4B', *(moves+[0]*4)[:4], 5, 5, 5, 5),
             'E': bytes(evs)+bytes(6), 'M': struct.pack('<BBHII', 0, 1, 5 | ball << 11, bits, 0)}
    open_ = b''.join(parts[c] for c in ORDER[pid % 24])
    check = sum(struct.unpack('<24H', open_)) & 0xFFFF
    shut = b''.join(struct.pack('<I', v ^ pid ^ OWNER) for v in struct.unpack('<12I', open_))
    box = struct.pack('<II', pid, OWNER)+enc(nick).ljust(10, b'\xff')[:10]+bytes([2, 2])+enc('TESTER')+bytes([0])+struct.pack('<HH', check, 0)+shut
    assert len(box) == 80
    return box if level is None else box+struct.pack('<IBBHHHHHHH', 0, level, 255, 20, 20, 9, 9, 9, 9, 9)
two, one, store = bytearray(0xF2C), bytearray(0x3D88), bytearray(0x83D0)
two[0:8] = enc('RICKY').ljust(8, b'\xff'); two[8] = 1; two[0x0E:0x12] = struct.pack('<HBB', 12, 34, 56); two[0xAC:0xB0] = struct.pack('<I', KEY)
one[0:4] = struct.pack('<hh', 8, 9); one[4:12] = struct.pack('<BBBxhh', 0, 9, 255, 8, 9); one[0x14:0x1C] = struct.pack('<BBBxhh', 255, 255, 255, 0, 0); one[0x1C:0x24] = struct.pack('<BBBxhh', 0, 9, 255, 5, 7)
shiny = (OWNER >> 16 ^ OWNER & 0xFFFF) << 16 | 0x0003
team = [mon(0x100, 277, 1000, 133, 'Leafy', [15, 1], 11), mon(shiny, 286, 27000, 0, 'POOCHYENA', [33], 30, ball=3)]
one[0x234] = len(team); one[0x238:0x238+100*len(team)] = b''.join(team)
one[0x490:0x496] = struct.pack('<IH', 54321 ^ KEY, 77 ^ KEY & 0xFFFF)
slot = lambda i, n, k=KEY: struct.pack('<HH', i, n ^ k & 0xFFFF)
one[0x498:0x49C] = slot(13, 30, 0)
for at, n in ((0x560, 30), (0x5D8, 30), (0x650, 16), (0x690, 64), (0x790, 46)): one[at:at+n*4] = slot(0, 0)*n
one[0x560:0x564] = slot(13, 7); one[0x5D8:0x5DC] = slot(259, 1); one[0x650:0x654] = slot(4, 12); one[0x690:0x694] = slot(339, 1); one[0x790:0x794] = slot(133, 3)
for f in (0x860, 0x861, 0x867, 0x868, 0x869, 0x122): one[0x1270+f//8] |= 1 << f % 8
one[0x139C+0x50*2:0x139C+0x51*2] = struct.pack('<H', 2)
one[0x169C+8] = 1
store[4+31*80:4+32*80] = mon(0x777, 283, 8000, 0, 'MUDKIP', [33])
def write(counter, bad=False):
    parts = [bytes(two)]+[bytes(one[i*3968:(i+1)*3968]) for i in range(4)]+[bytes(store[i*3968:(i+1)*3968]) for i in range(9)]
    out = [b'']*14
    for i, p in enumerate(parts):
        s = sum(struct.unpack('<%dI' % (len(p)//4), p)) & 0xFFFFFFFF
        out[(i+counter) % 14] = p.ljust(0xFF4, b'\0')+struct.pack('<HHII', i, (s >> 16)+s+bad & 0xFFFF, 0x08012025, counter)
    return b''.join(out)
old = write(5); one[0x490:0x494] = struct.pack('<I', 43210 ^ KEY); new = write(6)
kind = sys.argv[2] if len(sys.argv) > 2 else ''
open(sys.argv[1], 'wb').write((old+write(7, True) if kind == 'half' else write(5, True)+write(6, True) if kind == 'damaged' else new+old)+bytes(0x4000))
