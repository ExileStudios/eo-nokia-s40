package eo;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;

import javax.microedition.io.Connector;
import javax.microedition.io.SocketConnection;

/**
 * One TCP connection to an EO 0.0.28 server over MIDP's SocketConnection. A reader thread cuts the stream into
 * frames, decrypts them and queues them; the game thread takes them with poll() and sends with send(), so all game
 * state stays on one thread.
 */
public final class Net implements Runnable {
    /** A received frame: raw (unencrypted, code >= 0) or a packet (family, action). */
    public static final class Packet {
        public int code = -1;
        public int family;
        public int action;
        public byte[] data;
    }

    private final String url;
    private SocketConnection conn;
    private InputStream in;
    private OutputStream out;
    private final Vector inbox = new Vector();
    private volatile boolean open;
    private volatile String error;

    public int sequenceStart;
    private int sequenceCounter;
    public int sendKey;
    public int receiveKey;
    public int playerId;
    public int challengeHash;

    public Net(String url) {
        this.url = url;
    }

    public void start() {
        open = true;
        new Thread(this).start();
    }

    public boolean isOpen() {
        return open;
    }

    public String error() {
        return error;
    }

    public void run() {
        try {
            conn = (SocketConnection) Connector.open(url);
            conn.setSocketOption(SocketConnection.DELAY, 0);
            in = conn.openInputStream();
            out = conn.openOutputStream();
            synchronized (inbox) {
                Packet p = new Packet();
                p.code = 0; // connected
                inbox.addElement(p);
            }
            byte[] buf = new byte[4096];
            byte[] acc = new byte[0];
            while (open) {
                int n = in.read(buf);
                if (n < 0) {
                    break;
                }
                byte[] more = new byte[acc.length + n];
                System.arraycopy(acc, 0, more, 0, acc.length);
                System.arraycopy(buf, 0, more, acc.length, n);
                acc = more;
                int at = 0;
                while (acc.length - at >= 3) {
                    int size = 2 + Wire.decodeLength(acc, at);
                    if (acc.length - at < size) {
                        break;
                    }
                    frame(Wire.sub(acc, at + 2, at + size));
                    at += size;
                }
                acc = Wire.sub(acc, at, acc.length);
            }
            if (open) {
                error = "the server closed the connection";
            }
        } catch (Exception e) {
            error = "no connection (" + e.getMessage() + ")";
        }
        close();
    }

    private void frame(byte[] body) {
        Packet p = new Packet();
        if (body.length >= 2 && (body[0] & 0xFF) == 255 && (body[1] & 0xFF) == 255) {
            p.code = body.length >= 3 ? body[2] & 0xFF : 0;
            p.data = Wire.sub(body, 3, body.length);
            if (p.code == 0) {
                p.code = 99;
            }
            if (p.code == 2) {
                acceptInit(p.data); // the keys must be set before the next frame is decrypted
            }
        } else {
            byte[] plain = (byte[]) body.clone();
            Wire.flip(plain);
            plain = Wire.unscramble(receiveKey, plain);
            if (plain.length < 2) {
                return;
            }
            p.action = plain[0] & 0xFF;
            p.family = plain[1] & 0xFF;
            p.data = Wire.sub(plain, 2, plain.length);
        }
        synchronized (inbox) {
            inbox.addElement(p);
        }
    }

    public Packet poll() {
        synchronized (inbox) {
            if (inbox.isEmpty()) {
                return null;
            }
            Packet p = (Packet) inbox.elementAt(0);
            inbox.removeElementAt(0);
            return p;
        }
    }

    public void sendRaw(byte[] frame) {
        try {
            if (out != null) {
                out.write(frame);
                out.flush();
            }
        } catch (Exception e) {
            error = "send failed";
            close();
        }
    }

    /** The init request: challenge, version 0.0.28, a serial. */
    public void sendInit(int challenge) {
        byte[] serial = Wire.ascii("S40");
        byte[] body = new byte[] {(byte) 255, (byte) 255};
        body = Wire.cat(body, Wire.num(challenge, 3));
        body = Wire.cat(body, Wire.num(0, 1));
        body = Wire.cat(body, Wire.num(0, 1));
        body = Wire.cat(body, Wire.num(28, 1));
        body = Wire.cat(body, Wire.num(112, 1));
        body = Wire.cat(body, Wire.num(serial.length, 1));
        body = Wire.cat(body, serial);
        sendRaw(Wire.cat(Wire.num(body.length, 2), body));
    }

    /** Accepts the init reply (raw code 2); false if it is short. */
    public boolean acceptInit(byte[] p) {
        if (p.length < 9) {
            return false;
        }
        sequenceStart = 7 * (p[0] & 0xFF) + (p[1] & 0xFF) - 13;
        receiveKey = p[2] & 0xFF;
        sendKey = p[3] & 0xFF;
        playerId = Wire.dec(p, 4, 2);
        challengeHash = Wire.dec(p, 6, 3);
        return true;
    }

    /** BuildPacket: action, family, the next sequence number, the data; scrambled and flipped. */
    public synchronized void send(int action, int family, byte[] data) {
        if (sendKey == 0) {
            return;
        }
        sequenceCounter++;
        if (sequenceCounter > 9) {
            sequenceCounter = 0;
        }
        byte[] packet = new byte[] {(byte) action, (byte) family};
        packet = Wire.cat(packet, Wire.num(sequenceStart + sequenceCounter, 1));
        packet = Wire.cat(packet, data);
        byte[] body = Wire.scramble(sendKey, packet);
        Wire.flip(body);
        sendRaw(Wire.cat(Wire.num(body.length, 2), body));
    }

    public void close() {
        open = false;
        try {
            if (in != null) {
                in.close();
            }
        } catch (Exception e) {
            // closing anyway
        }
        try {
            if (out != null) {
                out.close();
            }
        } catch (Exception e) {
            // closing anyway
        }
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (Exception e) {
            // closing anyway
        }
        in = null;
        out = null;
        conn = null;
    }
}
