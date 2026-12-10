# eo-nokia-s40: Endless Online on a Series 40 phone

A small Java ME demake of Endless Online for Series 40 era keypad phones (MIDP 2.0, CLDC 1.1, 240×320 colour
screen, keypad). It draws EO's real start room and the town outside it from the game's own maps and sprites, at
half scale in EO's isometric view, and it can go online: it logs in to an EO server over a plain TCP socket and shows
the other players and NPCs moving and talking, with your own chat typed on the keypad.

<p align="center">
  <img src="docs/images/room.png" width="30%" alt="The start room, with Mommy's name shown">
  <img src="docs/images/town.png" width="30%" alt="The town outside the start room">
  <img src="docs/images/online.png" width="30%" alt="Online: speech balloons from a second player and an NPC">
</p>

The screenshots are frames from the emulator capture (FreeJ2ME, see below), not mock-ups.

## What it does

- EO's isometric view at half scale: a 64×32 ground tile becomes 32×16, characters are about 35 pixels tall.
  Colours are cut to RGB565, the 65,536 colours of a Series 40 screen. The town's shadows are blended over the
  ground at the original's 48/255 opacity.
- The start room (map 192) with Mommy; its open side leads to the town (map 190) with the house, fences, trees,
  the well, piglets, goats and the town's people. The house door opens when you walk into it and leads back in, and
  closes again after the original's 24 animation passes.
- Walls, objects and characters are drawn row by row in the original client's order, so you walk behind walls,
  furniture, trees and the well.
- The player is EO's own body and hair sprites. A step takes four frames, a quarter tile each, as in the original
  (0.5 s here, 0.48 s there); a player facing another way turns first, then walks; directions 2 and 3 are the
  frames of 1 and 0 mirrored, as the original draws them.
- Offline, the NPCs act as the Verity server moves them (its `NpcController`): every 200 ms step, at the pace of
  their spawn type, turning, standing or stepping at random, never onto walls, doors, NPC boundaries or you; and
  they talk with their real lines from `pub/ttd001.etf` at the server's rate (Mommy: "Press the arrowkeys to
  move, ...").
- Speech balloons as the original draws them: a white rounded box at 160/255 opacity with a dark outline and a
  small tail at the speaker, word-wrapped up to six lines (a hyphen where a word is cut), following the speaker
  while they walk, and gone after (length / 3 + 24) passes of 120 ms. Your lines, other players' lines and NPC
  lines all get one; player lines also go to the chat log.
- Names show the way the original's hover label does: the capitalised name in plain white over the character. A
  phone has no mouse pointer, so the 5 key points instead: at the nearest character, and at the next with each
  further press.
- Keys: 2/4/6/8 or the D-pad walk the way EO's arrow keys do (2 is up, which is up and to the right on screen);
  1/3/7/9 walk along the screen's diagonals; 5 points. Left soft key: menu. Right soft key (or 0): chat, typed with
  multi-tap (0 is space, 1 punctuation, * capitals); left soft key sends, right soft key deletes.
- **Online**: Menu > Play online connects to the server named in the JAD, logs in (creating the account and a
  character the first time) and enters the game. Other players and the NPCs move as the server moves them, their
  chat and the NPCs' talk show in balloons, your steps, turns and chat go to the server, doors are opened through
  the server, and walking out of the room takes you to the town as the server warps you.
- 240×320 is the main target; any other screen size works (128×160 shows a smaller part of the map).

