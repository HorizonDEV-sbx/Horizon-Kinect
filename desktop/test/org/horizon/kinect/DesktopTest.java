package org.horizon.kinect;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Prova da capo a capo dell'app desktop (non va nel pacchetto): avvia l'app, aspetta che trovi il PC
 * finto (desktop/test/fake-pc.py), si collega al server VNC di prova, clicca e scrive nel terminale remoto.
 *   java -cp CLASSI org.horizon.kinect.DesktopTest CARTELLA_SCHERMATE CODICE "testo da scrivere"
 * Le schermate sono disegnate dai componenti stessi: non servono permessi di registrazione dello schermo.
 */
public final class DesktopTest {
    public static void main(String[] a) throws Exception {
        File out = new File(a[0]);
        out.mkdirs();
        DesktopApp.main(new String[0]);
        JFrame main = waitFor(() -> {
            for (Frame f : Frame.getFrames()) if (f instanceof JFrame && f.isVisible() && "Horizon Kinect".equals(f.getTitle())) return (JFrame) f;
            return null;
        }, 10000, "finestra principale");
        DesktopApp da = findApp();
        java.util.Map<?, ?> found = (java.util.Map<?, ?>) get(da, "found");
        waitFor(() -> found.isEmpty() ? null : found, 15000, "PC trovato con la ricerca in rete");
        System.out.println("[test] PC trovati: " + found.keySet());
        Thread.sleep(500);
        shot(main.getContentPane(), new File(out, "01-app.png"));

        // sceglie il PC trovato (clic sul riquadro) e scrive il codice
        JButton card = (JButton) waitFor(() -> findCard(main.getContentPane()), 3000, "riquadro del PC");
        SwingUtilities.invokeAndWait(card::doClick);
        SwingUtilities.invokeAndWait(() -> ((JPasswordField) get(da, "code")).setText(a[1]));
        System.out.println("[test] indirizzo scelto: " + ((JTextField) get(da, "host")).getText());
        Method connect = DesktopApp.class.getDeclaredMethod("connect");
        connect.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { connect.invoke(da); } catch (Exception e) { throw new RuntimeException(e); } });

        DesktopViewer v = waitFor(() -> {
            for (Frame f : Frame.getFrames()) if (f instanceof DesktopViewer && f.isVisible()) return (DesktopViewer) f;
            return null;
        }, 5000, "finestra dello schermo");
        BufferedImage img = waitFor(() -> (BufferedImage) get(v, "image"), 20000, "primo fotogramma");
        System.out.println("[test] collegato: " + img.getWidth() + "x" + img.getHeight() + " titolo=" + v.getTitle());
        Thread.sleep(2500);
        JComponent screen = (JComponent) get(v, "screen");
        shot(screen, new File(out, "02-schermo.png"));

        // clic nel terminale remoto (a 300,300 dello schermo remoto) e scrittura del testo
        Rectangle area = (Rectangle) call(screen, "area");
        int x = area.x + 300 * area.width / img.getWidth(), y = area.y + 300 * area.height / img.getHeight();
        SwingUtilities.invokeAndWait(() -> {
            screen.dispatchEvent(new MouseEvent(screen, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false));
            screen.dispatchEvent(new MouseEvent(screen, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
            screen.dispatchEvent(new MouseEvent(screen, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, x, y, 1, false, MouseEvent.BUTTON1));
        });
        Thread.sleep(400);
        for (char c : (a[2] + "\n").toCharArray()) {
            int kc = c == '\n' ? KeyEvent.VK_ENTER : KeyEvent.getExtendedKeyCodeForChar(c);
            char kch = c == '\n' ? '\n' : c;
            SwingUtilities.invokeAndWait(() -> {
                screen.dispatchEvent(new KeyEvent(screen, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, kc, kch));
                screen.dispatchEvent(new KeyEvent(screen, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, kc, kch));
            });
            Thread.sleep(25);
        }
        Thread.sleep(2500);
        shot(screen, new File(out, "03-dopo-scrittura.png"));
        Method cu = DesktopApp.class.getDeclaredMethod("checkUpdate", boolean.class);
        cu.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { cu.invoke(da, true); } catch (Exception e) { throw new RuntimeException(e); } });
        JTextArea upd = (JTextArea) get(da, "updText");
        waitFor(() -> upd.getText().startsWith("Cerco") ? null : upd, 30000, "risposta di GitHub");
        System.out.println("[test] aggiornamenti: " + upd.getText());
        System.out.println("[test] FATTO");
        System.exit(0);
    }

    interface Probe<T> { T get() throws Exception; }

    static <T> T waitFor(Probe<T> p, long ms, String what) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            T v;
            try { v = p.get(); } catch (Exception e) { v = null; }
            if (v != null) return v;
            Thread.sleep(200);
        }
        System.out.println("[test] FALLITO: " + what);
        System.exit(1);
        return null;
    }

    static DesktopApp findApp() throws Exception {
        // l'istanza è catturata dai listener dei pulsanti: la si recupera dal pulsante "Collegati"
        for (Frame f : Frame.getFrames())
            for (Component c : all(((JFrame) f).getContentPane()))
                if (c instanceof JButton)
                    for (java.awt.event.ActionListener l : ((JButton) c).getActionListeners())
                        for (Field fl : l.getClass().getDeclaredFields()) {
                            fl.setAccessible(true);
                            Object o = fl.get(l);
                            if (o instanceof DesktopApp) return (DesktopApp) o;
                        }
        throw new IllegalStateException("istanza dell'app non trovata");
    }

    static JButton findCard(Container root) {
        for (Component c : all(root)) if (c instanceof DesktopApp.Card) return (JButton) c;
        return null;
    }

    static java.util.List<Component> all(Container root) {
        java.util.List<Component> out = new java.util.ArrayList<>();
        for (Component c : root.getComponents()) {
            out.add(c);
            if (c instanceof Container) out.addAll(all((Container) c));
        }
        return out;
    }


    static Object get(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static Object call(Object o, String name) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    static void shot(Component c, File f) throws Exception {
        BufferedImage img = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_RGB);
        SwingUtilities.invokeAndWait(() -> { Graphics2D g = img.createGraphics(); c.paint(g); g.dispose(); });
        ImageIO.write(img, "png", f);
        System.out.println("[test] schermata " + f);
    }
}
