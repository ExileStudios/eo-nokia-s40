"""Minimal EO NPC file (.enf) reader, after eo-protocol xml/pub/protocol.xml."""
import os

from emf import Reader

PUB = os.path.join(os.environ.get("EO_DATA", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "eo-data")), "pub", "dtn001.enf")


def load(path=PUB):
    r = Reader(open(path, "rb").read())
    assert r.raw(3) == b"ENF"
    r.raw(4)
    r.short()
    r.char()
    npcs = [None]
    while r.p < len(r.d):
        n = r.char()
        name = r.raw(n).decode("latin-1")
        rec = dict(name=name, graphic=r.short(), race=r.char(), boss=r.short(), child=r.short(), type=r.short(),
                   behavior=r.short(), hp=r.three(), tp=r.short())
        r.raw(2 * 5 + 1 + 2 * 4 + 1 + 3)
        npcs.append(rec)
    return npcs


if __name__ == "__main__":
    n = load()
    for i in (7, 154, 230, 231, 259, 264, 268):
        print(i, n[i])
