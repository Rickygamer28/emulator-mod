"""Writes a made-up cartridge: invented maps and home-made pixel art, in the same file format as the real game."""
import struct, sys
B = 0x08000000
rom = bytearray(0x600000); rom[0xAC:0xB0] = b'BPEE'; pos = 0x1000
def put(b, al=4):
    global pos
    pos = (pos+al-1)//al*al; o = pos; rom[o:o+len(b)] = b; pos += len(b); return o
P = lambda o: struct.pack('<I', o+B if o else 0)
def lz(b):
    out = bytearray(struct.pack('<I', 0x10 | len(b) << 8)); i = 0
    while i < len(b):
        fl = 0; ch = bytearray()
        for bit in range(7, -1, -1):
            if i >= len(b): break
            n = 0
            if i >= 1:
                while n < 18 and i+n < len(b) and b[i+n] == b[i+n-1]: n += 1
            if n >= 3: fl |= 1 << bit; ch += bytes([(n-3) << 4, 0]); i += n
            else: ch.append(b[i]); i += 1
        out.append(fl); out += ch
    return bytes(out)
rgb = lambda c: (c >> 19 & 31) | (c >> 11 & 31) << 5 | (c >> 3 & 31) << 10

# ---- drawing: each function gives a palette index for a pixel, 0 is see-through
PALS = [[0, 0x78C878, 0x88D888, 0x58A860, 0x388848, 0xD8C080, 0xC8A868, 0x4888D8, 0x70A8F0, 0xA0C8F8, 0xA88058, 0x886040, 0xC8A078, 0x604028, 0xF8F0D0, 0x303030],
        [0, 0x184828, 0x286838, 0x389048, 0x58B058, 0x785030, 0x583820, 0x88D060, 0, 0, 0, 0, 0, 0, 0, 0],
        [0, 0x702828, 0xB83838, 0xE05848, 0xF08870, 0xF0E8D8, 0xD0C0A8, 0x90C8F0, 0x5898D8, 0x805030, 0x583018, 0xA09080, 0xF8F8F8, 0x404040, 0xE8C060, 0]]
def grass(x, y): return 2 if (x*7+y*3) % 11 == 0 else 3 if (x*5+y*9) % 23 == 0 else 1
def path(x, y): return 6 if (x*3+y*5) % 13 == 0 else 5
def water(x, y): return 9 if (y % 8 == 2 and 3 < x % 16 < 9) else 8 if (y % 8 == 6 and x % 16 > 9) else 7
def blade(x, y):
    d = abs((x % 8)-3.5); h = y % 8
    return 4 if d < h*.55 and (x+y) % 3 else 3 if d < h*.6 else 1
