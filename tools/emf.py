"""Minimal EO map (.emf) reader, after eo-protocol xml/map/protocol.xml."""
import struct

LAYERS = ["ground", "object", "overlay", "downwall", "rightwall", "roof", "top", "shadow", "overlay2"]


def dec(bs):
    data = list(bs) + [254] * (4 - len(bs))
    v = []
    for b in data:
        if b == 254:
            b = 1
        elif b == 0:
            b = 128
        v.append(b - 1)
    return v[0] + v[1] * 253 + v[2] * 253 * 253 + v[3] * 253 ** 3


class Reader:
    def __init__(self, data):
        self.d = data
        self.p = 0

    def raw(self, n):
        r = self.d[self.p:self.p + n]
        self.p += n
        return r

    def char(self):
        return dec(self.raw(1))

    def short(self):
        return dec(self.raw(2))

    def three(self):
        return dec(self.raw(3))


class Emf:
    pass


def load(path):
    r = Reader(open(path, "rb").read())
    assert r.raw(3) == b"EMF"
    m = Emf()
    m.rid = r.raw(4)
    m.name_raw = r.raw(24)
    m.type = r.char()
    m.timed_effect = r.char()
    m.music_id = r.char()
    m.music_control = r.char()
    m.ambient = r.short()
    m.width = r.char()
    m.height = r.char()
    m.fill_tile = r.short()
    m.map_available = r.char()
    m.can_scroll = r.char()
    m.relog_x = r.char()
    m.relog_y = r.char()
    r.char()
    m.npcs = []
    for _ in range(r.char()):
        x, y = r.char(), r.char()
        m.npcs.append(dict(x=x, y=y, id=r.short(), spawn_type=r.char(), spawn_time=r.short(), amount=r.char()))
    m.door_keys = []
    for _ in range(r.char()):
        x, y = r.char(), r.char()
        m.door_keys.append(dict(x=x, y=y, key=r.short()))
    m.items = []
    for _ in range(r.char()):
        x, y = r.char(), r.char()
        m.items.append(dict(x=x, y=y, key=r.short(), slot=r.char(), item=r.short(), time=r.short(), amount=r.three()))
    m.specs = {}
    for _ in range(r.char()):
        y = r.char()
        for _ in range(r.char()):
            x = r.char()
            m.specs[(x, y)] = r.char()
    m.warps = {}
    for _ in range(r.char()):
        y = r.char()
        for _ in range(r.char()):
            x = r.char()
            m.warps[(x, y)] = dict(map=r.short(), x=r.char(), y=r.char(), level=r.char(), door=r.short())
    m.layers = {}
    for name in LAYERS:
        g = {}
        for _ in range(r.char()):
            y = r.char()
            for _ in range(r.char()):
                x = r.char()
                g[(x, y)] = r.short()
        m.layers[name] = g
    return m


if __name__ == "__main__":
    import sys
    m = load(sys.argv[1])
    print("size", m.width + 1, "x", m.height + 1, "fill", m.fill_tile, "relog", m.relog_x, m.relog_y)
    print("npcs", m.npcs)
    print("warps", m.warps)
    print("specs", sorted(m.specs.items()))
    for k, v in m.layers.items():
        print(k, len(v), sorted(set(v.values()))[:40])
