"""Encode a capture as the showcase video: the phone screen at 2x nearest-neighbour inside a drawn phone whose keys
light up with the recorded key presses, and captions beside it.

    python tools/video.py work/demo work/demo.txt video/eo-nokia-s40-demo.mp4 [--size 240x320] [--still out.png]

work/demo.rgb and work/demo.keys come from tools/capture.sh; work/demo.txt is the compiled key script (its
"caption" lines are the captions). The phone is our own drawing: a generic candybar keypad phone, no maker's logo.
Needs ffmpeg on the PATH.
"""
import os
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

W, H = 1920, 1080
SCALE = 2
FPS_IN = 20
FPS_OUT = 60

AMBER = (255, 196, 84)
BODY = (46, 49, 56)
BODY_EDGE = (78, 83, 94)
KEY = (28, 30, 35)
KEY_TEXT = (226, 228, 232)
KEY_SUB = (150, 156, 166)


def font(size, bold=False):
    names = ["segoeuib.ttf", "arialbd.ttf"] if bold else ["segoeui.ttf", "arial.ttf"]
    for name in names:
        for folder in ("C:/Windows/Fonts", "/usr/share/fonts/truetype/dejavu"):
            try:
                return ImageFont.truetype(os.path.join(folder, name), size)
            except OSError:
                pass
    for name in ("DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf",):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default()


