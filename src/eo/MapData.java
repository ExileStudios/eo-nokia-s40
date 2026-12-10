package eo;

import java.io.DataInputStream;
import java.io.IOException;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.game.Sprite;

/**
 * A converted map (tools/build_assets.py): one sprite sheet, the region table, the tile layers, walls, warps and
 * the NPC sprite sets. Also used for the player's sheet (chars.bin), which has only regions and one set.
 */
public final class MapData {
    public static final int GROUND = 0;
    public static final int OBJECT = 1;
    public static final int OVERLAY = 2;
    public static final int DOWNWALL = 3;
    public static final int RIGHTWALL = 4;
    public static final int SHADOW = 5;

    public int id;
    public int width;
    public int height;
    public Image sheet;
    // region table
    public int[] sx;
    public int[] sy;
    public int[] sw;
    public int[] sh;
    public int[] ox;
    public int[] oy;
    public short[][] layers;
    public byte[] walk;
    // warps
    public int[] warpX;
    public int[] warpY;
    public int[] warpMap;
    public int[] warpToX;
    public int[] warpToY;
    // sprite sets: [set][frame], frame = base * 5 + f (base 0 down, 1 left; f 0 stand, 1-4 walk)
    public int[] setGraphic;
    public int[][] setFrames;
    public int[] kindNpc;
    public int[] kindSet;
    public String[] kindName;
    public int[] kindTalkRate;
    public String[][] kindTalk;
    public int[] spawnType;
    public int[] doorX;
    public int[] doorY;
    public int[] doorLayer;
    public short[] doorClosed;
    public short[] doorOpen;
    public int[] doorTicks; // ticks until an open door closes again, 0 = closed
    public int[] spawnX;
    public int[] spawnY;
    public int[] spawnNpc;
    public int[] spawnAmount;

    public static MapData loadMap(int id) throws IOException {
        MapData m = new MapData();
        DataInputStream in = new DataInputStream(MapData.class.getResourceAsStream("/m" + id + ".bin"));
        try {
            in.readInt(); // EOM1
            m.id = in.readUnsignedShort();
            m.width = in.readUnsignedByte();
            m.height = in.readUnsignedByte();
            m.readTable(in);
            int n = m.width * m.height;
            m.layers = new short[6][];
            for (int l = 0; l < 6; l++) {
                short[] g = new short[n];
                for (int i = 0; i < n; i++) {
                    g[i] = in.readShort();
                }
                m.layers[l] = g;
            }
            m.walk = new byte[n];
            in.readFully(m.walk);
            int w = in.readUnsignedByte();
            m.warpX = new int[w];
            m.warpY = new int[w];
            m.warpMap = new int[w];
            m.warpToX = new int[w];
            m.warpToY = new int[w];
            for (int i = 0; i < w; i++) {
                m.warpX[i] = in.readUnsignedByte();
                m.warpY[i] = in.readUnsignedByte();
                m.warpMap[i] = in.readUnsignedShort();
                m.warpToX[i] = in.readUnsignedByte();
                m.warpToY[i] = in.readUnsignedByte();
                in.readUnsignedByte(); // door
            }
            int s = in.readUnsignedByte();
            m.setGraphic = new int[s];
            m.setFrames = new int[s][10];
            for (int i = 0; i < s; i++) {
                m.setGraphic[i] = in.readUnsignedShort();
                for (int f = 0; f < 10; f++) {
                    m.setFrames[i][f] = in.readUnsignedShort();
                }
            }
            int k = in.readUnsignedByte();
            m.kindNpc = new int[k];
            m.kindSet = new int[k];
            m.kindName = new String[k];
            m.kindTalkRate = new int[k];
            m.kindTalk = new String[k][];
            for (int i = 0; i < k; i++) {
                m.kindNpc[i] = in.readUnsignedShort();
                m.kindSet[i] = in.readUnsignedByte();
                m.kindName[i] = readString(in);
                m.kindTalkRate[i] = in.readUnsignedByte();
                m.kindTalk[i] = new String[in.readUnsignedByte()];
                for (int j = 0; j < m.kindTalk[i].length; j++) {
                    m.kindTalk[i][j] = readString(in);
                }
            }
            int sp = in.readUnsignedByte();
            m.spawnX = new int[sp];
            m.spawnY = new int[sp];
            m.spawnNpc = new int[sp];
            m.spawnAmount = new int[sp];
            m.spawnType = new int[sp];
            for (int i = 0; i < sp; i++) {
                m.spawnX[i] = in.readUnsignedByte();
                m.spawnY[i] = in.readUnsignedByte();
                m.spawnNpc[i] = in.readUnsignedShort();
                m.spawnAmount[i] = in.readUnsignedByte();
                m.spawnType[i] = in.readUnsignedByte();
            }
            int d = in.readUnsignedByte();
            m.doorX = new int[d];
            m.doorY = new int[d];
            m.doorLayer = new int[d];
            m.doorClosed = new short[d];
            m.doorOpen = new short[d];
            m.doorTicks = new int[d];
            for (int i = 0; i < d; i++) {
                m.doorX[i] = in.readUnsignedByte();
                m.doorY[i] = in.readUnsignedByte();
                m.doorLayer[i] = in.readUnsignedByte();
                m.doorClosed[i] = in.readShort();
                m.doorOpen[i] = in.readShort();
            }
        } finally {
            in.close();
        }
        m.sheet = Image.createImage("/m" + id + ".png");
        return m;
    }

