/*
 * Headless FreeJ2ME runner for scripted captures.
 *
 *   java -Djava.awt.headless=true -cp emu-classes;freej2me-classes Harness --jar game.jar --size 240x320
 *        --script demo.txt --out frames.rgb --keys keys.txt --shots dir [--prop KEY=VALUE ...]
 *
 * Every time the MIDlet flushes its screen (one game tick) the harness writes the LCD as raw RGB24 to --out, the
 * keys held at that moment to --keys (one line per frame), and then applies the script's key events for that frame
 * number, on the MIDlet's own thread. The run is driven by frame numbers, not by the clock, so an offline run is the
 * same every time. Script lines: "FRAME down KEY", "FRAME up KEY", "FRAME tap KEY" (held 3 frames),
 * "FRAME shot NAME" (writes NAME.png), "FRAME end". Keys: NUM0-NUM9 STAR POUND UP DOWN LEFT RIGHT FIRE SOFT1 SOFT2.
 * GPL-3.0-or-later, as FreeJ2ME.
 */

import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.recompile.mobile.Mobile;
import org.recompile.mobile.MobilePlatform;

public class Harness {
    static final Map<String, Integer> KEYS = new HashMap<String, Integer>();

    static {
        for (int i = 0; i <= 9; i++) {
            KEYS.put("NUM" + i, 48 + i);
        }
        KEYS.put("STAR", 42);
        KEYS.put("POUND", 35);
        KEYS.put("UP", -1);
        KEYS.put("DOWN", -2);
        KEYS.put("LEFT", -3);
        KEYS.put("RIGHT", -4);
        KEYS.put("FIRE", -5);
        KEYS.put("SOFT1", -6);
        KEYS.put("SOFT2", -7);
    }

    static final class Event {
        int frame;
        String what;
        String arg;
    }

    static int frame;
    static int width;
    static int height;
    static List<Event> events = new ArrayList<Event>();
    static int next;
    static OutputStream out;
    static PrintWriter keyLog;
    static File shots;
    static final LinkedHashSet<String> held = new LinkedHashSet<String>();
    static final Map<String, Integer> releaseAt = new HashMap<String, Integer>();
    static byte[] rgb;

    public static void main(String[] args) throws Exception {
        String jar = null;
        String script = null;
        String outPath = null;
        String keysPath = null;
        String shotDir = ".";
        Map<String, String> props = new HashMap<String, String>();
        width = 240;
        height = 320;
        long maxMs = 25 * 60 * 1000L;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.equals("--jar")) {
                jar = args[++i];
            } else if (a.equals("--size")) {
                String[] s = args[++i].split("x");
                width = Integer.parseInt(s[0]);
                height = Integer.parseInt(s[1]);
            } else if (a.equals("--script")) {
                script = args[++i];
            } else if (a.equals("--out")) {
                outPath = args[++i];
            } else if (a.equals("--keys")) {
                keysPath = args[++i];
            } else if (a.equals("--shots")) {
                shotDir = args[++i];
            } else if (a.equals("--prop")) {
                String p = args[++i];
                props.put(p.substring(0, p.indexOf('=')), p.substring(p.indexOf('=') + 1));
            } else if (a.equals("--max-seconds")) {
                maxMs = Long.parseLong(args[++i]) * 1000L;
            }
        }
        readScript(script);
        shots = new File(shotDir);
        shots.mkdirs();
        out = outPath == null ? null : new BufferedOutputStream(new FileOutputStream(outPath), 1 << 20);
        keyLog = keysPath == null ? null : new PrintWriter(new FileOutputStream(keysPath));
        rgb = new byte[width * height * 3];

        Mobile.setPlatform(new MobilePlatform(width, height));
        Mobile.nokia = true;
        Mobile.sound = false;
        Mobile.getPlatform().dataPath = shots.getAbsolutePath();
        Mobile.getPlatform().setPainter(new Runnable() {
            public void run() {
                onFrame();
            }
        });
        if (!Mobile.getPlatform().loadJar(new File(jar).toURI().toURL().toString())) {
            System.err.println("cannot load " + jar);
            System.exit(2);
        }
        if (!props.isEmpty()) {
            // loadJar has read the manifest into the loader's (private) map; these entries override it
            java.lang.reflect.Field f = Mobile.getPlatform().loader.getClass().getDeclaredField("properties");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> m = (Map<String, String>) f.get(Mobile.getPlatform().loader);
            m.putAll(props);
        }
        final long deadline = System.currentTimeMillis() + maxMs;
        Thread watchdog = new Thread() {
            public void run() {
                while (System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                System.err.println("harness: time limit at frame " + frame);
                finish(3);
            }
        };
        watchdog.setDaemon(true);
        watchdog.start();
        Mobile.getPlatform().runJar();
    }

    static void readScript(String path) throws Exception {
        BufferedReader r = new BufferedReader(new FileReader(path));
        String line;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.length() == 0 || line.startsWith("#")) {
                continue;
            }
            String[] p = line.split("\\s+");
            Event e = new Event();
            e.frame = Integer.parseInt(p[0]);
            e.what = p[1];
            e.arg = p.length > 2 ? p[2] : null;
            if (e.what.equals("tap")) {
                Event down = new Event();
                down.frame = e.frame;
                down.what = "down";
                down.arg = e.arg;
                events.add(down);
                e.frame += 3;
                e.what = "up";
            }
            events.add(e);
        }
        r.close();
        events.sort((a, b) -> Integer.compare(a.frame, b.frame));
    }

    static synchronized void onFrame() {
        frame++;
        try {
            BufferedImage lcd = Mobile.getPlatform().getLCD();
            if (out != null) {
                int[] px = lcd.getRGB(0, 0, width, height, null, 0, width);
                for (int i = 0, o = 0; i < px.length; i++) {
                    rgb[o++] = (byte) (px[i] >> 16);
                    rgb[o++] = (byte) (px[i] >> 8);
                    rgb[o++] = (byte) px[i];
                }
                out.write(rgb);
            }
            if (keyLog != null) {
                keyLog.println(String.join(" ", held));
            }
            while (next < events.size() && events.get(next).frame <= frame) {
                Event e = events.get(next++);
                if (e.what.equals("down")) {
                    held.add(e.arg);
                    Mobile.getPlatform().keyPressed(KEYS.get(e.arg));
                } else if (e.what.equals("up")) {
                    held.remove(e.arg);
                    Mobile.getPlatform().keyReleased(KEYS.get(e.arg));
                } else if (e.what.equals("shot")) {
                    ImageIO.write(lcd, "png", new File(shots, e.arg + ".png"));
                } else if (e.what.equals("end")) {
                    System.out.println("harness: end at frame " + frame);
                    finish(0);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            finish(1);
        }
    }

    static void finish(int code) {
        try {
            if (out != null) {
                out.close();
            }
            if (keyLog != null) {
                keyLog.close();
            }
        } catch (Exception e) {
            // exiting anyway
        }
        Runtime.getRuntime().halt(code);
    }
}
