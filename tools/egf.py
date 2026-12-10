"""Minimal EO graphics (.egf) reader: a PE file whose RT_BITMAP resources are the graphics (id = graphic + 100)."""
import io
import os
import struct

import pefile
from PIL import Image

# EO data folder with gfx/, maps/ and pub/ (your own copy of the game data); override with EO_DATA.
GFX_DIR = os.path.join(os.environ.get("EO_DATA", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "eo-data")), "gfx")

_cache = {}


class Egf:
    def __init__(self, num):
        path = os.path.join(GFX_DIR, "gfx%03d.egf" % num)
        self.pe = pefile.PE(path, fast_load=True)
        self.pe.parse_data_directories(directories=[pefile.DIRECTORY_ENTRY["IMAGE_DIRECTORY_ENTRY_RESOURCE"]])
        self.res = {}
        for t in self.pe.DIRECTORY_ENTRY_RESOURCE.entries:
            if t.id != 2:  # RT_BITMAP
                continue
            for e in t.directory.entries:
                d = e.directory.entries[0].data.struct
                self.res[e.id] = (d.OffsetToData, d.Size)
        self.imgs = {}

    def ids(self):
        return sorted(self.res)

    def raw(self, rid):
        off, size = self.res[rid]
        return self.pe.get_data(off, size)

    def get(self, graphic, transparent=True):
        """Graphic number as used in maps/pub files (resource id = graphic + 100). RGBA, black = see-through."""
        rid = graphic + 100
        if rid in self.imgs:
            return self.imgs[rid]
        if rid not in self.res:
            return None
        dib = self.raw(rid)
        hsize, w, h, planes, bpp, comp, isize, xr, yr, used = struct.unpack_from("<IiiHHIIiiI", dib, 0)
        pal = 0
        if bpp <= 8:
            pal = (used or (1 << bpp)) * 4
        elif comp == 3:
            pal = 12
        hdr = b"BM" + struct.pack("<IHHI", 14 + len(dib), 0, 0, 14 + hsize + pal)
        im = Image.open(io.BytesIO(hdr + dib)).convert("RGB")
        im = im.convert("RGBA")
        if transparent:
            px = im.load()
            W, H = im.size
            for y in range(H):
                for x in range(W):
                    r, g, b, a = px[x, y]
                    if r == 0 and g == 0 and b == 0:
                        px[x, y] = (0, 0, 0, 0)
        self.imgs[rid] = im
        return im


def egf(num):
    if num not in _cache:
        _cache[num] = Egf(num)
    return _cache[num]
