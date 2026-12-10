package eo;

import javax.microedition.lcdui.Display;
import javax.microedition.midlet.MIDlet;

/** The MIDlet: one GameCanvas does everything. */
public final class Main extends MIDlet {
    private Game game;

    protected void startApp() {
        if (game == null) {
            game = new Game(this);
            Display.getDisplay(this).setCurrent(game);
            game.start();
        }
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        if (game != null) {
            game.stop();
        }
    }

    public void quit() {
        destroyApp(true);
        notifyDestroyed();
    }
}
