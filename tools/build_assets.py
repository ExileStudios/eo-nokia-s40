"""Convert EO maps and sprites into the phone's assets (res/).

    EO_DATA=/path/to/eo-data python tools/build_assets.py

EO_DATA is a folder with the game's gfx/, maps/ and pub/ (your own copy). Output, all committed:

  res/m192.png, res/m192.bin   the start room: one sprite sheet and the map data
  res/m190.png, res/m190.bin   the town
  res/chars.png, res/chars.bin the player's body and hair frames
  res/title.png, title_s.png   the title screen art (240x320, and 128x160 for small screens)

The view is EO's own isometric projection at half scale: a 64x32 ground diamond becomes 32x16 and one tile step is
(+-16, +8) pixels. Pixels are reduced 2x2 with alpha weighting, alpha is cut to on/off (black is see-through in EO's
bitmaps, as in the game), and colours are rounded to RGB565, the 65,536 colours of a Series 40 screen.

Map file (big-endian, read by src/eo/MapData.java):
  "EOM1" u16 map, u8 width, u8 height
  u16 n, n x entry: u16 sx, u16 sy, u8 w, u8 h, s16 ox, s16 oy    (a region of the sheet and its draw offset)
  6 layers (ground, object, overlay, down wall, right wall, shadow): width*height u16, entry index + 1, 0 = none
  width*height u8 walk flags: 0 open, 1 blocked, 2 NPC boundary, 4 closed door
  u8 n warps: u8 x, u8 y, u16 map, u8 to_x, u8 to_y, u8 door
  u8 n sets: u16 graphic, 10 x u16 entry (down: stand, walk 1-4; left: stand, walk 1-4)
  u8 n npc kinds: u16 npc id, u8 set, name (u8 length + text), u8 talk rate, u8 n lines (u8 length + text)
  u8 n spawns: u8 x, u8 y, u16 npc id, u8 amount, u8 spawn type
  u8 n doors: u8 x, u8 y, u8 layer, u16 closed entry + 1, u16 open entry + 1
Ground/object/wall offsets are from the tile's ground top-left; sprite offsets are from the tile's centre (the feet).
"""
import os
import struct
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import egf  # noqa: E402
import emf  # noqa: E402
import enf  # noqa: E402

EO_DATA = os.environ.get("EO_DATA", os.path.join(HERE, "..", "eo-data"))
RES = os.path.join(HERE, "..", "res")
PREVIEW = os.path.join(HERE, "..", "preview")

# Tile specs a step cannot enter, as the 0.0.28 client's MapController (and the Verity server) read them.
def blocked_spec(spec):
    if spec in (0, 18):
        return True
    return (1 <= spec <= 16 or 20 <= spec <= 28) and spec - 1 not in (9, 11)


MAPS = [192, 190]
SHEET_W = 256


def half(im, opacity=None):
    """Alpha-weighted 2x2 reduce, alpha cut at one half, colours rounded to RGB565. With opacity, the covered
    pixels keep that partial alpha instead (the original's alpha-blended layers)."""
    a = np.asarray(im.convert("RGBA"), dtype=float) / 255.0
    h, w = a.shape[:2]
    H, W = (h + 1) // 2, (w + 1) // 2
    pad = np.zeros((H * 2, W * 2, 4))
    pad[:h, :w] = a
    al = pad[..., 3:4]
    pm = (pad[..., :3] * al).reshape(H, 2, W, 2, 3).mean(axis=(1, 3))
    al = al.reshape(H, 2, W, 2, 1).mean(axis=(1, 3))
    rgb = np.where(al > 1e-6, pm / np.maximum(al, 1e-6), 0)
    out = to565(rgb * 255, al[..., 0] >= 0.5)
    if opacity is not None:
        a = np.asarray(out).copy()
        a[..., 3] = np.where(a[..., 3] > 0, int(round(opacity * 255)), 0)
        out = Image.fromarray(a, "RGBA")
    return out


def to565(rgb, mask):
    rgb = np.asarray(rgb, dtype=float)
    r = np.clip(np.round(rgb[..., 0] / 255 * 31), 0, 31) * 255 / 31
    g = np.clip(np.round(rgb[..., 1] / 255 * 63), 0, 63) * 255 / 63
    b = np.clip(np.round(rgb[..., 2] / 255 * 31), 0, 31) * 255 / 31
    out = np.zeros(rgb.shape[:2] + (4,), dtype=np.uint8)
    out[..., 0], out[..., 1], out[..., 2] = r, g, b
    out[..., 3] = np.where(mask, 255, 0)
    # a fully black opaque pixel stays black (EO draws black outlines), see-through pixels are zeroed
    out[~mask] = 0
    return Image.fromarray(out, "RGBA")