def cliff(x, y): return 13 if x % 9 == 0 and y % 7 < 5 else 10 if (x+y*2) % 9 < 5 else 12 if y % 7 == 0 else 11
def ledge(x, y): return grass(x, y) if y < 8 else 3 if y < 9 else 11 if y > 13 else 10
def floor(x, y): return 13 if y % 8 == 7 or (x+(y//8)*8) % 16 == 0 else 12
def mat(x, y): return 7 if 2 < x < 13 and 3 < y < 12 else floor(x, y)
def tree(x, y):                      # 32 x 32
    if y > 25: return 0 if not 12 <= x < 20 else 6 if x in (12, 19) else 5
    r = ((x-15.5)/15.5)**2+((y-13)/13.5)**2
    return 0 if r > 1 else 1 if r > .86 else 4 if (x-11)**2+(y-7)**2 < 24 else 2 if (x*3+y*5) % 7 < 2 or y > 19 else 3
def sign(x, y): return 10 if 3 <= x <= 12 and 3 <= y <= 9 and (x in (3, 12) or y in (3, 9)) else 14 if 3 < x < 12 and 3 < y < 9 else 9 if x in (7, 8) and 9 < y < 15 else 0
def house(x, y):                     # 80 x 80
    if y < 48:
        inset = 4 if y < 4 else 0
        if x < inset or x >= 80-inset: return 0
        return 1 if x in (inset, 79-inset) or y in (0, 47) else 4 if y % 8 == 0 else 2 if y % 8 == 7 or (x+(y//8)*4) % 8 == 0 else 3
    if x < 3 or x > 76: return 0
    if x in (3, 76) or y == 79: return 11
    if 32 <= x < 48 and y >= 64: return 10 if x in (32, 47) or y == 64 else 14 if (x, y) in ((44, 72), (44, 73)) else 9
    for wx in (10, 54):
        if wx <= x < wx+16 and 56 <= y < 70: return 13 if x in (wx, wx+15) or y in (56, 69) else 12 if x == wx+7 or y == 62 else 7 if y < 62 else 8
    return 6 if y % 8 == 7 else 5
def wall(x, y): return 11 if y > 27 else 6 if x % 8 == 0 else 5
def table(x, y):                     # 32 x 32: a round table seen from above and in front
    e = ((x-15.5)/15)**2+((y-10)/9.5)**2
    if e <= 1: return 10 if e > .84 else 14
    if y >= 10 and ((x-15.5)/15)**2+((y-14)/9.5)**2 <= 1: return 9 if y < 23 else 10
    return 10 if x in (13, 18) and 20 < y < 30 or y == 30 and 11 < x < 20 else 9 if 13 < x < 18 and 20 < y < 30 else 0
def bed(x, y):                       # 32 x 48
    if x in (0, 31) or y in (0, 47): return 10
    if y > 36: return 10 if y == 37 else 9
    if y < 5: return 9
    if y < 14: return 12 if 4 < x < 27 and y > 6 else 5
    return 10 if y == 14 else 8 if (x+y) % 9 == 0 else 7
def shelf(x, y):                     # 32 x 32: the upper part covers the wall
    if y < 6: return 0
    if x in (0, 31) or y in (6, 31): return 10
    if y < 10: return 14
    return 10 if y in (10, 20) else 9 if x < 3 or x > 28 else (3, 8, 14, 12, 4)[x//3 % 5] if (y-10) % 10 > 2 else 13
def plant(x, y):                     # 16 x 32: you can walk behind the leaves
    if y > 21: return 0 if abs(x-7.5) > 5-(y-22)/4 else 10 if y in (22, 30) else 9
    d = ((x-7.5)/7.5)**2+((y-11)/11)**2
    return 0 if d > 1 else 1 if d > .8 or (x*3+y*2) % 7 == 0 else 4 if x < 7 and y < 9 else 3
def black(x, y): return 13

gfx, meta, behav, names = [bytes(32)], [], [], {}
def tiles(fn, ox, oy, pal):          # four 8x8 tiles of one 16x16 picture
    out = []
    for q in range(4):
        px = [fn(ox+(q & 1)*8+i % 8, oy+(q >> 1)*8+i//8) for i in range(64)]
        t = bytes(px[i] | px[i+1] << 4 for i in range(0, 64, 2))
        if t not in gfx: gfx.append(t)
        out.append(gfx.index(t) | pal << 12)
    return out
def add(name, bottom, top=None, beh=0):
    names[name] = len(meta)
    meta.append(struct.pack('<8H', *bottom, *(top or [0]*4))); behav.append(beh)
G = tiles(grass, 0, 0, 0)
add('grass', G); add('tall', tiles(blade, 0, 0, 0), None, 2); add('path', tiles(path, 0, 0, 0)); add('water', tiles(water, 0, 0, 0), None, 21)
add('cliff', tiles(cliff, 0, 0, 0)); add('ledge', tiles(ledge, 0, 0, 0), None, 59); add('sign', G, tiles(sign, 0, 0, 2))
for ty in range(2):
    for tx in range(2): add(f'tree{tx}{ty}', G, tiles(tree, tx*16, ty*16, 1))
for hy in range(5):
    for hx in range(5): add(f'house{hx}{hy}', G, tiles(house, hx*16, hy*16, 2), 105 if (hx, hy) == (2, 4) else 0)
add('floor', tiles(floor, 0, 0, 0)); add('mat', tiles(mat, 0, 0, 0), None, 101); F = tiles(floor, 0, 0, 0)
for ty in range(2):
    for tx in range(2):
        add(f'table{tx}{ty}', F, tiles(table, tx*16, ty*16, 2))
        add(f'shelf{tx}{ty}', tiles(lambda x, y: wall(x, y+16), 0, 0, 2) if ty == 0 else F, tiles(shelf, tx*16, ty*16, 2))
for ty in range(3):
    for tx in range(2): add(f'bed{tx}{ty}', F, tiles(bed, tx*16, ty*16, 2))
for ty in range(2): add(f'plant{ty}', F, tiles(plant, 0, ty*16, 0))
add('wall0', tiles(wall, 0, 0, 2)); add('wall1', tiles(wall, 0, 16, 2))
def tileset(sec):
    return put(bytes([1, sec, 0, 0])+P(put(lz(b''.join(gfx))))+P(put(b''.join(struct.pack('<16H', *map(rgb, p)) for p in (PALS*6)[:16])))
               + P(put(b''.join(meta)))+P(put(struct.pack('<%dH' % len(behav), *behav)))+P(0))
T, S = tileset(0), tileset(1)

# ---- maps: letter -> (tile, blocked, elevation)
K = {'.': ('grass', 0, 3), 'g': ('tall', 0, 3), 'p': ('path', 0, 3), '~': ('water', 0, 1), 'C': ('cliff', 1, 0), 'h': ('grass', 0, 4), 's': ('path', 0, 0),
     'S': ('sign', 1, 0), 'L': ('ledge', 1, 3), 'f': ('floor', 0, 3), 'M': ('mat', 0, 3)}
SIGNS = {' ': b'\0', '\n': b'\xfe', '\f': b'\xfb', '!': b'\xab', '?': b'\xac', '.': b'\xad', "'": b'\xb4', ',': b'\xb8', '@': b'\xfd\x01', '#': b'\xfd\x02'}
def enc(t): return b''.join(SIGNS[c] if c in SIGNS else bytes([0xA1+ord(c)-48 if c.isdigit() else 0xBB+ord(c)-65 if c.isupper() else 0xD5+ord(c)-97]) for c in t)+b'\xff'
def script(t): return put(b'\x0f\x00'+P(put(enc(t)))+b'\x09\x03\x02')
H = lambda *v: struct.pack('<%dH' % len(v), *v)
def person(i, gfx, x, y, move, script, flag=0, trainer=0, sight=0):
    return struct.pack('<BBBxhhBBHHH', i, gfx, 0, x, y, 3, move, 0x11, trainer, sight)+P(script)+H(flag, 0)
def mp(rows, typ, warps=[], conns=[], signs=[], people=[], triggers=[], scripts={}):
    assert len({len(r) for r in rows}) == 1
    cells = []
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch == 'T': n, b, e = f'tree{x & 1}{y & 1}', 1, 0
            elif ch == 'W': n, b, e = f'wall{min(y, 1)}', 1, 0
            elif ch == 'H':
                x0 = x
                while x0 and r[x0-1] == 'H': x0 -= 1
                y0 = y
                while rows[y0-1][x] == 'H': y0 -= 1
                n, b, e = f'house{x-x0}{y-y0}', y > y0, 0 if y > y0 else 3  # you can walk behind the top of the roof
            elif ch in 'BNU':              # many-tile furniture: find its top left corner
                x0, y0 = x, y
                while x0 and r[x0-1] == ch: x0 -= 1
                while rows[y0-1][x] == ch: y0 -= 1
                n, b, e = {'B': 'table', 'N': 'bed', 'U': 'shelf'}[ch]+f'{x-x0}{y-y0}', 1, 0
            elif ch == 'x': n, b, e = 'floor', 1, 0      # looks empty, but you cannot walk there
            elif ch == 'l': n, b, e = 'plant0', 0, 3
            elif ch == 'P': n, b, e = 'plant1', 1, 0
            else: n, b, e = K[ch]
            cells.append(names[n] | b << 10 | e << 12)
    bd = put(struct.pack('<4H', *(names[f'tree{x}{y}'] for y in range(2) for x in range(2))))
    lay = put(struct.pack('<ii', len(rows[0]), len(rows))+P(bd)+P(put(struct.pack('<%dH' % len(cells), *cells)))+P(T)+P(S))
    w = put(b''.join(struct.pack('<hhBBBB', x, y, 0, i, n, g) for x, y, i, n, g in warps) or b'\0')
    bg = put(b''.join(struct.pack('<HHBBxx', x, y, 0, 0)+P(script(t)) for x, y, t in signs) or b'\0')
    pe = put(b''.join(people) or b'\0')
    tr = put(b''.join(struct.pack('<hhBxHHxx', x, y, 3, var, val)+P(s) for x, y, var, val, s in triggers) or b'\0')
    ms = put(b''.join(bytes([k])+P(s) for k, s in scripts.items())+b'\0', 1)
    ev = put(bytes([len(people), len(warps), len(triggers), len(signs)])+P(pe)+P(w)+P(tr)+P(bg))
    co = put(struct.pack('<i', len(conns))+P(put(b''.join(struct.pack('<BxxxiBBxx', *k) for k in conns)))) if conns else 0
    return put(P(lay)+P(ev)+P(ms)+P(co)+bytes(7)+bytes([typ])+bytes(4))

# ---- a tiny story of its own, in the game's script language
msg = lambda text, std=2: b'\x0f\0'+P(put(enc(text), 1))+bytes([9, std])
END, REL = b'\x02', b'\x6b\x02'
steps = lambda *s: put(bytes(s)+b'\xfe', 1)
talk = put(b'\x6a\x5a'+msg('Hello @!\fNice weather today.', 4)+b'\x29'+H(0x120)+REL, 1)
ask = put(b'\x6a\x5a'+msg('Do you like towns?', 5)+b'\x21'+H(0x800D, 1)+b'\x06\x01'+P(put(msg('So do I!', 4)+REL, 1))+msg('What a pity.', 4)+REL, 1)
rival = put(b'\x5c\x02'+H(1, 0)+P(put(enc('Fight me!'), 1))+P(put(enc('I lost...'), 1))+P(put(msg('You are strong, @.', 4)+b'\x16'+H(0x4050, 2)+REL, 1))+msg('We fought already.', 4)+REL, 1)
ball = put(b'\x1a'+H(0x8000, 13)+b'\x1a'+H(0x8001, 1)+b'\x09\x01'+END, 1)
nurse = put(b'\x6a\x5a'+msg('I heal your team.', 4)+b'\x25'+H(0)+b'\x28'+H(12)+msg('All done!', 4)+REL, 1)
shop = put(b'\x6a\x5a\x86'+P(put(H(4, 13, 0), 2))+REL, 1)
gift = put(b'\x6a\x5a\x79'+H(277)+b'\x05'+H(0)+bytes(9)+b'\x29'+H(0x860)+msg('Take good care of it!', 4)+REL, 1)
walk = put(b'\x69\x4f'+H(1)+P(steps(0x0A, 0x0A, 0x56, 0x0B, 0x0B))+b'\x51'+H(0)+msg('Watch out!', 4)+b'\x4f'+H(255)+P(steps(0x0A, 0x03))+b'\x51'+H(0)+b'\x16'+H(0x4060, 1)+REL, 1)
# A trip that crosses into the next map without a door, with company, as the boats do
ride = put(b'\x69\x4f'+H(7)+P(steps(*[0x18]*22))+b'\x4f'+H(255)+P(steps(*[0x18]*22))+b'\x51'+H(0)+b'\x55'+H(1)+b'\x16'+H(0x4070, 1)+msg('We are there!', 4)+REL, 1)
arrive = put(b'\x29'+H(0x86F)+b'\x2b'+H(0x121)+b'\x07\0'+P(put(b'\x65'+H(2)+b'\x07\x03', 1))+b'\xa2'+H(12, 7, 0, 1)+END, 1)
people = [person(1, 1, 7, 8, 9, talk), person(2, 1, 10, 13, 1, ask), person(3, 2, 15, 9, 8, rival, 0, 1, 3), person(4, 59, 4, 13, 0, ball, 0x3E8), person(5, 1, 12, 8, 8, gift), person(6, 1, 13, 8, 8, talk, 0x122), person(7, 95, 8, 8, 8, ride)]
town = mp(["TTTTTTTTTTTTTTTTTTTT",
           "TTTTTTTTTTTTTTTTTTTT",
           "TT.HHHHH......hhhhTT",
           "TT.HHHHH......hhhhTT",
           "TT.HHHHH......CsCCTT",
           "TT.HHHHH.......p..TT",
           "TT.HHHHH.S.....p..TT",
           "TT...p.........p..TT",
           "TT...ppppppppppppppp",
           "TT.gggg..~~~~..p....",
           "TT.gggg..~~~~.....TT",
           "TT.gggg..~~~~.....TT",
           "TT.....LLLLLLLLL..TT",
           "TT..............T.TT",
           "TTTTTTTTTTTTTTTTTTTT",
           "TTTTTTTTTTTTTTTTTTTT"], 1, [(5, 6, 0, 0, 1)], [(4, 4, 0, 8)], [(9, 6, 'Test Town')], people, [(5, 9, 0x4060, 0, walk)], {3: arrive})
route = mp(["TTTTTTTTTT", "TTTTTTTTTT", "TTggggggTT", "TTgggg..TT", "..........", "..........", "TT.~~~..TT", "TT.~~~..TT", "TTTTTTTTTT", "TTTTTTTTTT"], 3, [], [(3, -4, 0, 9)], triggers=[(1, 4, 0x4060, 0, put(b'\x69'+msg('The route begins here.', 4)+b'\x16'+H(0x4060, 1)+REL, 1))])
room = mp(["WWWWWWWWWW", "WWWUUWWWWW", "fffUUfffff", "fBBffffNNl", "fBBffffNNP", "fffffffNNx", "ffffffffff", "ffffMfffff"], 8, [(4, 7, 0, 9, 0)], people=[person(1, 1, 6, 3, 8, nurse), person(2, 2, 7, 6, 8, shop)])
lift = mp(["WWWW", "WWWW", "ffff", "fMff"], 8, [(1, 3, 0, 127, 127)])
groups = [[mp(["...", "...", "..."], 3) for _ in range(8)]+[route, town], [room, lift]]+[[mp(["ff", "ff"], 8)] for _ in range(32)]

# ---- the lists that the story needs, where the English game keeps them
assert pos < 0x1DC000
def fix(at, b): rom[at:at+len(b)] = b
name = lambda t, n: enc(t).ljust(n, b'\xff')[:n]
npc = put(b'\x6a\x5a\x67'+P(0)+b'\x66\x6d\x6c\x03', 1)
plainbox = put(b'\x67'+P(0)+b'\x66\x6d\x03', 1)
yesno = put(b'\x67'+P(0)+b'\x66\x6e\x14\x08\x03', 1)
found = put(b'\x69\x80\0'+H(0x8000)+b'\x44'+H(0x8000, 0x8001)+b'\x53'+H(0x800F)+msg('@ found one #!', 4)+b'\x6b\x03', 1)
nothing = put(b'\x03', 1)
fix(0x1DC2A0, b''.join(map(P, [found, found, npc, npc, plainbox, yesno, plainbox, nothing, nothing, plainbox, plainbox])))
fix(0x2715DE, b'\x29'+H(0x122)+b'\x8a\x01\x01\x05\x02')
fix(0x30FCD4, b''.join(name(n, 13) for n in ['', 'TESTER']))
team = put(struct.pack('<HBxHH', 0, 2, 286, 0))
fix(0x310030, bytes(40)+bytes([0, 1, 0, 0])+name('Sam', 12)+bytes(8)+bytes(4)+struct.pack('<I', 1)+bytes([1, 0, 0, 0])+P(team))
fix(0x31AEB8, bytes([1, 6, 0, 0]))
for n, text, dex in [(0, 'NONE', 0), (1, 'BULBASAUR', 1), (277, 'TREECKO', 252), (280, 'TORCHIC', 255), (283, 'MUDKIP', 258), (286, 'POOCHYENA', 261), (288, 'ZIGZAGOON', 263), (118, 'GOLDEEN', 118)]:
    fix(0x3185C8+n*11, name(text, 11))
    if n: fix(0x31DC82+(n-1)*2, H(dex))
fix(0x5B1DF8, H(277, 280, 283))
fix(0x31977C+15*13, name('CUT', 13))
fix(0x616040+50*2, H(15))
about = put(enc('A useful thing.'), 1)
for n, text, cost, pocket in [(0, 'NONE', 0, 1), (1, 'MASTER BALL', 0, 2), (4, 'POKE BALL', 200, 2), (13, 'POTION', 300, 1), (133, 'CHERI BERRY', 20, 4), (339, 'HM01', 0, 3), (259, 'MACH BIKE', 0, 5)]:
    fix(0x5839A0+n*44, name(text, 14)+H(n, cost)+bytes(2)+P(about)+bytes([0, 0, pocket, 0])+bytes(16))
fix(0x5055CD, bytes([1, 1, 1, 1, 1, 1, 1, 2, 1, 3, 4]).ljust(81, b'\1'))
fix(0x58B760, (P(put(P(put(enc('Yes'), 1))+P(0)+P(put(enc('No'), 1))+P(0)))+bytes([2, 0, 0, 0]))*114)
fix(0x59F53C, struct.pack('<bbhh', 0, 9, 5, 7)*22)
fix(0x58A670, name('CHERI', 7))
def slots(*mons): return put(b''.join(struct.pack('<BBH', *m) for m in mons))
grass = put(bytes([20, 0, 0, 0])+P(slots(*[(2, 3, 288 if i % 2 else 286) for i in range(12)])))
sea = put(bytes([4, 0, 0, 0])+P(slots(*[(5, 10, 118)]*5)))
fix(0x552D48, bytes([0, 9, 0, 0])+P(grass)+P(sea)+P(0)+P(0)+bytes([0, 8, 0, 0])+P(grass)+P(sea)+P(0)+P(0)+b'\xff\xff')
# people: seen from the front, the back and the side, standing and in two steps
def someone(view, step, shirt):
    def px(x, y):
        y -= 8
        d = abs(x-7.5)
        if y < 0 or y > 23: return 0
        if y < 11:
            if d > (3 if y in (0, 10) else 5 if y in (1, 9) else 6.5): return 0
            if d > (2 if y in (0, 10) else 4 if y in (1, 9) else 5.6) or y == 0: return 1
            if view == 0: return 3 if y < 5 else 1 if y == 7 and x in (5, 10) else 2
            if view == 1: return 3
            return 3 if y < 5 or x > 8 else 1 if y == 7 and x == 4 else 2
        if y < 18: return 0 if d > (5 if view < 2 else 3) else 1 if d > (4 if view < 2 else 2) else 2 if d > 3 and view < 2 and y > 15 else shirt
        leg = (x < 8) if view < 2 else (x > 7)
        if step and leg == (step == 1) and y > 21: return 0
        return 0 if d > 3.6 or view < 2 and d < 1 and y > 19 else 1 if d > 2.6 or y == 23 else 6
    return px
def sheet(fn, w, h): return b''.join(bytes(fn(tx*8+i % 8, ty*8+i//8) | fn(tx*8+i % 8+1, ty*8+i//8) << 4 for i in range(0, 64, 2)) for ty in range(h//8) for tx in range(w//8))
cmd = lambda f, flip=0: struct.pack('<hBB', f, 8 | flip << 6, 0)
anims = [put(cmd(f)+struct.pack('<hh', -2, 0)) for f in (0, 1, 2)]+[put(cmd(2, 1)+struct.pack('<hh', -2, 0))]+[put(cmd(3+k*2)+cmd(k)+cmd(4+k*2)+cmd(k)+struct.pack('<hh', -2, 0)) for k in range(3)]
anims.append(put(cmd(7, 1)+cmd(2, 1)+cmd(8, 1)+cmd(2, 1)+struct.pack('<hh', -2, 0)))
anims = put(b''.join(map(P, anims)))
def figure(w, h, pics, thing=0): return put(H(1, 0x1100, 0, w*h//2)+struct.pack('<hhBBxx', w, h, thing << 6, 0)+P(0)+P(0)+P(anims)+P(put(b''.join(P(put(p))+H(len(p), 0) for p in pics)))+P(0))
folk = [figure(16, 32, [sheet(someone(v, 0, s), 16, 32) for v in range(3)]+[sheet(someone(v, k, s), 16, 32) for v in range(3) for k in (1, 2)]) for s in (4, 5)]
marble = figure(16, 16, [sheet(lambda x, y: 0 if (x-7.5)**2+(y-9.5)**2 > 25 else 1 if (x-7.5)**2+(y-9.5)**2 > 17 or y == 9 else 4 if y < 9 else 7, 16, 16)], 1)
fix(0x505620, b''.join(P(marble if n in (0, 59) else folk[n % 2]) for n in range(239)))
fix(0x50BBC8, P(put(H(*map(rgb, [0, 0x202030, 0xF8D0A8, 0x885028, 0xD84040, 0x4070D0, 0x405080, 0xF8F8F8]+[0]*8))))+H(0x1100, 0)+(P(0)+H(0, 0))*35)
assert pos < 0x1DC000
moved = 'moved' in sys.argv[2:]
pos = (pos+3)//4*4
pos = pos+0x1234 if moved else 0x486578-4*sum(map(len, groups))
starts = [put(b''.join(map(P, g))) for g in groups]
table_at = put(b''.join(map(P, starts)))
assert moved or table_at == 0x486578
open(sys.argv[1] if len(sys.argv) > 1 else 'us.gba', 'wb').write(rom)
