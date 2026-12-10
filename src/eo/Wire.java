package eo;

/**
 * The EO 0.0.28 wire codec: base-253 numbers, the byte scramble and the high-bit flip, framing and the
 * init handshake's challenge hash. CLDC 1.1 only (no collections, no generics).
 */
public final class Wire {
    public static final int FILLER = 254;
    public static final int BREAK = 255;

    private Wire() {
    }

    /** Base-253 digits plus one, lowest first, padded with the filler to minLength. */
    public static byte[] num(int value, int minLength) {
        byte[] tmp = new byte[5];
        int n = 0;
        long rest = value & 0xFFFFFFFFL;
        while (true) {
            long q = rest / 253;
            tmp[n++] = (byte) (rest % 253 + 1);
            if (q >= 1) {
                rest = q;
            } else {
                break;
            }
        }
        int len = n < minLength ? minLength : n;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = i < n ? tmp[i] : (byte) FILLER;
        }
        return out;
    }

    /** Up to four digits; the filler ends the number. Reads past the end as the end. */
    public static int dec(byte[] d, int at, int length) {
        int value = 0;
        int mul = 1;
        for (int i = 0; i < length && i < 4; i++) {
            if (at + i >= d.length) {
                break;
            }
            int b = d[at + i] & 0xFF;
            if (b == FILLER) {
                break;
            }
            value += (b - 1) * mul;
            mul *= 253;
        }
        return value;
    }

    public static int decodeLength(byte[] d, int at) {
        int value = 0;
        int mul = 1;
        for (int i = 0; i < 2; i++) {
            int b = d[at + i] & 0xFF;
            if (b == FILLER || b == 0) {
                break;
            }
            value += (b - 1) * mul;
            mul *= 253;
        }
        return value;
    }

    public static int hashChallenge(int challenge) {
        challenge += 1;
        int mod = challenge % 11 + 1;
        int factor = challenge % 9 + 1;
        int addend = challenge % 2004 + 1;
        int value = 11092004 - challenge;
        value = value % (119 * mod);
        value = 119 * (factor * value);
        return addend + value + 110904;
    }

    public static void flip(byte[] d) {
        for (int i = 0; i < d.length; i++) {
            int b = d[i] & 0xFF;
            if (b != 128) {
                d[i] = (byte) (b ^ 0x80);
            }
        }
    }

    /** ScrambleBytes: runs of bytes divisible by the key are reversed, then the ends are interleaved. */
    public static byte[] scramble(int divisor, byte[] data) {
        int n = data.length;
        byte[] mid = new byte[n];
        int m = 0;
        int[] held = new int[n];
        int h = 0;
        for (int i = 0; i < n; i++) {
            int b = data[i] & 0xFF;
            if (b % divisor == 0) {
                held[h++] = b;
            } else {
                while (h > 0) {
                    mid[m++] = (byte) held[--h];
                }
                mid[m++] = (byte) b;
            }
        }
        while (h > 0) {
            mid[m++] = (byte) held[--h];
        }
        byte[] out = new byte[n];
        int lo = 0;
        int hi = n - 1;
        int o = 0;
        while (lo <= hi) {
            out[o++] = mid[lo++];
            if (lo <= hi) {
                out[o++] = mid[hi--];
            }
        }
        return out;
    }

    /** UnscrambleBytes, the inverse of scramble. */
    public static byte[] unscramble(int divisor, byte[] data) {
        int n = data.length;
        byte[] queue = new byte[n];
        int q = 0;
        for (int i = 0; i < n; i += 2) {
            queue[q++] = data[i];
        }
        int last = (n % 2 == 0) ? n - 1 : n - 2;
        for (int i = last; i >= 1; i -= 2) {
            queue[q++] = data[i];
        }
        byte[] out = new byte[n];
        int o = 0;
        int[] stack = new int[n];
        int s = 0;
        for (int i = 0; i < n; i++) {
            int b = queue[i] & 0xFF;
            if (b % divisor == 0) {
                stack[s++] = b;
            } else {
                while (s > 0) {
                    out[o++] = (byte) stack[--s];
                }
                out[o++] = (byte) b;
            }
        }
        while (s > 0) {
            out[o++] = (byte) stack[--s];
        }
        return out;
    }

    public static byte[] cat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    public static byte[] cat(byte[] a, int b) {
        return cat(a, new byte[] {(byte) b});
    }

    public static byte[] sub(byte[] d, int from, int to) {
        if (from > d.length) {
            from = d.length;
        }
        if (to > d.length) {
            to = d.length;
        }
        if (to < from) {
            to = from;
        }
        byte[] out = new byte[to - from];
        System.arraycopy(d, from, out, 0, to - from);
        return out;
    }

    /** Splits at break bytes (255), as the original's tokenizer: empty tokens are kept. */
    public static byte[][] split(byte[] d, int from) {
        int count = 1;
        for (int i = from; i < d.length; i++) {
            if ((d[i] & 0xFF) == BREAK) {
                count++;
            }
        }
        byte[][] out = new byte[count][];
        int start = from;
        int k = 0;
        for (int i = from; i <= d.length; i++) {
            if (i == d.length || (d[i] & 0xFF) == BREAK) {
                out[k++] = sub(d, start, i);
                start = i + 1;
            }
        }
        return out;
    }

    public static byte[] ascii(String s) {
        byte[] out = new byte[s.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) s.charAt(i);
        }
        return out;
    }

    public static String str(byte[] d) {
        StringBuffer sb = new StringBuffer(d.length);
        for (int i = 0; i < d.length; i++) {
            sb.append((char) (d[i] & 0xFF));
        }
        return sb.toString();
    }
}
