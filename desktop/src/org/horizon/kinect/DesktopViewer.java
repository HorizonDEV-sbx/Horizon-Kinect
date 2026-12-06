package org.horizon.kinect;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.*;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Finestra con lo schermo virtuale del PC: lo disegna scalato (senza deformarlo) e manda al PC mouse,
 * rotella e tastiera. F11 = schermo intero; chiudere la finestra scollega.
 */
final class DesktopViewer extends JFrame implements Rfb.Listener {
    private static final DirectColorModel RGB = new DirectColorModel(24, 0xFF0000, 0x00FF00, 0x0000FF);

    private final JFrame owner;
    private final String host, code;
    private final int port;
    private final Rfb rfb = new Rfb(DesktopViewer::jpeg);
    private final Screen screen = new Screen();
    private final Map<Integer, Integer> pressed = new HashMap<>();   // keyCode → keysym mandato
    private volatile BufferedImage image;
    private volatile boolean closing;
    private int buttons;
    private double wheel;
    private Rectangle normalBounds;

    DesktopViewer(JFrame owner, String host, int port, String code) {
        super("Horizon Kinect — " + host);
        this.owner = owner;
        this.host = host;
        this.port = port;
        this.code = code;
        Image icon = DesktopApp.icon();
        if (icon != null) setIconImage(icon);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getContentPane().setBackground(Color.BLACK);
        add(screen);
        setSize(1280, 800);
        setLocationRelativeTo(owner);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { closing = true; rfb.close(); }
            @Override public void windowDeactivated(WindowEvent e) { releaseAll(); }
        });
        setFocusTraversalKeysEnabled(false);
        screen.setFocusTraversalKeysEnabled(false);
        installInput();
    }

    void start() {
        setVisible(true);
        screen.requestFocusInWindow();
        new Thread(() -> {
            String err = null;
            try {
                rfb.connect(host, port, code);
                SwingUtilities.invokeLater(() -> setTitle("Horizon Kinect — " + (rfb.name.isEmpty() ? host : rfb.name)));
                onResize(rfb.width, rfb.height);
                rfb.loop(this);
            } catch (Rfb.AuthException e) {
                err = "Codice errato: controlla il codice mostrato sul PC.";
            } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
                err = "Il PC non risponde. Su " + host + " Horizon Kinect è avviato?";
            } catch (IOException e) {
                if (!closing) err = rfb.fb == null ? "Collegamento non riuscito: " + e.getMessage() : "Il PC ha chiuso lo schermo.";
            }
            String fe = err;
            SwingUtilities.invokeLater(() -> {
                if (closing) return;
                dispose();
                if (fe != null) JOptionPane.showMessageDialog(owner, fe, "Horizon Kinect", JOptionPane.WARNING_MESSAGE);
            });
        }, "rfb").start();
    }

    // ------------------------------------------------------------------ JPEG (un lettore per thread)
    private static final ThreadLocal<javax.imageio.ImageReader> READER =
            ThreadLocal.withInitial(() -> javax.imageio.ImageIO.getImageReadersByFormatName("jpeg").next());

    static void jpeg(byte[] data, int w, int h, int[] fb, int off, int stride) throws IOException {
        javax.imageio.ImageReader r = READER.get();
        r.setInput(new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(data)), true, true);
        BufferedImage img = r.read(0);
        if (img.getWidth() < w || img.getHeight() < h) throw new IOException("immagine JPEG non valida");
        if (img.getType() != BufferedImage.TYPE_3BYTE_BGR) {
            img.getRGB(0, 0, w, h, fb, off, stride);
            return;
        }
        byte[] p = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
        for (int j = 0; j < h; j++) {
            int o = off + j * stride;
            for (int i = 0, k = j * img.getWidth() * 3; i < w; i++, k += 3)
                fb[o + i] = 0xFF000000 | (p[k + 2] & 0xFF) << 16 | (p[k + 1] & 0xFF) << 8 | (p[k] & 0xFF);
        }
    }

    // ------------------------------------------------------------------ Rfb.Listener
    @Override
    public void onResize(int w, int h) {
        int[] fb = rfb.fb;
        DataBufferInt db = new DataBufferInt(fb, fb.length);
        WritableRaster r = Raster.createPackedRaster(db, w, h, w, RGB.getMasks(), null);
        image = new BufferedImage(RGB, r, false, null);
        screen.repaint();
    }

    @Override
    public void onUpdate(int x, int y, int w, int h) {
        screen.repaint();          // Swing unisce da sé i disegni in attesa
    }

    // ------------------------------------------------------------------ disegno
    private final class Screen extends JComponent {
        Rectangle area() {
            BufferedImage img = image;
            if (img == null) return new Rectangle(0, 0, getWidth(), getHeight());
            double s = Math.min(getWidth() / (double) img.getWidth(), getHeight() / (double) img.getHeight());
            int w = (int) Math.round(img.getWidth() * s), h = (int) Math.round(img.getHeight() * s);
            return new Rectangle((getWidth() - w) / 2, (getHeight() - h) / 2, w, h);
        }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, getWidth(), getHeight());
            BufferedImage img = image;
            Graphics2D g2 = (Graphics2D) g;
            if (img == null) {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(DesktopApp.SUB);
                g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
                String s = "Mi collego a " + host + "…";
                g2.drawString(s, (getWidth() - g2.getFontMetrics().stringWidth(s)) / 2, getHeight() / 2);
                return;
            }
            Rectangle a = area();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    a.width == img.getWidth() ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, a.x, a.y, a.width, a.height, null);
        }
    }

    // ------------------------------------------------------------------ mouse e tastiera
    private void installInput() {
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { buttons |= bit(e); send(e); }
            @Override public void mouseReleased(MouseEvent e) { buttons &= ~bit(e); send(e); }
            @Override public void mouseMoved(MouseEvent e) { send(e); }
            @Override public void mouseDragged(MouseEvent e) { send(e); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                wheel += e.getPreciseWheelRotation();
                int bit = e.isShiftDown() ? (wheel < 0 ? 32 : 64) : (wheel < 0 ? 8 : 16);   // 6/7 = orizzontale
                while (Math.abs(wheel) >= 1) {
                    int[] p = toRemote(e.getX(), e.getY());
                    try {
                        rfb.pointer(buttons | bit, p[0], p[1]);
                        rfb.pointer(buttons, p[0], p[1]);
                    } catch (IOException ignored) { }
                    wheel -= Math.signum(wheel);
                }
            }
        };
        screen.addMouseListener(m);
        screen.addMouseMotionListener(m);
        screen.addMouseWheelListener(m);
        screen.setFocusable(true);
        screen.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_F11) { toggleFullscreen(); return; }
                int ks = keysym(e);
                if (ks == 0) return;
                pressed.put(e.getKeyCode(), ks);
                key(ks, true);
                e.consume();
            }
            @Override public void keyReleased(KeyEvent e) {
                Integer ks = pressed.remove(e.getKeyCode());
                if (ks != null) key(ks, false);
                e.consume();
            }
        });
    }

    private void releaseAll() {
        for (int ks : pressed.values()) key(ks, false);
        pressed.clear();
        if (buttons != 0) { buttons = 0; try { rfb.pointer(0, 0, 0); } catch (IOException ignored) { } }
    }

    private void key(int ks, boolean down) {
        if (rfb.fb == null) return;
        try { rfb.key(ks, down); } catch (IOException ignored) { }
    }

    private static int bit(MouseEvent e) {
        switch (e.getButton()) {
            case MouseEvent.BUTTON1: return (e.isControlDown() && isMac()) ? 4 : 1;   // ctrl+clic su Mac = destro
            case MouseEvent.BUTTON2: return 2;
            case MouseEvent.BUTTON3: return 4;
            default: return 0;
        }
    }

    private void send(MouseEvent e) {
        if (rfb.fb == null) return;
        int[] p = toRemote(e.getX(), e.getY());
        try { rfb.pointer(buttons, p[0], p[1]); } catch (IOException ignored) { }
    }

    private int[] toRemote(int x, int y) {
        BufferedImage img = image;
        Rectangle a = screen.area();
        if (img == null || a.width == 0 || a.height == 0) return new int[]{0, 0};
        return new int[]{(int) ((x - a.x) * (long) img.getWidth() / a.width), (int) ((y - a.y) * (long) img.getHeight() / a.height)};
    }

    private void toggleFullscreen() {
        GraphicsDevice gd = getGraphicsConfiguration().getDevice();
        if (gd.getFullScreenWindow() == this) {
            gd.setFullScreenWindow(null);
            if (normalBounds != null) setBounds(normalBounds);
        } else {
            normalBounds = getBounds();
            gd.setFullScreenWindow(this);
        }
        screen.requestFocusInWindow();
    }

    static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
    }

    /** Tasto Java → keysym X11 (quello che si aspetta il server VNC). */
    static int keysym(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.VK_ENTER: return 0xFF0D;
            case KeyEvent.VK_BACK_SPACE: return 0xFF08;
            case KeyEvent.VK_TAB: return 0xFF09;
            case KeyEvent.VK_ESCAPE: return 0xFF1B;
            case KeyEvent.VK_DELETE: return 0xFFFF;
            case KeyEvent.VK_INSERT: return 0xFF63;
            case KeyEvent.VK_HOME: return 0xFF50;
            case KeyEvent.VK_END: return 0xFF57;
            case KeyEvent.VK_PAGE_UP: return 0xFF55;
            case KeyEvent.VK_PAGE_DOWN: return 0xFF56;
            case KeyEvent.VK_LEFT: return 0xFF51;
            case KeyEvent.VK_UP: return 0xFF52;
            case KeyEvent.VK_RIGHT: return 0xFF53;
            case KeyEvent.VK_DOWN: return 0xFF54;
            case KeyEvent.VK_SHIFT: return e.getKeyLocation() == KeyEvent.KEY_LOCATION_RIGHT ? 0xFFE2 : 0xFFE1;
            case KeyEvent.VK_CONTROL: return e.getKeyLocation() == KeyEvent.KEY_LOCATION_RIGHT ? 0xFFE4 : 0xFFE3;
            case KeyEvent.VK_ALT: return 0xFFE9;
            case KeyEvent.VK_ALT_GRAPH: return 0xFE03;
            case KeyEvent.VK_META: case KeyEvent.VK_WINDOWS: return 0xFFEB;   // ⌘ / Windows = Super
            case KeyEvent.VK_CAPS_LOCK: return 0xFFE5;
            case KeyEvent.VK_CONTEXT_MENU: return 0xFF67;
            case KeyEvent.VK_PRINTSCREEN: return 0xFF61;
            default:
        }
        int kc = e.getKeyCode();
        if (kc >= KeyEvent.VK_F1 && kc <= KeyEvent.VK_F12) return 0xFFBE + (kc - KeyEvent.VK_F1);
        // con Ctrl o ⌘ premuti il carattere non è affidabile: si usa la lettera o la cifra del tasto
        if ((e.isControlDown() || e.isMetaDown()) && !e.isAltGraphDown()) {
            if (kc >= KeyEvent.VK_A && kc <= KeyEvent.VK_Z) return 'a' + (kc - KeyEvent.VK_A);
            if (kc >= KeyEvent.VK_0 && kc <= KeyEvent.VK_9) return '0' + (kc - KeyEvent.VK_0);
        }
        char ch = e.getKeyChar();
        if (ch == KeyEvent.CHAR_UNDEFINED || ch < 32 || ch == 127) {
            if (kc == KeyEvent.VK_SPACE) return 0x20;
            return 0;
        }
        return ch < 0x100 ? ch : 0x01000000 | ch;    // Latin-1 = keysym uguale, il resto = Unicode
    }
}