The JAR is 330 KB (most Series 40 phones take 1 MB or more). In the game the decoded images take about 480 KB at
16 bits a pixel (the town's sprite sheet is 256×903; the title art is dropped once you start), inside the 1–2 MB
heap of a Series 40 phone of the time. That figure is worked out from the image sizes, not measured on a phone.

## Checked against the real client

The captures were compared frame by frame with screenshots of the EO Verity client (the original 0.0.28 client,
web build) taken at the same spots: the start room, a chat line, walking, the town, the house door. What was found
and changed:

| Before | Now (as the original) |
|---|---|
| Steps glided over 9 frames | four frames, a quarter tile each, 0.5 s a step |
| A new direction turned and stepped at once | a player facing another way turns first |
| NPCs wandered in a box around their spawn and kept away from the player | the server's wander: free, by spawn type, around the player |
| NPCs never talked | their own lines from `ttd001.etf`, offline and online (`NPC SET`'s talk) |
| A solid white speech box, one line cut with ".." | the original's balloon: see-through fill, outline, tail, word wrap |
| Names always drawn, outlined, over every player online | the hover label: plain white, on request (the 5 key), players and NPCs |
| The town door was a plain warp, and closed online | the door opens (its open graphic), closes after 24 passes; online through `DOOR OPEN` |
| No shadows | the shadow layer at 48/255 opacity |
| A map-name banner on entering | none (the original shows none) |

Deliberate differences at phone scale: the balloon wraps at about 140 phone pixels (the original: 150 at twice the
scale) so the text stays legible, and is kept inside the screen; the chat log lines lie over the bottom of the view
(the original has a chat panel); the 5 key instead of a mouse pointer; no HUD, inventory or minimap.

## Layout

| Path | What |
|---|---|
| `src/eo/` | the MIDlet: `Game` (the canvas, drawing, input, NPCs, the online game state), `Net` and `Wire` (the EO client), `MapData`, `Actor`, `MultiTap` |
| `res/` | the converted maps and sprites, generated by `tools/build_assets.py` (committed, so the JAR builds without the game data) |
| `tools/build_assets.py` | the converter, with the EO readers `egf.py`, `emf.py`, `enf.py` |
| `tools/build.sh` | javac (Java 1.3 class files against the CLDC 1.1 / MIDP 2.0 API) and ProGuard (shrink, preverify) |
| `emu/` | the headless capture harness around FreeJ2ME, and a `socket://` Connector for it |
| `scripts/` | the key scripts of the capture |
| `tools/capture.sh`, `tools/keyscript.py`, `tools/demo.sh`, `tools/video.py` | capture and video |

## Building

You need a JDK 8 (javac 8 still writes Java 1.3 class files), the MIDP 2.0 / CLDC 1.1 API jars
(`cldcapi11-2.0.4.jar` and `midpapi20-2.0.4.jar` from MicroEmulator, on Maven Central) and ProGuard 7.

```sh
JAVA8_HOME=/path/to/jdk8 MIDP_API=/path/to/api-jars PROGUARD=/path/to/proguard.jar sh tools/build.sh
# -> build/eo-nokia-s40.jar and build/eo-nokia-s40.jad
```

The online mode's server and login are in the JAD (and the manifest): `EO-Server` (default
`socket://127.0.0.1:47331`), `EO-Account`, `EO-Password`. Set `EO_SERVER`, `EO_ACCOUNT` and `EO_PASSWORD` when
building to change them. The client speaks the 0.0.28 protocol of the original game, as the EO Verity server does.

To regenerate `res/` from the game data, point `EO_DATA` at your own copy of the EO files (a folder with `gfx/`,
`maps/` and `pub/`) and run `python tools/build_assets.py` (Python 3 with Pillow, NumPy and pefile).

## About the emulator capture

The screenshots and the video come from [FreeJ2ME](https://github.com/hex007/freej2me), an open-source Java ME
emulator, run headless by `emu/Harness.java`: every time the MIDlet flushes its screen (one game tick, 20 a second)
the harness records the frame and the keys held, then presses the next keys of the script. The run is counted in
frames, not seconds, so the offline part is the same every time.

Stock FreeJ2ME has no network support (its `Connector` only fakes streams), so `emu/` adds a small `Connector`
that opens `socket://` connections on `java.net.Socket`; it goes in front of FreeJ2ME on the class path. The MIDlet
itself only uses the standard MIDP 2.0 `SocketConnection`.

For the online part, `tools/demo.sh` starts a local EO Verity server (127.0.0.1, a free high port) and runs two
emulated phones at once: the recorded one, and a second one with its own script (`scripts/townie.keys`) that logs
in as "townie", says hello, answers and walks out. `tools/video.py` draws the phone around the screen (our own
drawing of a generic keypad phone) and lights up each key while the script holds it.

```sh
SERVER_ROOT=/path/to/server-root FREEJ2ME_CLASSES=/path/to/freej2me/classes JAVA_HOME=/path/to/jdk8 sh tools/demo.sh
```

## Known limits

- It has only run in FreeJ2ME, not on a real phone yet. The classes are preverified for CLDC and use only MIDP 2.0
  and CLDC 1.1 APIs, but the drawing speed on a real Series 40 phone is untested.
- Characters wear EO's default look (a new character's), for the player and for every other player online.
- The JAR carries only these two maps: the town's roads to other maps are closed, and maps and data files are not
  downloaded from the server.
- No combat, items, inventory, sitting, emotes or sound. Online, only public chat.
- The login is the JAD's account; there is no login screen.
- Offline, NPCs are placed again when you re-enter a map.