class Sheet:
    """Entries (image, offset) packed on shelves into one PNG."""

    def __init__(self):
        self.entries = []
        self.keys = {}

    def add(self, key, im, off):
        if key in self.keys:
            return self.keys[key]
        bb = im.getbbox()
        if bb is None:
            im, bb = Image.new("RGBA", (1, 1)), (0, 0, 1, 1)
        im = im.crop(bb)
        self.entries.append([im, (off[0] + bb[0], off[1] + bb[1]), None])
        self.keys[key] = len(self.entries) - 1
        return self.keys[key]

    def pack(self):
        order = sorted(range(len(self.entries)), key=lambda i: -self.entries[i][0].height)
        x = y = shelf = 0
        for i in order:
            im = self.entries[i][0]
            assert im.width <= SHEET_W, im.size
            if x + im.width > SHEET_W:
                x, y, shelf = 0, y + shelf, 0
            self.entries[i][2] = (x, y)
            x += im.width
            shelf = max(shelf, im.height)
        sheet = Image.new("RGBA", (SHEET_W, y + shelf), (0, 0, 0, 0))
        for im, _, (sx, sy) in self.entries:
            sheet.paste(im, (sx, sy))
        return sheet

    def table(self):
        out = struct.pack(">H", len(self.entries))
        for im, (ox, oy), (sx, sy) in self.entries:
            out += struct.pack(">HHBBhh", sx, sy, im.width, im.height, ox, oy)
        return out


# ---------------------------------------------------------------- sprites