    public static MapData loadChars() throws IOException {
        MapData m = new MapData();
        DataInputStream in = new DataInputStream(MapData.class.getResourceAsStream("/chars.bin"));
        try {
            in.readInt(); // EOC1
            m.readTable(in);
            m.setFrames = new int[1][10];
            for (int f = 0; f < 10; f++) {
                m.setFrames[0][f] = in.readUnsignedShort();
            }
        } finally {
            in.close();
        }
        m.sheet = Image.createImage("/chars.png");
        return m;
    }

    private static String readString(DataInputStream in) throws IOException {
        byte[] b = new byte[in.readUnsignedByte()];
        in.readFully(b);
        return Wire.str(b);
    }

    private void readTable(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        sx = new int[n];
        sy = new int[n];
        sw = new int[n];
        sh = new int[n];
        ox = new int[n];
        oy = new int[n];
        for (int i = 0; i < n; i++) {
            sx[i] = in.readUnsignedShort();
            sy[i] = in.readUnsignedShort();
            sw[i] = in.readUnsignedByte();
            sh[i] = in.readUnsignedByte();
            ox[i] = in.readShort();
            oy[i] = in.readShort();
        }
    }

    /** Region e at (x, y) plus its offset; mirrored about x when flip is set. */
    public void draw(Graphics g, int e, int x, int y, boolean flip) {
        if (flip) {
            int left = x - ox[e] - sw[e];
            g.drawRegion(sheet, sx[e], sy[e], sw[e], sh[e], Sprite.TRANS_MIRROR, left, y + oy[e],
                    Graphics.TOP | Graphics.LEFT);
        } else {
            g.drawRegion(sheet, sx[e], sy[e], sw[e], sh[e], Sprite.TRANS_NONE, x + ox[e], y + oy[e],
                    Graphics.TOP | Graphics.LEFT);
        }
    }

    public int layer(int l, int x, int y) {
        return layers[l][y * width + x];
    }

    public boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /** A wall, an edge, or a closed door, for a player. */
    public boolean blocked(int x, int y) {
        return !inside(x, y) || (walk[y * width + x] & 5) != 0;
    }

    /** For an NPC also the NPC boundaries and every door. */
    public boolean blockedForNpc(int x, int y) {
        return !inside(x, y) || walk[y * width + x] != 0 || warpAt(x, y) >= 0;
    }

    public int doorAt(int x, int y) {
        for (int i = 0; i < doorX.length; i++) {
            if (doorX[i] == x && doorY[i] == y) {
                return i;
            }
        }
        return -1;
    }

    /** Opens a door (its wall shows the open graphic) for ticks; EO closes it again after 24 passes. */
    public void openDoor(int i, int ticks) {
        int at = doorY[i] * width + doorX[i];
        layers[doorLayer[i]][at] = doorOpen[i];
        walk[at] &= ~4;
        doorTicks[i] = ticks;
    }

    public void tickDoors() {
        for (int i = 0; i < doorX.length; i++) {
            if (doorTicks[i] > 0 && --doorTicks[i] == 0) {
                int at = doorY[i] * width + doorX[i];
                layers[doorLayer[i]][at] = doorClosed[i];
                walk[at] |= 4;
            }
        }
    }

    public int kindOf(int npcId) {
        for (int i = 0; i < kindNpc.length; i++) {
            if (kindNpc[i] == npcId) {
                return i;
            }
        }
        return -1;
    }

    public int warpAt(int x, int y) {
        for (int i = 0; i < warpX.length; i++) {
            if (warpX[i] == x && warpY[i] == y) {
                return i;
            }
        }
        return -1;
    }

    public int setForNpc(int npcId) {
        for (int i = 0; i < kindNpc.length; i++) {
            if (kindNpc[i] == npcId) {
                return kindSet[i];
            }
        }
        return kindSet.length > 0 ? kindSet[0] : -1;
    }

    /** Bytes the decoded sheet takes at 16 bits a pixel (the Series 40 display format). */
    public int sheetBytes() {
        return sheet.getWidth() * sheet.getHeight() * 2;
    }
}
