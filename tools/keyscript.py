"""Compile a readable key script (scripts/*.keys) into the harness's frame-numbered script.

    python tools/keyscript.py scripts/demo.keys > work/demo.txt

One command per line, run one after another (20 frames = 1 second):

    wait N             do nothing for N frames
    at N               jump to frame N (it must not be in the past)
    tap KEY            press and release a key (held 3 frames), then 3 frames
    walk KEY STEPS     hold a walk key for STEPS steps (10 frames each; a turn first when facing elsewhere)
    type TEXT          multi-tap the text on the number keys (lower case, digits, space, . , ? ! ' -)
    shot NAME          screenshot to NAME.png
    caption TEXT       the video's caption from here on (tools/video.py; the harness ignores it)
    end                stop the capture
Keys: NUM0-NUM9 STAR POUND UP DOWN LEFT RIGHT FIRE SOFT1 SOFT2.
"""
import sys

STEP = 10         # frames a step takes (src/eo/Actor.java)
TURN = 3          # frames a turn holds the next step back (Game.BLOCK)
PAUSE = 16        # multi-tap commit pause (src/eo/MultiTap.java)
TAP_GAP = 4       # frames between two presses
LETTERS = [" 0", ".,?!'-1", "abc2", "def3", "ghi4", "jkl5", "mno6", "pqrs7", "tuv8", "wxyz9"]


def presses(ch):
    for digit, letters in enumerate(LETTERS):
        if ch in letters:
            return digit, letters.index(ch) + 1
    raise SystemExit("cannot type %r" % ch)


def compile_script(lines):
    out = []
    t = 0
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        cmd, _, rest = line.partition(" ")
        if cmd == "wait":
            t += int(rest)
        elif cmd == "at":
            n = int(rest)
            if n < t:
                raise SystemExit("at %d is before frame %d" % (n, t))
            t = n
        elif cmd == "tap":
            out.append((t, "tap", rest))
            t += 6
        elif cmd == "walk":
            key, steps = rest.split()
            steps = int(steps)
            # a player facing another way turns first (TURN frames), so the key is held past the last step's start
            # either way, and let go before one more could start
            out.append((t, "down", key))
            out.append((t + STEP * (steps - 1) + TURN + 3, "up", key))
            t += STEP * steps + TURN + 1
        elif cmd == "type":
            last = None
            for ch in rest.lower():
                digit, count = presses(ch)
                if digit == last:
                    t += PAUSE + 2  # same key again: let the last letter be taken first
                for _ in range(count):
                    out.append((t, "tap", "NUM%d" % digit))
                    t += TAP_GAP
                last = digit
            t += PAUSE + 2
        elif cmd == "caption":
            out.append((t, cmd, rest))
        elif cmd in ("shot", "end"):
            out.append((t, cmd, rest))
            t += 1
        else:
            raise SystemExit("unknown command: " + line)
    return out


def main():
    events = compile_script(open(sys.argv[1]).read().splitlines())
    for frame, what, arg in events:
        print(("%d %s %s" % (frame + 1, what, arg)).strip())


if __name__ == "__main__":
    main()