class Phone:
    """Geometry of the drawn phone. Screen at (sx, sy) inside the body; keys keyed by the harness's names."""

    def __init__(self, sw, sh, x0, y0):
        self.sw, self.sh = sw * SCALE, sh * SCALE
        bw = self.sw + 100
        self.x0, self.y0 = x0, y0
        self.screen = (x0 + 50, y0 + 44)
        top = y0 + 44 + self.sh + 18
        cx = x0 + bw // 2
        self.keys = {}
        self.keys["SOFT1"] = ("pill", (x0 + 40, top + 8, x0 + 40 + 150, top + 44), "", "")
        self.keys["SOFT2"] = ("pill", (x0 + bw - 190, top + 8, x0 + bw - 40, top + 44), "", "")
        r, cy = 52, top + 54
        self.dpad = (cx, cy, r)
        self.keys["UP"] = ("arc", (cx, cy, r, 225, 315), "", "")
        self.keys["RIGHT"] = ("arc", (cx, cy, r, 315, 45), "", "")
        self.keys["DOWN"] = ("arc", (cx, cy, r, 45, 135), "", "")
        self.keys["LEFT"] = ("arc", (cx, cy, r, 135, 225), "", "")
        self.keys["FIRE"] = ("circle", (cx, cy, 24), "", "")
        labels = [("1", ".,?!"), ("2", "abc"), ("3", "def"), ("4", "ghi"), ("5", "jkl"), ("6", "mno"),
                  ("7", "pqrs"), ("8", "tuv"), ("9", "wxyz"), ("*", "ABC"), ("0", "space"), ("#", "")]
        names = ["NUM1", "NUM2", "NUM3", "NUM4", "NUM5", "NUM6", "NUM7", "NUM8", "NUM9", "STAR", "NUM0", "POUND"]
        ky = cy + r + 14
        kw, kh, gap = (bw - 100 - 2 * 14) // 3, 38, 8
        for i, (name, (big, small)) in enumerate(zip(names, labels)):
            col, row = i % 3, i // 3
            x = x0 + 50 + col * (kw + 14)
            y = ky + row * (kh + gap)
            self.keys[name] = ("key", (x, y, x + kw, y + kh), big, small)
        self.body = (x0, y0, x0 + bw, ky + 4 * (kh + gap) + 14)
        self.f_big = font(24, True)
        self.f_small = font(15)

    def draw(self, d, lit):
        x0, y0, x1, y1 = self.body
        d.rounded_rectangle((x0 - 3, y0 - 3, x1 + 3, y1 + 3), 64, fill=BODY_EDGE)
        d.rounded_rectangle(self.body, 62, fill=BODY)
        cx = (x0 + x1) // 2
        d.rounded_rectangle((cx - 50, y0 + 16, cx + 50, y0 + 24), 4, fill=(20, 21, 24))
        sx, sy = self.screen
        d.rounded_rectangle((sx - 14, sy - 10, sx + self.sw + 14, sy + self.sh + 12), 10, fill=(12, 12, 14))
        for name, (kind, geo, big, small) in self.keys.items():
            on = name in lit
            fill = AMBER if on else KEY
            text = (30, 24, 16) if on else KEY_TEXT
            sub = (70, 50, 20) if on else KEY_SUB
            if kind == "pill":
                d.rounded_rectangle(geo, 18, fill=fill)
                mid = (geo[0] + geo[2]) // 2
                d.line((mid - 26, geo[1] + 18, mid + 26, geo[1] + 18), fill=sub, width=3)
            elif kind == "key":
                d.rounded_rectangle(geo, 16, fill=fill)
                d.text((geo[0] + 34, (geo[1] + geo[3]) // 2), big, font=self.f_big, fill=text, anchor="mm")
                d.text((geo[0] + 58, (geo[1] + geo[3]) // 2 + 1), small, font=self.f_small, fill=sub, anchor="lm")
        dcx, dcy, r = self.dpad
        d.ellipse((dcx - r - 4, dcy - r - 4, dcx + r + 4, dcy + r + 4), fill=(20, 21, 24))
        for name in ("UP", "RIGHT", "DOWN", "LEFT"):
            _, (cx2, cy2, rr, a0, a1), _, _ = self.keys[name]
            d.pieslice((cx2 - rr, cy2 - rr, cx2 + rr, cy2 + rr), a0 + 2, a1 - 2, fill=AMBER if name in lit else KEY)
        for name, (ax, ay) in (("UP", (0, -1)), ("DOWN", (0, 1)), ("LEFT", (-1, 0)), ("RIGHT", (1, 0))):
            px, py = dcx + ax * 36, dcy + ay * 36
            col = (30, 24, 16) if name in lit else KEY_SUB
            if ay:
                d.polygon([(px - 8, py - 5 * ay), (px + 8, py - 5 * ay), (px, py + 6 * ay)], fill=col)
            else:
                d.polygon([(px - 5 * ax, py - 8), (px - 5 * ax, py + 8), (px + 6 * ax, py)], fill=col)
        fire = "FIRE" in lit
        d.ellipse((dcx - 30, dcy - 30, dcx + 30, dcy + 30), fill=(20, 21, 24))
        d.ellipse((dcx - 24, dcy - 24, dcx + 24, dcy + 24), fill=AMBER if fire else (58, 62, 70))


def wrap(d, text, f, width):
    words, lines, line = text.split(), [], ""
    for w in words:
        t = (line + " " + w).strip()
        if d.textlength(t, font=f) <= width:
            line = t
        else:
            lines.append(line)
            line = w
    if line:
        lines.append(line)
    return lines


class Frame:
    def __init__(self, sw, sh, footer):
        self.phone = Phone(sw, sh, 330, 26)
        self.footer = footer
        self.cache = {}
        self.f_title = font(66, True)
        self.f_sub = font(36)
        self.f_cap = font(36, True)
        self.f_foot = font(22)

    def base(self, lit, caption):
        key = (frozenset(lit), caption)
        if key not in self.cache:
            if len(self.cache) > 64:
                self.cache.clear()
            im = Image.new("RGB", (W, H), (18, 20, 26))
            d = ImageDraw.Draw(im)
            for y in range(H):  # a soft vertical gradient
                c = int(18 + 14 * y / H)
                d.line((0, y, W, y), fill=(c, c + 2, c + 8))
            self.phone.draw(d, lit)
            tx = self.phone.body[2] + 140
            tw = W - tx - 90
            d.text((tx, 120), "Endless Online", font=self.f_title, fill=(240, 236, 226))
            d.text((tx, 200), "on a Series 40 keypad phone", font=self.f_sub, fill=(200, 192, 176))
            d.line((tx, 270, tx + 160, 270), fill=AMBER, width=4)
            y = 310
            for line in wrap(d, caption, self.f_cap, tw):
                d.text((tx, y), line, font=self.f_cap, fill=AMBER)
                y += 48
            y = H - 60 - 30 * len(wrap(d, self.footer, self.f_foot, tw))
            for line in wrap(d, self.footer, self.f_foot, tw):
                d.text((tx, y), line, font=self.f_foot, fill=(140, 146, 156))
                y += 30
            self.cache[key] = im
        return self.cache[key]

    def compose(self, screen, lit, caption):
        im = self.base(lit, caption).copy()
        im.paste(screen.resize((screen.width * SCALE, screen.height * SCALE), Image.NEAREST), self.phone.screen)
        return im


def captions(script):
    out = []
    for line in open(script):
        p = line.rstrip("\n").split(" ", 2)
        if len(p) == 3 and p[1] == "caption":
            out.append((int(p[0]), p[2]))
    return out


def main():
    args = sys.argv[1:]
    size = (240, 320)
    still = None
    if "--size" in args:
        i = args.index("--size")
        size = tuple(int(v) for v in args[i + 1].split("x"))
        del args[i:i + 2]
    if "--still" in args:
        i = args.index("--still")
        still = args[i + 1]
        del args[i:i + 2]
    prefix, script, out = args
    sw, sh = size
    fb = sw * sh * 3
    keys = open(prefix + ".keys").read().splitlines()
    caps = captions(script)
    jar = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build", "eo-nokia-s40.jar")
    kb = os.path.getsize(jar) // 1024 if os.path.exists(jar) else 0
    footer = ("Emulator capture: the Java ME build (MIDP 2.0 / CLDC 1.1, %d KB JAR) in FreeJ2ME, run headless with "
              "scripted key presses; the %dx%d screen at 2x nearest-neighbour. Online: a local EO Verity server and "
              "a second emulated phone. A fan demake made with EO's own maps and sprites." % (kb, sw, sh))
    fr = Frame(sw, sh, footer)
    n = os.path.getsize(prefix + ".rgb") // fb
    data = open(prefix + ".rgb", "rb")
    first = None
    ff = None
    if still is None:
        os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
        ff = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pixel_format", "rgb24",
                               "-video_size", "%dx%d" % (W, H), "-framerate", str(FPS_IN), "-i", "-",
                               "-vf", "fps=%d" % FPS_OUT, "-c:v", "libx264", "-preset", "medium", "-crf", "18",
                               "-tune", "animation", "-pix_fmt", "yuv420p", "-threads", "2",
                               "-movflags", "+faststart", out], stdin=subprocess.PIPE)
    written = 0
    for i in range(n):
        raw = data.read(fb)
        if first is None:
            if raw == raw[:3] * (sw * sh):
                continue  # blank frames before the first draw
            first = i
        frame_no = i + 1
        cap = ""
        for f, text in caps:
            if f <= frame_no:
                cap = text
        lit = set(keys[i].split()) if i < len(keys) else set()
        im = fr.compose(Image.frombytes("RGB", (sw, sh), raw), lit, cap)
        if still is not None:
            if written == 40:
                im.save(still)
                return
        else:
            ff.stdin.write(im.tobytes())
        written += 1
    if ff is not None:
        ff.stdin.close()
        ff.wait()
        print("video", out, "frames", written, "from frame", first, "seconds %.1f" % (written / FPS_IN))


if __name__ == "__main__":
    main()
