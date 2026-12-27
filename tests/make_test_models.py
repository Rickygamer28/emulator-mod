"""Makes invented Blockbench projects for the test cartridge's house and sign, to test pokemon/models."""
import base64, os, struct, sys, zlib

def png(w, h, colour):
    rows = b"".join(b"\0" + b"".join(bytes(colour(x, y)) for x in range(w)) for y in range(h))
    part = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")

def brick(x, y):
    if y % 8 == 7 or (x + (y // 8 % 2) * 8) % 16 == 15: return (210, 200, 190, 255)
    return (150, 60 + (y // 8 * 37 + (x + (y // 8 % 2) * 8) // 16 * 53) % 40, 60, 255)
def window(x, y):  # 24 wide, which Minecraft would not like as it is
    if x in (0, 23) or y in (0, 23) or x in (11, 12) or y in (11, 12): return (240, 240, 240, 255)
    return (90, 150 + (x + y) % 24 * 3, 230, 255)
def roof(x, y): return (60 + (y % 8) * 6, 70 + (y % 8) * 6, 140 + (y % 8) * 10, 255)

def cube(name, a, b, texture, uv=None, **more):
    faces = {}
    for side in ("north", "east", "south", "west", "up", "down"):
        w = b[2] - a[2] if side in ("east", "west") else b[0] - a[0]
        h = b[2] - a[2] if side in ("up", "down") else b[1] - a[1]
        faces[side] = {"uv": uv or [0, 0, min(64, w), min(64, h)]}
        if texture is not None: faces[side]["texture"] = texture
    return {"name": name, "type": "cube", "from": a, "to": b, "origin": [0, 0, 0], "faces": faces, "uuid": name, **more}

import json
def project(elements, outliner):
    pictures = [("brick", 64, 64, brick), ("window", 24, 24, window), ("roof", 64, 64, roof)]
    return json.dumps({"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False}, "resolution": {"width": 64, "height": 64},
        "elements": elements, "outliner": outliner, "textures": [{"name": n, "uuid": n, "id": str(i), "width": w, "height": h, "uv_width": w, "uv_height": h,
        "source": "data:image/png;base64," + base64.b64encode(png(w, h, f)).decode()} for i, (n, w, h, f) in enumerate(pictures)]})

folder = sys.argv[1]
os.makedirs(folder, exist_ok=True)
walls = [cube("walls%d%d" % (x, y), [x * 32 + 8, y * 32, 48], [x * 32 + 40 if x < 4 else x * 32 + 24, y * 32 + 32, 152], 0) for x in range(4) for y in range(2)]
windows = [cube("window%d" % i, [x, 28, 150], [x + 24, 52, 153], 1, [0, 0, 24, 24]) for i, x in enumerate((16, 100))]
slab = [cube("left", [-8, 0, 40], [92, 6, 160], 2), cube("right", [68, 0, 40], [168, 6, 160], 2, origin=[80, 0, 0], rotation=[0, 0, 0])]
top = {"name": "peak", "type": "mesh", "uuid": "peak", "origin": [80, 70, 100], "vertices": {"a": [-84, 0, 60], "b": [84, 0, 60], "c": [84, 0, -60], "d": [-84, 0, -60], "e": [0, 44, 0]},
    "faces": {k: {"vertices": list(v), "uv": {v[0]: [0, 64], v[1]: [64, 64], v[2]: [32, 0]}, "texture": 2} for k, v in (("1", "abe"), ("2", "bce"), ("3", "cde"), ("4", "dae"))}}
chimney = cube("chimney", [120, 60, 60], [136, 120, 76], None)
flag = cube("flag", [80, 110, 100], [82, 140, 102], 0, [0, 0, 2, 30])
arm = cube("arm", [82, 128, 100], [106, 140, 101], 1, [0, 0, 24, 12])
open(os.path.join(folder, "PKA2I my castle.bbmodel"), "w").write(project(walls + windows + [top, chimney, flag, arm],
    [e["uuid"] for e in walls + windows] + ["peak", "chimney", {"name": "pole", "origin": [81, 110, 101], "rotation": [0, 0, -20], "children": ["flag", {"name": "cloth", "origin": [82, 128, 100], "rotation": [0, 30, 0], "children": ["arm"]}]}]))
open(os.path.join(folder, "6ZOS9.bbmodel"), "w").write('{"elements": [')
open(os.path.join(folder, "my house.bbmodel"), "w").write("{}")
