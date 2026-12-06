/*
 * Horizon Kinect: qualità delle immagini in base alla rete. Se un'immagine grande ci mette troppo ad arrivare
 * la qualità JPEG scende; quando la rete va veloce risale. Le zone arrivate a qualità ridotta vengono
 * richieste di nuovo, nitide, appena lo schermo si ferma. Stessa logica in apps/kinect/rfb.py e in Pace.swift.
 */
package org.horizon.kinect;

final class Pace {
    static final int[] LEVELS = {7, 4, 1};        // qualità JPEG di VNC (0-9): 86, 62 e 29 su 100
    private static final int BIG = 50_000;        // byte: gli aggiornamenti piccoli non dicono niente sulla rete
    private static final int SLOW = 45, FAST = 15, STILL = 300;   // millisecondi

    private int idx, skip = 1, stale, fast;
    private long lastBig;
    private int x1, y1, x2, y2;                   // zona da rifare nitida (vuota se x2 == 0)

    int quality() { return LEVELS[idx]; }

    boolean pending() { return x2 > 0; }

    void reset() { x1 = y1 = x2 = y2 = 0; skip = 2; }

    /** Un rettangolo ricevuto. */
    void rect(int x, int y, int w, int h) {
        if (idx == 0 && stale == 0 || w == 0 || h == 0) return;
        if (x2 == 0) { x1 = x; y1 = y; x2 = x + w; y2 = y + h; return; }
        x1 = Math.min(x1, x); y1 = Math.min(y1, y);
        x2 = Math.max(x2, x + w); y2 = Math.max(y2, y + h);
    }

    /** Fine di un aggiornamento: byte ricevuti e millisecondi passati ad aspettarli. true = qualità cambiata. */
    boolean done(long bytes, long waitMs, long now) {
        if (stale > 0) stale--;
        if (bytes < BIG) return false;
        lastBig = now;
        if (skip > 0) { skip--; return false; }   // già in viaggio quando la qualità è cambiata
        if (waitMs > SLOW) {
            fast = 0;
            if (idx == LEVELS.length - 1) return false;
            idx++;
            skip = 2;
            return true;
        }
        fast = waitMs < FAST ? fast + 1 : 0;
        if (idx == 0 || fast < 20) return false;
        idx--;
        fast = 0;
        skip = stale = 2;
        return true;
    }

    /** Zona {x, y, w, h} da richiedere a qualità piena (che torna quella corrente), o null. */
    int[] refresh(long now) {
        if (x2 == 0 || !(idx == 0 && stale == 0 || now - lastBig >= STILL)) return null;
        int[] r = {x1, y1, x2 - x1, y2 - y1};
        idx = stale = fast = 0;
        reset();
        return r;
    }
}
