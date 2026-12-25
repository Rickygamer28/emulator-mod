# A made-up cartridge with invented maps, in the same file format.
import struct
B=0x08000000
rom=bytearray(0x600000); rom[0xAC:0xB0]=b'BPEE'; pos=0x1000
def put(b,al=4):
    global pos
    pos=(pos+al-1)//al*al; o=pos; rom[o:o+len(b)]=b; pos+=len(b); return o
P=lambda o:struct.pack('<I',o+B if o else 0)
def lz(b): # literals plus real back references
    out=bytearray(struct.pack('<I',0x10|len(b)<<8)); i=0
    while i<len(b):
        fl=0; ch=bytearray()
        for bit in range(7,-1,-1):
            if i>=len(b): break
            n=0
            if i>=1:
                while n<18 and i+n<len(b) and b[i+n]==b[i+n-1]: n+=1
            if n>=3: fl|=1<<bit; ch+=bytes([(n-3)<<4,0]); i+=n
            else: ch.append(b[i]); i+=1
        out.append(fl); out+=ch
    return bytes(out)
c=lambda r,g,b:(r>>3)|(g>>3)<<5|(b>>3)<<10
cols=[(0,0,0),(112,200,120),(60,150,80),(200,170,110),(220,60,50),(240,240,240),(80,140,230),(170,130,90),(160,110,60),(250,220,120)]
pal=struct.pack('<16H',*[c(*x) for x in cols]+[0]*6)
tiles=b''.join(bytes([i|i<<4])*32 for i in range(10))
def tileset(sec,first):
    # metatile n: colour n, with its behaviour
    beh=[0,2,0,0,0,0,18,0,0,0, 105,101,59,0]
    colr=[1,1,2,3,4,5,6,7,8,9, 9,4,1,0]
    mt=b''.join(struct.pack('<8H',*([x]*4+[0]*4)) for x in colr)
    return put(bytes([1,sec,0,0])+P(put(lz(tiles)))+P(put(pal*16))+P(put(mt))+P(put(struct.pack('<14H',*beh)))+P(0))
T=tileset(0,0); S=tileset(1,512)
K={'.':(0,0,3),'g':(1,0,3),'T':(2,1,0),'p':(3,0,3),'R':(4,1,0),'W':(5,1,0),'~':(6,0,1),'C':(7,1,0),'h':(0,0,4),'s':(3,0,0),'D':(10,1,0),'M':(11,0,3),'f':(8,0,3),'B':(4,1,0),'L':(12,1,0)}
def enc(t): return bytes(0 if c==' ' else 0xBB+ord(c)-65 if c.isupper() else 0xD5+ord(c)-97 for c in t)+b'\xff'
def sign(t): return put(b'\x0f\x00'+P(put(enc(t)))+b'\x09\x03\x02')
def mp(rows,typ,warps=[],conns=[],signs=[]):
    g=b''.join(struct.pack('<H',K[ch][0]|K[ch][1]<<10|K[ch][2]<<12) for r in rows for ch in r)
    assert len({len(r) for r in rows})==1
    bd=put(struct.pack('<4H',2,2,2,2))
    lay=put(struct.pack('<ii',len(rows[0]),len(rows))+P(bd)+P(put(g))+P(T)+P(S))
    w=put(b''.join(struct.pack('<hhBBBB',x,y,0,i,n,gr) for x,y,i,n,gr in warps) or b'\0')
    bg=put(b''.join(struct.pack('<HHBBxx',x,y,0,0)+P(sign(t)) for x,y,t in signs) or b'\0')
    ev=put(bytes([0,len(warps),0,len(signs)])+P(0)+P(w)+P(0)+P(bg))
    co=put(struct.pack('<i',len(conns))+P(put(b''.join(struct.pack('<BxxxiBBxx',*k) for k in conns)))) if conns else 0
    return put(P(lay)+P(ev)+P(0)+P(co)+bytes(7)+bytes([typ])+bytes(4))
town=mp(["TTTTTTTTTTTTTTTT","T..............T","T..RRRRR...hhh.T","T..RRRRR...hhhCT","T..WWWWW...CsC.T","T..WWDWW....s..T","T....p..C......p","T..ggp...~~~...p","T..ggppppppppppp","T........LLLL..T","T..............T","TTTTTTTTTTTTTTTT"],1,[(5,5,0,0,1)],[(4,2,0,8)],[(8,6,'Test Town')])
route=mp(["TTTTTTTTTT","TggggggggT","..gggg...T","..........","TTTT~~~TTT","TTTT~~~TTT"],3,[],[(3,-2,0,9)])
room=mp(["WWWWWWWW","WWWWWWWW","ffffffff","fBBfffff","ffffffff","fffMffff"],8,[(3,5,0,9,0)])
lift=mp(["WWWW","ffff","fMff"],8,[(1,2,0,127,127)])
grp=[]; first=[route]*0
for g in range(34): grp.append([route if False else None])
G0=[mp(["...","...","..."],3) for _ in range(8)]+[route,town]
groups=[G0,[room,lift]]+[[mp(["ff","ff"],8)] for _ in range(32)]
import sys
starts=[]; pos=(pos+3)//4*4
if len(sys.argv)>1: pos+=0x1234
else: pos=0x486578-4*sum(map(len,groups))
for g in groups: starts.append(put(b''.join(P(h) for h in g)))
t=put(b''.join(P(s) for s in starts)); print(hex(t))
open(sys.argv[1] if len(sys.argv)>1 else 'us.gba','wb').write(rom)
