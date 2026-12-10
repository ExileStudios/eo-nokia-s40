package eo;

/** A character on the map: the player, another player (online) or an NPC. */
public final class Actor {
    public static final int PLAYER = 0;
    public static final int NPC = 1;

    /**
     * Ticks a step takes (20 ticks a second): 0.5 s. The original client shows a step as four frames, one per
     * 120 ms animation pass, the figure moving a quarter tile each frame (Players::Animate, GetAnimatedPosition).
     */
    public static final int STEP = 10;

    public int kind;
    public int id;
    public int npcId;
    public int set = -1; // -1: the player sheet; else a set of the map's sheet
    public String name = "";
    public int x;
    public int y;
    public int dir;
    public int fromX;
    public int fromY;
    public int step; // ticks left of the current step, 0 when standing
    public int stepLength = STEP;
    public String say; // the speech balloon's text, null when none
    public String[] sayLines;
    public int[] sayRGB; // the balloon's see-through fill, made when first drawn
    public int sayTicks;
    public int lookTicks; // the name label (the original's hover label) shows while > 0
    // offline wandering, as the server's NpcController (Npc_Wander)
    public int homeX;
    public int homeY;
    public int actTicks = 1;
    public int actCounter;
    public int facing;
    public int moveCooldown;

    public Actor(int kind, int id, int x, int y, int dir) {
        this.kind = kind;
        this.id = id;
        this.x = x;
        this.y = y;
        this.fromX = x;
        this.fromY = y;
        this.dir = dir;
        this.homeX = x;
        this.homeY = y;
    }

    public static int dx(int dir) {
        return dir == 1 ? -1 : dir == 3 ? 1 : 0;
    }

    public static int dy(int dir) {
        return dir == 2 ? -1 : dir == 0 ? 1 : 0;
    }

    /** Starts a step to (nx, ny); a jump of more than one tile is a snap. */
    public void moveTo(int nx, int ny, int ndir, int ticks) {
        dir = ndir;
        int dist = Math.abs(nx - x) + Math.abs(ny - y);
        if (dist == 1) {
            fromX = x;
            fromY = y;
            step = ticks;
            stepLength = ticks;
        } else {
            fromX = nx;
            fromY = ny;
            step = 0;
        }
        x = nx;
        y = ny;
    }

    public void tick() {
        if (step > 0) {
            step--;
        }
        if (sayTicks > 0 && --sayTicks == 0) {
            say = null;
        }
        if (lookTicks > 0) {
            lookTicks--;
        }
    }

    /** The walk frame 0-3 while stepping (the original's walk_frame). */
    private int walkFrame() {
        int f = (stepLength - step) * 4 / stepLength;
        return f > 3 ? 3 : f;
    }

    /**
     * Pixel offset (half-scale world pixels) of the feet from the destination tile's centre, x then y: the figure
     * stands on the new tile and is drawn back toward the old one by 3, 2, 1 and 0 quarters of a tile.
     */
    public int offX() {
        if (step == 0) {
            return 0;
        }
        return ((fromX - x) - (fromY - y)) * 16 * (3 - walkFrame()) / 4;
    }

    public int offY() {
        if (step == 0) {
            return 0;
        }
        return ((fromX - x) + (fromY - y)) * 8 * (3 - walkFrame()) / 4;
    }

    /** The sprite frame: 1-4 (walk) while stepping, 0 standing. */
    public int frame() {
        return step == 0 ? 0 : 1 + walkFrame();
    }

    /** The tile the actor is drawn with: the later one in draw order of the two it is between. */
    public int drawX() {
        if (step == 0) {
            return x;
        }
        if (fromY != y) {
            return fromY > y ? fromX : x;
        }
        return fromX > x ? fromX : x;
    }

    public int drawY() {
        if (step == 0) {
            return y;
        }
        return fromY > y ? fromY : y;
    }
}
