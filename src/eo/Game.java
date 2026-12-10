package eo;

import java.util.Calendar;
import java.util.Random;
import java.util.Vector;

import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.game.GameCanvas;

/**
 * The whole game on one GameCanvas: title, the isometric map view, walking, NPCs, the soft-key menu, keypad chat
 * and the online client's game state. One thread runs everything at 20 ticks a second; the network reader only
 * queues packets (Net).
 */
public final class Game extends GameCanvas implements Runnable {
    private static final int TICK_MS = 50;
    private static final int KEY_SOFT1 = -6;
    private static final int KEY_SOFT2 = -7;

    private static final int TITLE = 0;
    private static final int PLAY = 1;

    // online states
    private static final int OFF = 0;
    private static final int CONNECT = 1;
    private static final int INIT = 2;
    private static final int LOGIN = 3;
    private static final int ACC_CHECK = 4;
    private static final int ACC_CREATE = 5;
    private static final int CHAR_REQUEST = 6;
    private static final int CHAR_CREATE = 7;
    private static final int SELECT = 8;
    private static final int ENTER = 9;
    private static final int IN_GAME = 10;

    // families and actions (0.0.28)
    private static final int F_SECURITY = 1;
    private static final int F_ACCOUNT = 2;
    private static final int F_CHARACTER = 3;
    private static final int F_LOGIN = 4;
    private static final int F_PLAY = 5;
    private static final int F_MOVE = 6;
    private static final int F_DIR = 7;
    private static final int F_CHAT = 18;
    private static final int F_MAP = 19;
    private static final int F_PLAYERS = 22;
    private static final int F_PLAYER = 23;
    private static final int F_REFRESH = 25;
    private static final int F_NPC = 26;
    private static final int F_PLAYERRANGE = 27;
    private static final int F_NPCRANGE = 28;
    private static final int F_RANGE = 29;
    private static final int F_DOOR = 34;
    private static final int A_REQUEST = 1;
    private static final int A_CONFIRM = 2;
    private static final int A_RESULT = 3;
    private static final int A_DELETE = 4;
    private static final int A_UPDATE = 5;
    private static final int A_NEW = 6;
    private static final int A_SET = 8;
    private static final int A_GET = 9;
    private static final int A_PLAY = 15;
    private static final int A_HIT = 16;
    private static final int A_PUBLIC = 21;
    private static final int A_SYSTEM = 23;
    private static final int A_JUNK = 25;
    private static final int A_OPEN = 13;
    private static final int A_SYN1 = 240;

