/*
 * A Connector for FreeJ2ME with socket:// (MIDP 2.0 SocketConnection) on java.net.Socket.
 *
 * Stock FreeJ2ME (github.com/hex007/freej2me) has no network: its Connector only serves Siemens resources and
 * fakes everything else. This class replaces it on the class path (it is put in front of freej2me's classes by
 * tools/capture.sh) and keeps that behaviour for every other name. Only socket://host:port is added; no HTTP.
 * GPL-3.0-or-later, as FreeJ2ME.
 */
package javax.microedition.io;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

import org.recompile.mobile.Mobile;

public class Connector {
    public static final int READ = 1;
    public static final int READ_WRITE = 3;
    public static final int WRITE = 2;

    public static Connection open(String name) throws IOException {
        return open(name, READ_WRITE, false);
    }

    public static Connection open(String name, int mode) throws IOException {
        return open(name, mode, false);
    }

    public static Connection open(String name, int mode, boolean timeouts) throws IOException {
        if (name.startsWith("socket://")) {
            String rest = name.substring(9);
            int colon = rest.lastIndexOf(':');
            if (colon <= 0) {
                throw new IllegalArgumentException("socket:// needs host:port");
            }
            Socket s = new Socket();
            s.connect(new InetSocketAddress(rest.substring(0, colon), Integer.parseInt(rest.substring(colon + 1))),
                    10000);
            s.setTcpNoDelay(true);
            return new SocketImpl(s);
        }
        throw new ConnectionNotFoundException("not supported here: " + name);
    }

    public static InputStream openInputStream(String name) {
        if (name.startsWith("resource:")) {
            return Mobile.getPlatform().loader.getMIDletResourceAsSiemensStream(name.substring(9));
        }
        return new InputStream() {
            public int read() {
                return -1;
            }
        };
    }

    public static DataInputStream openDataInputStream(String name) {
        return new DataInputStream(openInputStream(name));
    }

    private static final class SocketImpl implements SocketConnection {
        private final Socket socket;

        SocketImpl(Socket socket) {
            this.socket = socket;
        }

        public InputStream openInputStream() {
            try {
                return socket.getInputStream();
            } catch (IOException e) {
                throw new RuntimeException(e.toString());
            }
        }

        public DataInputStream openDataInputStream() {
            return new DataInputStream(openInputStream());
        }

        public OutputStream openOutputStream() {
            try {
                return socket.getOutputStream();
            } catch (IOException e) {
                throw new RuntimeException(e.toString());
            }
        }

        public DataOutputStream openDataOutputStream() {
            return new DataOutputStream(openOutputStream());
        }

        public void close() {
            try {
                socket.close();
            } catch (IOException e) {
                // already closed
            }
        }

        public String getAddress() {
            return socket.getInetAddress().getHostAddress();
        }

        public String getLocalAddress() {
            return socket.getLocalAddress().getHostAddress();
        }

        public int getLocalPort() {
            return socket.getLocalPort();
        }

        public int getPort() {
            return socket.getPort();
        }

        public int getSocketOption(byte option) {
            return 0;
        }

        public void setSocketOption(byte option, int value) {
            try {
                if (option == DELAY) {
                    socket.setTcpNoDelay(value == 0);
                }
            } catch (IOException e) {
                // ignored, as a phone would
            }
        }
    }
}
