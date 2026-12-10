package eo;

/**
 * Keypad text entry as on a phone: press a key repeatedly to cycle its letters; the letter is taken when another
 * key is pressed or after a short pause. 0 is space, 1 punctuation, * switches between abc and ABC.
 */
public final class MultiTap {
    private static final String[] KEYS = {" 0", ".,?!'-1", "abc2", "def3", "ghi4", "jkl5", "mno6", "pqrs7", "tuv8",
        "wxyz9"};
    /** Ticks without a press before the letter is taken (0.8 s at 20 ticks a second). */
    public static final int PAUSE = 16;
    public static final int MAX = 60;

    private final StringBuffer text = new StringBuffer();
    private int key = -1;
    private int index;
    private int idle;
    public boolean upper;

    public void reset() {
        text.setLength(0);
        key = -1;
        upper = false;
    }

    /** A digit key 0-9. */
    public void press(int digit) {
        if (digit == key) {
            index = (index + 1) % KEYS[digit].length();
        } else {
            commit();
            if (text.length() >= MAX) {
                return;
            }
            key = digit;
            index = 0;
        }
        idle = PAUSE;
    }

    public void tick() {
        if (key >= 0 && --idle <= 0) {
            commit();
        }
    }

    public void commit() {
        if (key >= 0) {
            text.append(pending());
            key = -1;
        }
    }

    public char pending() {
        char c = KEYS[key].charAt(index);
        return upper ? Character.toUpperCase(c) : c;
    }

    public boolean hasPending() {
        return key >= 0;
    }

    /** Deletes the letter being typed, or the last one taken. */
    public void backspace() {
        if (key >= 0) {
            key = -1;
        } else if (text.length() > 0) {
            text.setLength(text.length() - 1);
        }
    }

    public boolean isEmpty() {
        return text.length() == 0 && key < 0;
    }

    public String committed() {
        return text.toString();
    }

    public String take() {
        commit();
        String s = text.toString();
        reset();
        return s;
    }
}