    private final Main midlet;
    private final Graphics g;
    private final Random rng = new Random(1987);
    private final Font font = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_SMALL);
    private final Font bold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_SMALL);
    private volatile boolean running = true;
    private int w;
    private int h;
    private int bar;

    private int screen = TITLE;
    private int titleSel;
    private Image title;
    private boolean menuOpen;
    private int menuSel;
    private String[] menuItems;
    private boolean chatOpen;
    private final MultiTap tap = new MultiTap();

    private MapData map;
    private MapData chars;
    private final Vector actors = new Vector();
    private Actor me;
    private int heldDir = -1;
    private int heldCode;
    private long ticks;

    private final String[] log = new String[3];
    private final int[] logTicks = new int[3];

    // online
    private int online = OFF;
    private Net net;
    private int challenge;
    private String account;
    private String password;
    private boolean createdAccount;
    private int loginRetries;
    private int sessionId;
    private int characterId;
    private int flowTicks;
    private int flowAction;
    private int lastActionTick;
    private int warpMap;
    private int warpSession;
    private String status = "";

    public Game(Main midlet) {
        super(false);
        this.midlet = midlet;
        setFullScreenMode(true);
        g = getGraphics();
    }

    public void start() {
        new Thread(this).start();
    }

    public void stop() {
        running = false;
        if (net != null) {
            net.close();
        }
    }

    // ------------------------------------------------------------------ loop

    public void run() {
        try {
            title = Image.createImage(getWidth() < 200 ? "/title_s.png" : "/title.png");
            chars = MapData.loadChars();
        } catch (Exception e) {
            status = "missing data: " + e;
        }
        while (running) {
            long t0 = System.currentTimeMillis();
            w = getWidth();
            h = getHeight();
            bar = font.getHeight() + 4;
            try {
                tick();
                render();
            } catch (Exception e) {
                status = "error: " + e;
            }
            flushGraphics();
            long left = TICK_MS - (System.currentTimeMillis() - t0);
            try {
                Thread.sleep(left > 5 ? left : 5);
            } catch (InterruptedException e) {
                running = false;
            }
        }
    }

    private void tick() {
        ticks++;
        if (net != null) {
            pollNet();
        }
        if (flowTicks > 0 && --flowTicks == 0) {
            flow(flowAction);
        }
        if (chatOpen) {
            tap.tick();
        }
        for (int i = 0; i < 3; i++) {
            if (logTicks[i] > 0 && --logTicks[i] == 0) {
                log[i] = null;
            }
        }
        if (screen != PLAY || map == null) {
            return;
        }
        boolean wasStepping = me.step > 0;
        for (int i = 0; i < actors.size(); i++) {
            ((Actor) actors.elementAt(i)).tick();
        }
        map.tickDoors();
        if (blockTicks > 0) {
            blockTicks--;
        }
        if (looking > 0) {
            looking--;
        }
        if (wasStepping && me.step == 0 && online == OFF) {
            int wi = map.warpAt(me.x, me.y);
            if (wi >= 0) {
                enterMap(map.warpMap[wi], map.warpToX[wi], map.warpToY[wi], me.dir);
                return;
            }
        }
        if (me.step == 0 && blockTicks == 0 && heldDir >= 0 && !menuOpen && !chatOpen
                && (online == OFF || online == IN_GAME)) {
            walk(heldDir);
        }
        if (online == OFF && ticks % 4 == 0) {
            serverTick(); // the offline NPCs run on the server's 200 ms NPC step
        }
    }

    /** Ticks the original's BlockActionsBriefly holds the next action back (about one 120 ms pass and a half). */
    private static final int BLOCK = 3;
    /** Ticks an opened door stays open: the original closes it after 24 animation passes of 120 ms. */
    private static final int DOOR_OPEN = 58;
    private int blockTicks;

    /**
     * GameController::Walk: a player facing another way turns first; a step onto a closed door opens it; a step onto
     * a wall, a player or an NPC is not taken.
     */
    private void walk(int dir) {
        if (me.dir != dir) {
            me.dir = dir;
            blockTicks = BLOCK;
            if (online == IN_GAME) {
                net.send(A_SET, F_DIR, Wire.num(dir, 1));
            }
            return;
        }
        int tx = me.x + Actor.dx(dir);
        int ty = me.y + Actor.dy(dir);
        int door = map.doorAt(tx, ty);
        if (door >= 0 && map.doorTicks[door] == 0) {
            blockTicks = BLOCK;
            if (online == IN_GAME) {
                net.send(A_OPEN, F_DOOR, Wire.cat(Wire.num(tx, 1), Wire.num(ty, 1)));
            } else if (online == OFF) {
                map.openDoor(door, DOOR_OPEN);
            }
            return;
        }
        if (map.blocked(tx, ty) || occupied(tx, ty)) {
            return;
        }
        if (online == IN_GAME) {
            int t = tickOfDay();
            if (t - lastActionTick >= 0 && t - lastActionTick < 45) {
                t = lastActionTick + 45;
            }
            lastActionTick = t;
            byte[] d = Wire.num(dir, 1);
            d = Wire.cat(d, Wire.num(t, 3));
            d = Wire.cat(d, Wire.num(tx, 1));
            d = Wire.cat(d, Wire.num(ty, 1));
            net.send(A_SET, F_MOVE, d);
        }
        me.moveTo(tx, ty, dir, Actor.STEP);
    }

    private boolean occupied(int x, int y) {
        for (int i = 0; i < actors.size(); i++) {
            Actor a = (Actor) actors.elementAt(i);
            if (a != me && ((a.x == x && a.y == y) || (a.step > 0 && a.fromX == x && a.fromY == y))) {
                return true;
            }
        }
        return false;
    }

    private int serverTicks;
    private int talkCounter;

    /**
     * One offline NPC step, as the Verity server's NpcController::Tick (every 200 ms): an NPC acts every act_ticks
     * steps (by its spawn type), and every second act wanders (Npc_Wander); every 24th step one NPC in five rolls a
     * talk line at its rate (NpcValues::RollTalk, pub/ttd001.etf).
     */
    private void serverTick() {
        serverTicks++;
        boolean talkStep = serverTicks % 24 == 0;
        for (int i = 0; i < actors.size(); i++) {
            Actor a = (Actor) actors.elementAt(i);
            if (a.kind != Actor.NPC) {
                continue;
            }
            if (talkStep && ++talkCounter > 4) {
                talkCounter = 0;
                int k = map.kindOf(a.npcId);
                if (k >= 0 && map.kindTalk[k].length > 0 && rng.nextInt(100) < map.kindTalkRate[k]) {
                    speak(a, map.kindTalk[k][rng.nextInt(map.kindTalk[k].length)], false);
                }
            }
            if (serverTicks % a.actTicks != 0 || ++a.actCounter < 2) {
                continue;
            }
            a.actCounter = 0;
            a.moveCooldown--;
            if (a.moveCooldown < 1 || a.moveCooldown > 10) {
                a.facing = rng.nextInt(5); // 4: it stands
                a.moveCooldown = rng.nextInt(3) + 2;
            }
            if (a.facing > 3 || a.step > 0) {
                continue;
            }
            int tx = a.x + Actor.dx(a.facing);
            int ty = a.y + Actor.dy(a.facing);
            if (!map.blockedForNpc(tx, ty) && !occupied(tx, ty) && !(tx == me.x && ty == me.y)) {
                a.moveTo(tx, ty, a.facing, Actor.STEP);
            }
        }
    }

    /** The server's act_ticks for a spawn type. */
    private static int actTicks(int spawnType) {
        return spawnType >= 7 ? 48 : spawnType == 6 ? 24 : spawnType == 5 ? 12 : spawnType == 4 ? 6
                : spawnType == 3 ? 3 : spawnType == 2 ? 2 : 1;
    }

    private static int tickOfDay() {
        Calendar c = Calendar.getInstance();
        return ((c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) * 60 + c.get(Calendar.SECOND)) * 100
                + c.get(Calendar.MILLISECOND) / 10;
    }

    // ------------------------------------------------------------------ maps

    private boolean loadMap(int id) {
        if (map != null && map.id == id) {
            return true;
        }
        if (id != 190 && id != 192) {
            status = "map " + id + " is not in this build";
            return false;
        }
        map = null;
        System.gc();
        try {
            map = MapData.loadMap(id);
            return true;
        } catch (Exception e) {
            status = "map " + id + ": " + e;
            return false;
        }
    }

    /**
     * Offline: the map, the player at (x, y), and the map's NPCs as the server spawns them: within two tiles of the
     * spawn point, a slow one (act_ticks 24 and up) on it.
     */
    private void enterMap(int id, int x, int y, int dir) {
        if (!loadMap(id)) {
            return;
        }
        actors.removeAllElements();
        me = new Actor(Actor.PLAYER, 0, x, y, dir);
        actors.addElement(me);
        int n = 0;
        for (int s = 0; s < map.spawnX.length; s++) {
            int act = actTicks(map.spawnType[s]);
            for (int k = 0; k < map.spawnAmount[s]; k++) {
                int sx = map.spawnX[s];
                int sy = map.spawnY[s];
                if (act < 24) {
                    sx += rng.nextInt(5) - 2;
                    sy += rng.nextInt(5) - 2;
                }
                int[] at = freeNear(sx, sy);
                if (at == null) {
                    continue;
                }
                Actor a = new Actor(Actor.NPC, ++n, at[0], at[1], rng.nextInt(4));
                a.npcId = map.spawnNpc[s];
                a.set = map.setForNpc(a.npcId);
                a.actTicks = act;
                a.moveCooldown = rng.nextInt(3) + 2;
                a.facing = a.dir;
                actors.addElement(a);
            }
        }
    }

    private int[] freeNear(int x, int y) {
        for (int r = 0; r < 4; r++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    int tx = x + dx;
                    int ty = y + dy;
                    if (Math.abs(dx) + Math.abs(dy) == r && !map.blockedForNpc(tx, ty) && !occupied(tx, ty)
                            && !(me != null && tx == me.x && ty == me.y)) {
                        return new int[] {tx, ty};
                    }
                }
            }
        }
        return null;
    }

    private void addLog(String line) {
        log[0] = log[1];
        logTicks[0] = logTicks[1];
        log[1] = log[2];
        logTicks[1] = logTicks[2];
        log[2] = line;
        logTicks[2] = 200;
    }

    private void startOffline() {
        if (net != null) {
            net.close();
            net = null;
        }
        online = OFF;
        status = "";
        screen = PLAY;
        enterMap(192, 6, 6, 0);
    }

    // ------------------------------------------------------------------ input

    protected void keyPressed(int code) {
        if (screen == TITLE) {
            titleKey(code);
        } else if (chatOpen) {
            chatKey(code);
        } else if (menuOpen) {
            menuKey(code);
        } else {
            playKey(code);
        }
    }

    protected void keyReleased(int code) {
        if (code == heldCode) {
            heldDir = -1;
        }
    }

    private int nav(int code) {
        if (code >= KEY_NUM0 && code <= KEY_NUM9) {
            int d = code - KEY_NUM0;
            return d == 2 ? UP : d == 8 ? DOWN : d == 4 ? LEFT : d == 6 ? RIGHT : d == 5 ? FIRE : 0;
        }
        if (code == KEY_SOFT1 || code == KEY_SOFT2) {
            return 0;
        }
        try {
            return getGameAction(code);
        } catch (Exception e) {
            return 0;
        }
    }

    private void titleKey(int code) {
        int a = nav(code);
        if (a == UP) {
            titleSel = (titleSel + 2) % 3;
        } else if (a == DOWN) {
            titleSel = (titleSel + 1) % 3;
        } else if (a == FIRE || code == KEY_SOFT1) {
            choose(titleSel == 0 ? "offline" : titleSel == 1 ? "online" : "exit");
        } else if (code == KEY_SOFT2) {
            choose("exit");
        }
    }

    private void choose(String what) {
        menuOpen = false;
        if (what.equals("offline")) {
            title = null;
            startOffline();
        } else if (what.equals("online")) {
            title = null;
            goOnline();
        } else if (what.equals("chat")) {
            openChat();
        } else if (what.equals("exit")) {
            stop();
            midlet.quit();
        }
    }

    private void openMenu() {
        menuItems = new String[] {"Resume", online == OFF ? "Play online" : "Go offline", "Chat", "Exit"};
        menuSel = 0;
        menuOpen = true;
        heldDir = -1;
    }

    private void menuKey(int code) {
        int a = nav(code);
        if (a == UP) {
            menuSel = (menuSel + menuItems.length - 1) % menuItems.length;
        } else if (a == DOWN) {
            menuSel = (menuSel + 1) % menuItems.length;
        } else if (a == FIRE || code == KEY_SOFT1) {
            String item = menuItems[menuSel];
            if (item.equals("Resume")) {
                menuOpen = false;
            } else if (item.equals("Play online")) {
                choose("online");
            } else if (item.equals("Go offline")) {
                choose("offline");
            } else if (item.equals("Chat")) {
                choose("chat");
            } else {
                choose("exit");
            }
        } else if (code == KEY_SOFT2) {
            menuOpen = false;
        }
    }

    private void openChat() {
        tap.reset();
        chatOpen = true;
        heldDir = -1;
    }

    private void chatKey(int code) {
        if (code >= KEY_NUM0 && code <= KEY_NUM9) {
            tap.press(code - KEY_NUM0);
        } else if (code == KEY_STAR) {
            tap.commit();
            tap.upper = !tap.upper;
        } else if (code == KEY_SOFT1 || (code != KEY_POUND && nav(code) == FIRE)) {
            String text = tap.take();
            chatOpen = false;
            if (text.length() > 0) {
                say(text);
            }
        } else if (code == KEY_SOFT2) {
            if (tap.isEmpty()) {
                chatOpen = false;
            } else {
                tap.backspace();
            }
        }
    }

    private void say(String text) {
        speak(me, text, true);
        if (online == IN_GAME) {
            net.send(A_PUBLIC, F_CHAT, Wire.ascii(text));
        }
    }

    /** Balloon text wrap width and the width from which a line breaks at a space (the original: 150 and 100). */
    private static final int WRAP = 138;
    private static final int WRAP_SOFT = 92;

    /**
     * A speech balloon over the character, as the original's (Gfx_sprites: up to six lines, a line breaks at a space
     * once it is fairly wide or anywhere, with a hyphen, at the wrap width); it stays up (length / 3 + 24) animation
     * passes of 120 ms. Player lines also go to the chat log.
     */
    private void speak(Actor a, String text, boolean toLog) {
        Vector lines = new Vector();
        int start = 0;
        int n = text.length();
        while (start < n && lines.size() < 6) {
            int end = n;
            for (int j = start + 1; j <= n; j++) {
                int wdt = font.stringWidth(text.substring(start, j));
                boolean space = j < n && text.charAt(j) == ' ';
                if (j == n || (space && wdt >= WRAP_SOFT)) {
                    end = j;
                    break;
                }
                if (wdt >= WRAP) {
                    end = j - 1;
                    break;
                }
            }
            String line = text.substring(start, end);
            if (end < n && text.charAt(end) != ' ') {
                line = line + "-";
            }
            lines.addElement(line);
            start = end;
            while (start < n && text.charAt(start) == ' ') {
                start++;
            }
        }
        String[] out = new String[lines.size()];
        lines.copyInto(out);
        a.say = text;
        a.sayLines = out;
        a.sayRGB = null;
        a.sayTicks = (text.length() / 3 + 24) * 120 / TICK_MS;
        if (toLog) {
            addLog((a == me ? myName() : cap(a.name)) + ": " + text);
        }
    }

    private int lookIndex;
    private int looking; // ticks the last look's label still shows

    /**
     * The 5 key (or the D-pad's centre) stands in for the original's mouse pointer: it points at the next character
     * in view, nearest first, and shows its name the way the original's hover label does.
     */
    private void look() {
        Vector near = new Vector();
        for (int i = 0; i < actors.size(); i++) {
            Actor a = (Actor) actors.elementAt(i);
            if (a == me || Math.abs(a.x - me.x) + Math.abs(a.y - me.y) > 8) {
                continue;
            }
            int d = Math.abs(a.x - me.x) + Math.abs(a.y - me.y);
            int j = near.size();
            while (j > 0) {
                Actor b = (Actor) near.elementAt(j - 1);
                if (Math.abs(b.x - me.x) + Math.abs(b.y - me.y) <= d) {
                    break;
                }
                j--;
            }
            near.insertElementAt(a, j);
        }
        for (int i = 0; i < actors.size(); i++) {
            ((Actor) actors.elementAt(i)).lookTicks = 0;
        }
        if (near.size() == 0) {
            looking = 0;
            return;
        }
        // a press while a label shows points at the next one; otherwise at the nearest
        lookIndex = looking > 0 ? (lookIndex + 1) % near.size() : 0;
        looking = 60;
        ((Actor) near.elementAt(lookIndex)).lookTicks = 60;
    }

    private String nameOf(Actor a) {
        if (a.kind == Actor.PLAYER) {
            return cap(a.name);
        }
        int k = map.kindOf(a.npcId);
        return k >= 0 ? map.kindName[k] : "";
    }

    private String myName() {
        return online == OFF ? "You" : cap(me.name);
    }

    private void playKey(int code) {
        if (code == KEY_SOFT1) {
            openMenu();
            return;
        }
        if (code == KEY_SOFT2 || code == KEY_NUM0) {
            openChat();
            return;
        }
        int dir = -1;
        switch (code) {
            case KEY_NUM2: dir = 2; break; // up: y - 1
            case KEY_NUM8: dir = 0; break; // down: y + 1
            case KEY_NUM4: dir = 1; break; // left: x - 1
            case KEY_NUM6: dir = 3; break; // right: x + 1
            case KEY_NUM1: dir = 1; break; // the screen's diagonals
            case KEY_NUM3: dir = 2; break;
            case KEY_NUM7: dir = 0; break;
            case KEY_NUM9: dir = 3; break;
            case KEY_NUM5:
                look();
                return;
            default:
                int a = nav(code);
                if (a == FIRE) {
                    look();
                    return;
                }
                dir = a == UP ? 2 : a == DOWN ? 0 : a == LEFT ? 1 : a == RIGHT ? 3 : -1;
        }
        if (dir >= 0) {
            heldDir = dir;
            heldCode = code;
        }
    }

    // ------------------------------------------------------------------ online

    private void goOnline() {
        if (net != null) {
            net.close();
        }
        String url = midlet.getAppProperty("EO-Server");
        account = midlet.getAppProperty("EO-Account");
        password = midlet.getAppProperty("EO-Password");
        if (url == null || account == null || password == null) {
            status = "set EO-Server, EO-Account, EO-Password in the JAD";
            screen = PLAY;
            enterMap(192, 6, 6, 0);
            return;
        }
        account = account.toLowerCase();
        createdAccount = false;
        loginRetries = 0;
        actors.removeAllElements();
        map = null;
        screen = PLAY;
        online = CONNECT;
        status = "Connecting...";
        net = new Net(url);
        net.start();
    }

    private void fail(String why) {
        status = why;
        if (net != null) {
            net.close();
            net = null;
        }
        online = OFF;
        flowTicks = 0;
        addLog(why);
        enterMap(192, 6, 6, 0);
    }

    private void later(int t, int action) {
        flowTicks = t;
        flowAction = action;
    }

    private void flow(int action) {
        if (net == null) {
            return;
        }
        if (action == LOGIN) {
            online = LOGIN;
            status = "Logging in as " + account + "...";
            byte[] d = Wire.cat(Wire.ascii(account), 255);
            d = Wire.cat(Wire.cat(d, Wire.ascii(password)), 255);
            net.send(A_REQUEST, F_LOGIN, d);
        } else if (action == ACC_CREATE) {
            online = ACC_CREATE;
            status = "Creating the account...";
            String[] fields = {account, password, "Series 40", "Pocket", "s40@example.invalid", "S40", "2005"};
            byte[] d = Wire.cat(Wire.num(sessionId, 2), 255);
            for (int i = 0; i < fields.length; i++) {
                d = Wire.cat(Wire.cat(d, Wire.ascii(fields[i])), 255);
            }
            net.send(A_NEW, F_ACCOUNT, d);
        } else if (action == CHAR_CREATE) {
            online = CHAR_CREATE;
            status = "Creating the character...";
            byte[] d = Wire.num(sessionId, 2);
            d = Wire.cat(d, Wire.num(0, 2));
            d = Wire.cat(d, Wire.num(1, 2));
            d = Wire.cat(d, Wire.num(0, 2));
            d = Wire.cat(d, Wire.num(0, 2));
            d = Wire.cat(Wire.cat(d, 255), Wire.ascii(characterName()));
            net.send(A_NEW, F_CHARACTER, Wire.cat(d, 255));
        }
    }

    private String characterName() {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < account.length() && sb.length() < 12; i++) {
            char c = account.charAt(i);
            if (c >= 'a' && c <= 'z') {
                sb.append(c);
            }
        }
        while (sb.length() < 4) {
            sb.append('s');
        }
        return sb.toString();
    }

    private void pollNet() {
        Net.Packet p;
        while (net != null && (p = net.poll()) != null) {
            if (p.code >= 0) {
                raw(p.code, p.data);
            } else {
                packet(p.family, p.action, p.data);
            }
        }
        if (net != null && !net.isOpen()) {
            fail(net.error() != null ? net.error() : "disconnected");
        }
    }

    private void raw(int code, byte[] d) {
        if (code == 0) {
            online = INIT;
            status = "Connected, saying hello...";
            challenge = 1 + rng.nextInt(999999);
            net.sendInit(challenge);
        } else if (code == 2 && online == INIT) {
            if (net.challengeHash != Wire.hashChallenge(challenge)) {
                fail("the server's answer is wrong");
                return;
            }
            byte[] c = Wire.num(net.sendKey, 2);
            c = Wire.cat(c, Wire.num(net.receiveKey, 2));
            c = Wire.cat(c, Wire.num(net.playerId, 2));
            net.send(A_CONFIRM, F_SECURITY, c);
            flow(LOGIN);
        } else if ((code == 1 || code == 3) && online == INIT) {
            fail(code == 1 ? "the server refused the connection" : "this address is banned for now");
        }
        // maps and data files (raw 4-8, 10, 12) are not needed: this build carries its own
    }

    private void packet(int family, int action, byte[] p) {
        if (family == F_SECURITY && action == A_SET) {
            net.sequenceStart = Wire.dec(p, 0, 2) - Wire.dec(p, 2, 1);
            net.send(A_SYN1, F_SECURITY, Wire.ascii("k"));
        } else if (family == F_ACCOUNT && action == A_RESULT) {
            accountResult(p);
        } else if (family == F_LOGIN && action == A_RESULT) {
            loginResult(p);
        } else if (family == F_CHARACTER && action == A_RESULT) {
            characterResult(p);
        } else if (family == F_PLAY && action == A_RESULT) {
            playResult(p);
        } else if (online != IN_GAME) {
            return;
        } else if (family == F_MOVE && action == A_RESULT) {
            walkResult(p);
        } else if (family == F_MOVE && action == A_SET) {
            if (p.length >= 5) {
                moved(Actor.PLAYER, Wire.dec(p, 0, 2), Wire.dec(p, 3, 1), Wire.dec(p, 4, 1), Wire.dec(p, 2, 1));
            }
        } else if (family == F_DIR && action == A_SET) {
            Actor a = find(Actor.PLAYER, Wire.dec(p, 0, 2));
            if (a != null) {
                a.dir = Wire.dec(p, 2, 1);
            } else {
                askPlayer(Wire.dec(p, 0, 2));
            }
        } else if ((family == F_PLAYERS && action == A_UPDATE) || (family == F_RANGE && action == A_RESULT)) {
            nearby(p, false);
        } else if ((family == F_PLAYERS || family == F_PLAYER) && action == A_DELETE) {
            remove(Actor.PLAYER, Wire.dec(p, 0, 2));
        } else if (family == F_REFRESH && action == A_RESULT) {
            nearby(p, true);
        } else if (family == F_NPC && action == A_UPDATE) {
            int n = Wire.dec(p, 0, 1);
            npcRecords(Wire.sub(p, 1, 1 + 6 * n));
        } else if (family == F_NPC && action == A_SET) {
            byte[][] t = Wire.split(p, 0);
            byte[] walks = t[0];
            for (int at = 0; at + 3 < walks.length; at += 4) {
                moved(Actor.NPC, Wire.dec(walks, at, 1), Wire.dec(walks, at + 1, 1), Wire.dec(walks, at + 2, 1),
                        Wire.dec(walks, at + 3, 1));
            }
            // the talk: index, length, text (NpcController: moves, attacks and talk, each ended by a break)
            byte[] talk = t.length > 2 ? t[2] : new byte[0];
            for (int at = 0; at + 1 < talk.length;) {
                int len = Wire.dec(talk, at + 1, 1);
                Actor a = find(Actor.NPC, Wire.dec(talk, at, 1));
                if (a != null) {
                    speak(a, Wire.str(Wire.sub(talk, at + 2, at + 2 + len)), false);
                }
                at += 2 + len;
            }
        } else if (family == F_DOOR && action == A_OPEN) {
            int door = map.doorAt(Wire.dec(p, 0, 1), Wire.dec(p, 1, 1));
            if (door >= 0) {
                map.openDoor(door, DOOR_OPEN);
            }
        } else if (family == F_NPC && (action == A_HIT || action == A_CONFIRM)) {
            remove(Actor.NPC, Wire.dec(p, 3, 2));
        } else if (family == F_NPC && action == A_JUNK) {
            int npcId = Wire.dec(p, 0, 2);
            for (int i = actors.size() - 1; i >= 0; i--) {
                Actor a = (Actor) actors.elementAt(i);
                if (a.kind == Actor.NPC && a.npcId == npcId) {
                    actors.removeElementAt(i);
                }
            }
        } else if (family == F_CHAT && action == A_SET) {
            Actor a = find(Actor.PLAYER, Wire.dec(p, 0, 2));
            if (a == null) {
                askPlayer(Wire.dec(p, 0, 2));
                return;
            }
            speak(a, Wire.str(Wire.sub(p, 2, p.length)), true);
        } else if (family == F_CHAT && action == A_SYSTEM) {
            addLog(Wire.str(p));
        } else if (family == F_MAP && action == A_REQUEST) {
            int kind = Wire.dec(p, 0, 1);
            warpMap = Wire.dec(p, 1, 2);
            warpSession = kind == 1 ? Wire.dec(p, 3, 2) : Wire.dec(p, 10, 2);
            byte[] c = Wire.cat(Wire.num(warpMap, 2), Wire.num(warpSession, 2));
            // this build carries maps 190 and 192; their files are not fetched
            net.send(A_CONFIRM, F_MAP, c);
        } else if (family == F_MAP && action == A_UPDATE) {
            int kind = Wire.dec(p, 0, 1);
            if (kind == 2) {
                if (!loadMap(Wire.dec(p, 1, 2))) {
                    fail(status);
                    return;
                }
                actors.removeAllElements();
                actors.addElement(me);
                nearby(Wire.sub(p, 4, p.length), true);
            } else {
                nearby(Wire.sub(p, 1, p.length), true);
            }
        }
    }

    private void accountResult(byte[] p) {
        int code = Wire.dec(p, 0, 2);
        if (code >= 10) {
            sessionId = code;
            if (p.length > 2) {
                net.sequenceStart = Wire.dec(p, 2, 1);
            }
        }
        if (online == ACC_CHECK) {
            if (code >= 10) {
                status = "New account, please wait...";
                later(64, ACC_CREATE); // the server's create cool-down
            } else {
                fail("the account name is taken");
            }
        } else if (online == ACC_CREATE) {
            if (code == 3) {
                later(20, LOGIN);
            } else {
                fail("the account was not created (" + code + ")");
            }
        }
    }

    private void loginResult(byte[] p) {
        if (online != LOGIN) {
            return;
        }
        int code = Wire.dec(p, 0, 2);
        if (code == 3) {
            int id = firstCharacter(p);
            if (id > 0) {
                select(id);
            } else {
                online = CHAR_REQUEST;
                status = "No character yet, making one...";
                net.send(A_REQUEST, F_CHARACTER, Wire.cat(Wire.ascii("NEW"), 255));
            }
        } else if (code == 1 && !createdAccount) {
            createdAccount = true;
            online = ACC_CHECK;
            net.send(A_REQUEST, F_ACCOUNT, Wire.ascii(account));
        } else if (code == 5 && createdAccount && loginRetries < 3) {
            loginRetries++;
            later(20, LOGIN);
        } else {
            fail(code == 2 ? "wrong password" : code == 4 ? "the account is banned"
                    : code == 5 ? "the account is already logged in" : "login refused (" + code + ")");
        }
    }

    private static int firstCharacter(byte[] p) {
        byte[][] t = Wire.split(Wire.sub(p, 2, p.length), 0);
        for (int i = 2; i < t.length; i += 2) {
            if (t[i].length >= 4) {
                return Wire.dec(t[i], 0, 4);
            }
        }
        return 0;
    }

    private void characterResult(byte[] p) {
        int code = Wire.dec(p, 0, 2);
        if (online == CHAR_REQUEST && code >= 10) {
            sessionId = code;
            later(64, CHAR_CREATE);
        } else if (online == CHAR_CREATE && code == 5) {
            int id = firstCharacter(p);
            if (id > 0) {
                select(id);
            } else {
                fail("the new character is not in the list");
            }
        } else if (online == CHAR_REQUEST || online == CHAR_CREATE) {
            fail("the character could not be made (" + code + ")");
        }
    }

    private void select(int id) {
        flowTicks = 0;
        online = SELECT;
        characterId = id;
        status = "Entering the game...";
        net.send(A_REQUEST, F_PLAY, Wire.num(id, 4));
    }

    private void playResult(byte[] p) {
        int code = Wire.dec(p, 0, 2);
        if (code == 1 && online == SELECT) {
            sessionId = Wire.dec(p, 2, 2);
            characterId = Wire.dec(p, 4, 4);
            int mapId = Wire.dec(p, 8, 2);
            if (!loadMap(mapId)) {
                fail(status);
                return;
            }
            online = ENTER;
            net.send(A_PLAY, F_PLAY, Wire.cat(Wire.num(sessionId, 3), Wire.num(characterId, 4)));
        } else if (code == 2 && online == ENTER) {
            online = IN_GAME;
            status = "";
            actors.removeAllElements();
            me = new Actor(Actor.PLAYER, net.playerId, 0, 0, 0);
            me.name = account;
            actors.addElement(me);
            byte[][] t = Wire.split(p, 0);
            if (t.length > 12) {
                // the tokens from the 13th on, joined again: everything in view
                int at = 0;
                int breaks = 0;
                while (at < p.length && breaks < 12) {
                    if ((p[at] & 0xFF) == 255) {
                        breaks++;
                    }
                    at++;
                }
                nearby(Wire.sub(p, at, p.length), true);
            }
        } else if (online == SELECT || online == ENTER) {
            fail("the server refused entry (" + code + ")");
        }
    }

    /** A count, then name and avatar pairs, then NPC records; a broadcast starts with a break and has one. */
    private void nearby(byte[] p, boolean whole) {
        if (p.length == 0) {
            return;
        }
        byte[][] t = Wire.split(p, 0);
        boolean broadcast = (p[0] & 0xFF) == 255;
        int count = broadcast ? 1 : Wire.dec(t[0], 0, 1);
        int at = 1;
        Vector seen = new Vector();
        for (int i = 0; i < count && at + 1 < t.length; i++, at += 2) {
            byte[] d = t[at + 1];
            if (d.length < 46 || Wire.dec(d, 45, 1) == 1) {
                continue;
            }
            int id = Wire.dec(d, 0, 2);
            int x = Wire.dec(d, 4, 2);
            int y = Wire.dec(d, 6, 2);
            int dir = Wire.dec(d, 8, 1);
            if (id == net.playerId) {
                if (me.x != x || me.y != y) {
                    me.moveTo(x, y, dir, Actor.STEP);
                    me.step = 0;
                    me.fromX = x;
                    me.fromY = y;
                }
                me.dir = dir;
                seen.addElement(me);
                continue;
            }
            Actor a = find(Actor.PLAYER, id);
            if (a == null) {
                a = new Actor(Actor.PLAYER, id, x, y, dir);
                a.name = Wire.str(t[at]);
                actors.addElement(a);
            } else if (a.x != x || a.y != y) {
                a.moveTo(x, y, dir, Actor.STEP);
            } else {
                a.dir = dir;
            }
            seen.addElement(a);
        }
        if (!broadcast && at < t.length) {
            Vector npcs = npcRecords(t[at]);
            for (int i = 0; i < npcs.size(); i++) {
                seen.addElement(npcs.elementAt(i));
            }
        }
        if (whole) {
            for (int i = actors.size() - 1; i >= 0; i--) {
                if (actors.elementAt(i) != me && !seen.contains(actors.elementAt(i))) {
                    actors.removeElementAt(i);
                }
            }
        }
    }

    private Vector npcRecords(byte[] d) {
        Vector out = new Vector();
        for (int at = 0; at + 5 < d.length; at += 6) {
            int index = Wire.dec(d, at, 1);
            int npcId = Wire.dec(d, at + 1, 2);
            int x = Wire.dec(d, at + 3, 1);
            int y = Wire.dec(d, at + 4, 1);
            int dir = Wire.dec(d, at + 5, 1);
            Actor a = find(Actor.NPC, index);
            if (a == null) {
                a = new Actor(Actor.NPC, index, x, y, dir);
                a.npcId = npcId;
                a.set = map.setForNpc(npcId);
                actors.addElement(a);
            } else {
                moved(Actor.NPC, index, x, y, dir);
            }
            out.addElement(a);
        }
        return out;
    }

    private void moved(int kind, int id, int x, int y, int dir) {
        Actor a = find(kind, id);
        if (a == null) {
            if (kind == Actor.PLAYER) {
                askPlayer(id);
            } else {
                net.send(A_REQUEST, F_NPCRANGE, Wire.cat(Wire.cat(Wire.num(1, 1), 255), Wire.num(id, 1)));
            }
            return;
        }
        if (a.x != x || a.y != y) {
            a.moveTo(x, y, dir, kind == Actor.NPC ? 12 : Actor.STEP);
        } else {
            a.dir = dir;
        }
    }

    private void walkResult(byte[] p) {
        byte[][] t = Wire.split(p, 0);
        byte[] players = new byte[0];
        byte[] npcs = new byte[0];
        if (t.length > 0) {
            for (int at = 0; at + 1 < t[0].length; at += 2) {
                int id = Wire.dec(t[0], at, 2);
                if (id != net.playerId && find(Actor.PLAYER, id) == null) {
                    players = Wire.cat(players, Wire.num(id, 2));
                }
            }
        }
        if (t.length > 1) {
            for (int at = 0; at < t[1].length; at++) {
                int index = Wire.dec(t[1], at, 1);
                if (find(Actor.NPC, index) == null) {
                    npcs = Wire.cat(npcs, Wire.num(index, 1));
                }
            }
        }
        if (players.length > 0 || npcs.length > 0) {
            net.send(A_REQUEST, F_RANGE, Wire.cat(Wire.cat(players, 255), npcs));
        }
    }

    private void askPlayer(int id) {
        net.send(A_REQUEST, F_PLAYERRANGE, Wire.num(id, 2));
    }

    private Actor find(int kind, int id) {
        for (int i = 0; i < actors.size(); i++) {
            Actor a = (Actor) actors.elementAt(i);
            if (a.kind == kind && a.id == id && a != me) {
                return a;
            }
        }
        return null;
    }

    private void remove(int kind, int id) {
        Actor a = find(kind, id);
        if (a != null) {
            actors.removeElement(a);
        }
    }

    private static String cap(String s) {
        if (s == null || s.length() == 0) {
            return "";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------ drawing

    private void render() {
        g.setClip(0, 0, w, h);
        g.setFont(font);
        if (screen == TITLE) {
            renderTitle();
            return;
        }
        g.setColor(0);
        g.fillRect(0, 0, w, h);
        if (map != null && me != null && (online == OFF || online == IN_GAME)) {
            renderWorld();
        } else {
            g.setColor(0xC8C8C8);
            g.drawString(status, w / 2, h / 2 - font.getHeight(), Graphics.TOP | Graphics.HCENTER);
            int dots = (int) (ticks / 4 % 4);
            for (int i = 0; i < 3; i++) {
                g.setColor(i < dots ? 0xE0C060 : 0x404040);
                g.fillRect(w / 2 - 14 + i * 10, h / 2 + 8, 6, 6);
            }
        }
        renderHud();
    }

    private void renderTitle() {
        g.setColor(0);
        g.fillRect(0, 0, w, h);
        if (title != null) {
            g.drawImage(title, w / 2, 0, Graphics.TOP | Graphics.HCENTER);
        }
        String[] items = {"Play offline", "Play online", "Exit"};
        int lh = bold.getHeight() + 6;
        int bw = Math.min(w - 16, 150);
        int top = h - bar - 3 * lh - 14;
        g.setColor(0x201810);
        g.fillRoundRect((w - bw) / 2 - 2, top - 6, bw + 4, 3 * lh + 10, 10, 10);
        for (int i = 0; i < 3; i++) {
            int y = top + i * lh;
            if (i == titleSel) {
                g.setColor(0xE0C060);
                g.fillRoundRect((w - bw) / 2 + 4, y - 1, bw - 8, lh - 2, 8, 8);
                g.setColor(0x201810);
            } else {
                g.setColor(0xF0E8D8);
            }
            g.setFont(bold);
            g.drawString(items[i], w / 2, y + 2, Graphics.TOP | Graphics.HCENTER);
        }
        g.setFont(font);
        softBar("Select", "Exit", "Java ME build");
    }

    private int camX;
    private int camY;
    private int anchorX;
    private int anchorY;

    private void renderWorld() {
        anchorX = w / 2;
        anchorY = (h - bar) / 2 + 20;
        camX = 16 * (me.x - me.y) + me.offX();
        camY = 8 * (me.x + me.y) + me.offY();
        int mw = map.width;
        int mh = map.height;
        // ground
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                int sx = anchorX + 16 * (x - y) - camX - 16;
                int sy = anchorY + 8 * (x + y) - camY - 8;
                if (sx <= -32 || sx >= w || sy <= -16 || sy >= h) {
                    continue;
                }
                int e = map.layer(MapData.GROUND, x, y);
                if (e > 0) {
                    map.draw(g, e - 1, sx, sy, false);
                }
            }
        }
        // the shadow layer, blended over the ground (the original: 48/255 opacity, baked into the sheet)
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                int e = map.layer(MapData.SHADOW, x, y);
                if (e > 0) {
                    int sx = anchorX + 16 * (x - y) - camX - 16;
                    int sy = anchorY + 8 * (x + y) - camY - 8;
                    if (sx > -200 && sx < w + 40 && sy > -120 && sy < h + 20) {
                        map.draw(g, e - 1, sx, sy, false);
                    }
                }
            }
        }
        // characters sorted into the tile order
        int n = actors.size();
        Actor[] order = new Actor[n];
        int[] keys = new int[n];
        for (int i = 0; i < n; i++) {
            Actor a = (Actor) actors.elementAt(i);
            int k = a.drawY() * 256 + a.drawX();
            int j = i;
            while (j > 0 && keys[j - 1] > k) {
                keys[j] = keys[j - 1];
                order[j] = order[j - 1];
                j--;
            }
            keys[j] = k;
            order[j] = a;
        }
        int next = 0;
        // objects, characters and walls, row by row as the original client draws them
        for (int y = -1; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                int sx = anchorX + 16 * (x - y) - camX - 16;
                int sy = anchorY + 8 * (x + y) - camY - 8;
                boolean near = sx > -140 && sx < w + 140 && sy > -40 && sy < h + 280;
                if (y >= 0) {
                    if (near) {
                        int e = map.layer(MapData.OVERLAY, x, y);
                        if (e > 0) {
                            map.draw(g, e - 1, sx, sy, false);
                        }
                        e = map.layer(MapData.OBJECT, x, y);
                        if (e > 0) {
                            map.draw(g, e - 1, sx, sy, false);
                        }
                    }
                    int k = y * 256 + x;
                    while (next < n && keys[next] <= k) {
                        drawActor(order[next++]);
                    }
                    if (near) {
                        int e = map.layer(MapData.DOWNWALL, x, y);
                        if (e > 0) {
                            map.draw(g, e - 1, sx, sy, false);
                        }
                    }
                }
                if (y + 1 < mh) {
                    int sx2 = sx - 16;
                    int sy2 = sy + 8;
                    if (sx2 > -140 && sx2 < w + 140 && sy2 > -40 && sy2 < h + 280) {
                        int e = map.layer(MapData.RIGHTWALL, x, y + 1);
                        if (e > 0) {
                            map.draw(g, e - 1, sx2, sy2, false);
                        }
                    }
                }
            }
        }
        while (next < n) {
            drawActor(order[next++]);
        }
        // balloons, or else name labels, over everything, as the original draws them after the map; the own
        // character's last, so your line stays readable where balloons overlap on the small screen
        for (int k = 0; k <= n; k++) {
            Actor a = k < n ? order[k] : me;
            if ((k < n && a == me) || a == null) {
                continue;
            }
            int fx = anchorX + 16 * (a.x - a.y) - camX + a.offX();
            int fy = anchorY + 8 * (a.x + a.y) - camY + a.offY();
            int top = fy + headOffset(a);
            if (a.say != null) {
                balloon(a, fx, top);
            } else if (a.lookTicks > 0) {
                // the hover label: the capitalised name in plain white, no box (PlayerNameGraphics)
                g.setColor(0xFFFFFF);
                g.drawString(nameOf(a), fx, top - font.getHeight(), Graphics.TOP | Graphics.HCENTER);
            }
        }
    }

    /**
     * Where a balloon's tail ends above the feet: for a player 64 pixels up in the original (32 here); for an NPC just
     * above the top of its graphic.
     */
    private int headOffset(Actor a) {
        if (a.set < 0) {
            return -32;
        }
        int e = map.setFrames[a.set][0];
        return map.oy[e] - 2;
    }

    /**
     * The original's speech balloon (Gfx_balloon): a white rounded box drawn at 160/255 opacity, a dark (0x101010)
     * outline and text, and a small tail at the bottom centre pointing at the speaker.
     */
    private void balloon(Actor a, int cx, int tipY) {
        String[] lines = a.sayLines;
        int lh = font.getHeight() + 1;
        int tw = 0;
        for (int i = 0; i < lines.length; i++) {
            tw = Math.max(tw, font.stringWidth(lines[i]));
        }
        int bw = tw + 13;
        int bh = lines.length * lh + 7;
        int fullH = bh + 4;
        if (a.sayRGB == null || a.sayRGB.length != bw * fullH) {
            int[] rgb = new int[bw * fullH];
            int r = 4;
            for (int y = 0; y < bh; y++) {
                for (int x = 0; x < bw; x++) {
                    int dx = x < r ? r - x : x >= bw - r ? x - (bw - r - 1) : 0;
                    int dy = y < r ? r - y : y >= bh - r ? y - (bh - r - 1) : 0;
                    if (dx * dx + dy * dy <= r * r) {
                        rgb[y * bw + x] = 0xA0FFFFFF;
                    }
                }
            }
            int mid = bw / 2;
            for (int y = bh; y < fullH; y++) {
                int half = (fullH - 1 - y) / 2;
                for (int x = mid - half; x <= mid + half; x++) {
                    rgb[y * bw + x] = 0xA0FFFFFF;
                }
            }
            a.sayRGB = rgb;
        }
        // centred on the speaker; on the phone's narrow screen kept inside it, the tail still at the speaker
        int left = Math.max(1, Math.min(w - 1 - bw, cx - bw / 2));
        int top = tipY - fullH;
        int mid = Math.max(left + 6, Math.min(left + bw - 7, cx));
        g.drawRGB(a.sayRGB, 0, bw, left, top, bw, bh, true);
        g.setColor(0x101010);
        g.drawRoundRect(left, top, bw - 1, bh - 1, 8, 8);
        g.drawRGB(a.sayRGB, bw * bh + bw / 2 - 2, bw, mid - 2, top + bh, 5, fullH - bh, true);
        g.setColor(0xFFFFFF);
        g.drawLine(mid - 1, top + bh - 1, mid + 1, top + bh - 1);
        g.setColor(0x101010);
        g.drawLine(mid - 2, top + bh - 1, mid, top + fullH - 1);
        g.drawLine(mid + 2, top + bh - 1, mid, top + fullH - 1);
        for (int i = 0; i < lines.length; i++) {
            g.drawString(lines[i], left + 6, top + 3 + i * lh, Graphics.TOP | Graphics.LEFT);
        }
    }

    private void drawActor(Actor a) {
        int fx = anchorX + 16 * (a.x - a.y) - camX + a.offX();
        int fy = anchorY + 8 * (a.x + a.y) - camY + a.offY();
        if (fx < -40 || fx > w + 40 || fy < -10 || fy > h + 60) {
            return;
        }
        int base = (a.dir == 0 || a.dir == 3) ? 0 : 1;
        boolean flip = a.dir == 2 || a.dir == 3;
        int f = a.frame();
        if (a.set < 0) {
            chars.draw(g, chars.setFrames[0][base * 5 + f], fx, fy, flip);
        } else {
            map.draw(g, map.setFrames[a.set][base * 5 + f], fx, fy, flip);
        }
    }

    private String fit(String s, int width) {
        if (font.stringWidth(s) <= width) {
            return s;
        }
        while (s.length() > 1 && font.stringWidth(s + "..") > width) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "..";
    }

    private void renderHud() {
        int fh = font.getHeight();
        int y = h - bar - 2 - (chatOpen ? fh + 8 : 0);
        for (int i = 2; i >= 0; i--) {
            if (log[i] != null) {
                y -= fh;
                outlinedLeft(fit(log[i], w - 8), 4, y, 0xF0F0F0);
            }
        }
        if (chatOpen) {
            int top = h - bar - fh - 8;
            g.setColor(0xF0E8D8);
            g.fillRect(2, top, w - 4, fh + 6);
            g.setColor(0x201810);
            g.drawRect(2, top, w - 5, fh + 5);
            String mode = tap.upper ? "ABC" : "abc";
            int mx = w - 6 - font.stringWidth(mode);
            g.setColor(0x806040);
            g.drawString(mode, mx, top + 3, Graphics.TOP | Graphics.LEFT);
            String done = tap.committed();
            int room = mx - 14;
            while (font.stringWidth(done) > room - 10 && done.length() > 0) {
                done = done.substring(1);
            }
            g.setColor(0);
            g.drawString(done, 6, top + 3, Graphics.TOP | Graphics.LEFT);
            int cx = 6 + font.stringWidth(done);
            if (tap.hasPending()) {
                String c = String.valueOf(tap.pending());
                int cw = font.stringWidth(c);
                g.setColor(0x3060C0);
                g.fillRect(cx, top + 2, cw + 1, fh + 2);
                g.setColor(0xFFFFFF);
                g.drawString(c, cx, top + 3, Graphics.TOP | Graphics.LEFT);
            } else if (ticks / 8 % 2 == 0) {
                g.setColor(0);
                g.drawLine(cx, top + 3, cx, top + fh + 1);
            }
            softBar("Send", tap.isEmpty() ? "Back" : "Clear", "Say");
        } else if (menuOpen) {
            int lh = fh + 6;
            int bw = Math.min(w - 20, 140);
            int bh = menuItems.length * lh + 8;
            int left = (w - bw) / 2;
            int top = h - bar - bh - 6;
            g.setColor(0x201810);
            g.fillRoundRect(left, top, bw, bh, 10, 10);
            g.setColor(0xE0C060);
            g.drawRoundRect(left, top, bw - 1, bh - 1, 10, 10);
            for (int i = 0; i < menuItems.length; i++) {
                int iy = top + 4 + i * lh;
                if (i == menuSel) {
                    g.setColor(0xE0C060);
                    g.fillRoundRect(left + 4, iy, bw - 8, lh - 1, 8, 8);
                    g.setColor(0x201810);
                } else {
                    g.setColor(0xF0E8D8);
                }
                g.drawString(menuItems[i], w / 2, iy + 3, Graphics.TOP | Graphics.HCENTER);
            }
            softBar("Select", "Back", "Menu");
        } else {
            String mid = online == IN_GAME ? "Online" : online == OFF ? "Offline" : "";
            softBar("Menu", "Chat", mid);
        }
        if (status.length() > 0 && online == OFF && screen == PLAY) {
            outlinedLeft(fit(status, w - 8), 4, 4, 0xFF8080);
        }
    }

    private void outlinedLeft(String s, int x, int y, int color) {
        g.setColor(0);
        g.drawString(s, x - 1, y, Graphics.TOP | Graphics.LEFT);
        g.drawString(s, x + 1, y, Graphics.TOP | Graphics.LEFT);
        g.drawString(s, x, y - 1, Graphics.TOP | Graphics.LEFT);
        g.drawString(s, x, y + 1, Graphics.TOP | Graphics.LEFT);
        g.setColor(color);
        g.drawString(s, x, y, Graphics.TOP | Graphics.LEFT);
    }

    private void softBar(String left, String right, String mid) {
        int top = h - bar;
        g.setColor(0x101010);
        g.fillRect(0, top, w, bar);
        g.setColor(0x403020);
        g.drawLine(0, top, w, top);
        g.setFont(bold);
        g.setColor(0xF0E8D8);
        g.drawString(left, 4, top + 2, Graphics.TOP | Graphics.LEFT);
        g.drawString(right, w - 4, top + 2, Graphics.TOP | Graphics.RIGHT);
        g.setFont(font);
        int room = w - 16 - bold.stringWidth(left) - bold.stringWidth(right);
        if (mid != null && mid.length() > 0 && font.stringWidth(mid) + 24 < room) {
            boolean on = mid.equals("Online");
            int mw = font.stringWidth(mid);
            int mx = w / 2 - mw / 2;
            if (on || mid.equals("Offline")) {
                g.setColor(on ? 0x40D040 : 0x808080);
                g.fillArc(mx - 9, top + bar / 2 - 3, 6, 6, 0, 360);
            }
            g.setColor(0xA09080);
            g.drawString(mid, w / 2, top + 2, Graphics.TOP | Graphics.HCENTER);
        }
    }
}