def place(rgba, anchor, box=(48, 80)):
    """Put a full-size sprite on a canvas with its feet at an even point, so the 2x reduce keeps them aligned."""
    canvas = Image.new("RGBA", box, (0, 0, 0, 0))
    fx, fy = box[0] // 2, box[1] - 4
    canvas.alpha_composite(rgba, (int(round(fx - anchor[0])), int(round(fy - anchor[1]))))
    return canvas, (-fx // 2, -fy // 2)


def body_frames():
    """Male player, skin 0, hair style 1 colour 0 (gfx008 bodies, gfx009 hair). {(base, frame): (rgba, feet)}."""
    walk = egf.egf(8).get(2)
    stand = egf.egf(8).get(1)
    hair = {0: egf.egf(9).get(2), 1: egf.egf(9).get(4)}
    hoff = {0: (-3, -8), 1: (-2, -8)}
    out = {}
    for d in (0, 1):
        for f in range(5):
            if f == 0:
                body = stand.crop((36 + 18 * d, 0, 54 + 18 * d, 58))
                bw = 18
            else:
                x0 = 208 + 104 * d + 26 * (f - 1)
                body = walk.crop((x0, 0, x0 + 26, 61))
                bw = 26
            im = Image.new("RGBA", (40, 72), (0, 0, 0, 0))
            bx, by = 7 + (26 - bw) // 2, 10
            im.alpha_composite(body, (bx, by))
            hx, hy = hoff[d]
            if f == 0:
                hx -= 4 if d == 0 else 3
            im.alpha_composite(hair[d], (bx + hx + (4 if f == 0 else 0), by + hy))
            bb = body.getbbox()
            out[(d, f)] = (im, (bx + (bb[0] + bb[2]) / 2.0, by + bb[3] - 1))
    return out


def npc_frames(graphic):
    """gfx021: 40 bitmaps per NPC graphic; stand down 1, stand left 3, walk down 5-8, walk left 9-12."""
    g = egf.egf(21)
    base = (graphic - 1) * 40
    pick = {(0, 0): 1, (1, 0): 3, (0, 1): 5, (0, 2): 6, (0, 3): 7, (0, 4): 8, (1, 1): 9, (1, 2): 10, (1, 3): 11,
            (1, 4): 12}
    ims = {k: g.get(base + n) for k, n in pick.items()}
    bottom = max(im.getbbox()[3] for im in ims.values())
    return {k: (im, (im.width / 2.0, bottom - 1)) for k, im in ims.items()}


def add_set(sheet, key, frames):
    idx = []
    for d in (0, 1):
        for f in range(5):
            im, anchor = frames[(d, f)]
            box = (max(48, (im.width + 8) // 2 * 2), max(80, (im.height + 8) // 2 * 2))
            canvas, off = place(im, anchor, box)
            idx.append(sheet.add((key, d, f), half(canvas), off))
    return idx


# ---------------------------------------------------------------- maps

def load_talk(path):
    """pub/ttd001.etf: per NPC id a talk rate (percent) and its lines (as the server's NpcValues::LoadTalk)."""
    d = open(path, "rb").read()
    assert d[:3] == b"ETF"
    out, at = {}, 3
    while len(d) - at > 3:
        npc, rate, count = emf.dec(d[at:at + 2]), emf.dec(d[at + 2:at + 3]), emf.dec(d[at + 3:at + 4])
        at += 4
        lines = []
        for _ in range(count):
            n = emf.dec(d[at:at + 1])
            lines.append(d[at + 1:at + 1 + n].decode("latin-1"))
            at += 1 + n
        out[npc] = (rate, lines)
    return out


def pstr(text):
    b = text.encode("latin-1")[:255]
    return struct.pack(">B", len(b)) + b


def build_map(mid, npcdb, talk):
    m = emf.load(os.path.join(EO_DATA, "maps", "%05d.emf" % mid))
    W, H = m.width + 1, m.height + 1
    sheet = Sheet()
    g3, g4, g5, g6, g22 = (egf.egf(n) for n in (3, 4, 5, 6, 22))

    def ground(t):
        im = g3.get(t)
        return None if im is None else sheet.add(("g", t), half(im.crop((0, 0, 64, 32))), (0, 0))

    def obj(g, tag, t):
        im = g.get(t)
        if im is None:
            return None
        # full-size draw point (+30 - w/2, +30 - h); keep the reduce grid on even full-size pixels
        fx, fy = 30 - im.width // 2, 30 - im.height
        px, py = fx % 2, fy % 2
        canvas = Image.new("RGBA", (im.width + px, im.height + py), (0, 0, 0, 0))
        canvas.alpha_composite(im, (px, py))
        return sheet.add((tag, t), half(canvas), ((fx - px) // 2, (fy - py) // 2))

    def wall(t, right):
        im = g6.get(t)
        if im is None:
            return None
        im = im.crop((0, 0, 32, im.height))
        fy = 31 - im.height
        py = fy % 2
        canvas = Image.new("RGBA", (32, im.height + py), (0, 0, 0, 0))
        canvas.alpha_composite(im, (0, py))
        return sheet.add(("w", t, right), half(canvas), (16 if right else 0, (fy - py) // 2))

    def shadow(t):
        """A shadow (gfx022), drawn by the original at (-24, -12) from the ground's corner with 48/255 opacity."""
        im = g22.get(t)
        if im is None:
            return None
        canvas = Image.new("RGBA", (im.width + 1, im.height + 1), (0, 0, 0, 0))
        canvas.alpha_composite(im, (0, 0))
        return sheet.add(("s", t), half(canvas, opacity=48 / 255.0), (-12, -6))

    grids = []
    for name in ("ground", "object", "overlay", "downwall", "rightwall", "shadow"):
        grid = np.zeros((H, W), dtype=np.uint16)
        for y in range(H):
            for x in range(W):
                t = m.layers[name].get((x, y), m.fill_tile if name == "ground" else 0)
                if t < 1:
                    continue
                if name == "ground":
                    e = ground(t)
                elif name == "object":
                    e = obj(g4, "o", t)
                elif name == "overlay":
                    e = obj(g5, "v", t)
                elif name == "shadow":
                    e = shadow(t)
                else:
                    e = wall(t, name == "rightwall")
                if e is not None:
                    grid[y, x] = e + 1
        grids.append(grid)
    walk = np.zeros((H, W), dtype=np.uint8)
    for (x, y), s in m.specs.items():
        if blocked_spec(s):
            walk[y, x] = 1
        elif s == 17:
            walk[y, x] = 2  # an NPC boundary: players pass, NPCs do not
    warps, doors = [], []
    for (x, y), w in sorted(m.warps.items(), key=lambda kv: (kv[0][1], kv[0][0])):
        if w["map"] in MAPS:
            warps.append((x, y, w["map"], w["x"], w["y"], w["door"]))
            walk[y, x] = 0
            if w["door"] > 0:
                # a warp behind a door: closed until it is opened; its wall graphic + 1 is the open door
                walk[y, x] = 4
                for li, name in ((3, "downwall"), (4, "rightwall")):
                    t = m.layers[name].get((x, y), 0)
                    if t > 0:
                        doors.append((x, y, li, grids[li][y, x], wall(t + 1, li == 4) + 1))
                        break
        else:
            walk[y, x] = 1  # roads to maps this build does not carry: closed
    # NPC sets by graphic
    kinds, sets = [], []
    for sp in m.npcs:
        if sp["id"] in [k[0] for k in kinds]:
            continue
        gr = npcdb[sp["id"]]["graphic"]
        if gr not in [s[0] for s in sets]:
            sets.append((gr, add_set(sheet, ("n", gr), npc_frames(gr))))
        kinds.append((sp["id"], [s[0] for s in sets].index(gr), npcdb[sp["id"]]["name"], talk.get(sp["id"], (0, []))))
    png = sheet.pack()
    out = b"EOM1" + struct.pack(">HBB", mid, W, H) + sheet.table()
    for g in grids:
        out += g.astype(">u2").tobytes()
    out += walk.tobytes()
    out += struct.pack(">B", len(warps)) + b"".join(struct.pack(">BBHBBB", *w) for w in warps)
    out += struct.pack(">B", len(sets))
    for gr, idx in sets:
        out += struct.pack(">H", gr) + struct.pack(">10H", *idx)
    out += struct.pack(">B", len(kinds))
    for k, si, name, (rate, lines) in kinds:
        out += struct.pack(">HB", k, si) + pstr(name) + struct.pack(">BB", rate, len(lines))
        out += b"".join(pstr(line) for line in lines)
    out += struct.pack(">B", len(m.npcs))
    out += b"".join(struct.pack(">BBHBB", sp["x"], sp["y"], sp["id"], sp["amount"], sp["spawn_type"])
                    for sp in m.npcs)
    out += struct.pack(">B", len(doors)) + b"".join(struct.pack(">BBBHH", *d) for d in doors)
    return m, png, out, sheet


def build_chars():
    sheet = Sheet()
    idx = add_set(sheet, "player", body_frames())
    png = sheet.pack()
    return png, b"EOC1" + sheet.table() + struct.pack(">10H", *idx)


def build_title():
    """EO's own menu background (gfx001 #30) cut to the phone's portrait screen."""
    bg = egf.egf(1).get(30, transparent=False).convert("RGB")
    w, h = bg.size
    # a 3:4 portrait window from the left of the 640x480 art, scaled to 240x320
    m = 16  # inside the art's wooden frame
    crop = bg.crop((m, m, m + (h - 2 * m) * 3 // 4, h - m))
    small = crop.resize((240, 320), Image.LANCZOS)
    return to565(np.asarray(small, dtype=float), np.ones((320, 240), dtype=bool)).convert("RGB")


def main():
    os.makedirs(RES, exist_ok=True)
    os.makedirs(PREVIEW, exist_ok=True)
    npcdb = enf.load(os.path.join(EO_DATA, "pub", "dtn001.enf"))
    talk = load_talk(os.path.join(EO_DATA, "pub", "ttd001.etf"))
    total_px = 0
    for mid in MAPS:
        m, png, data, sheet = build_map(mid, npcdb, talk)
        png.save(os.path.join(RES, "m%d.png" % mid), optimize=True)
        open(os.path.join(RES, "m%d.bin" % mid), "wb").write(data)
        total_px = max(total_px, png.width * png.height)
        print("map", mid, "entries", len(sheet.entries), "sheet", png.size, "bin", len(data))
    png, data = build_chars()
    png.save(os.path.join(RES, "chars.png"), optimize=True)
    open(os.path.join(RES, "chars.bin"), "wb").write(data)
    print("chars sheet", png.size)
    title = build_title()
    title.save(os.path.join(RES, "title.png"), optimize=True)
    # a 128x160 copy for small screens (MIDP draws images unscaled)
    title.resize((128, 170), Image.LANCZOS).crop((0, 0, 128, 160)).save(os.path.join(RES, "title_s.png"),
                                                                       optimize=True)
    sizes = {f: os.path.getsize(os.path.join(RES, f)) for f in sorted(os.listdir(RES))}
    print("res bytes", sizes, "total", sum(sizes.values()))


if __name__ == "__main__":
    main()
