/*
 * Horizon Kinect per Mac e Windows: usa lo schermo di questo computer come secondo schermo del PC con
 * Horizon OS. Stesso protocollo dell'app Android: i PC si trovano sulla porta UDP 47800 ("HZK?"), poi
 * ci si collega al server VNC dello schermo virtuale (krfb-virtualmonitor) con il codice mostrato sul PC.
 */
package org.horizon.kinect;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DesktopApp {
    static final String VERSION = "0.2.8";
    static final String REPO = "HorizonDEV-sbx/Horizon-Kinect";
    static final int PORT = 47800;
    static final Color ACCENT = new Color(0xCC4DF0), TEXT = new Color(0xF3E6F7), SUB = new Color(0xBFA9CC),
            BG = new Color(0x120818), CARD = new Color(0x1F1229), LINE = new Color(0x3A2448);

    private final Preferences prefs = Preferences.userNodeForPackage(DesktopApp.class);
    private final Map<String, String> found = new LinkedHashMap<>();
    private JFrame frame;
    private JPanel list;
    private JComponent empty;
    private JTextArea updText;
    private JTextField host;
    private JPasswordField code;
    private Pill updButton;
    private String updateUrl;
    private volatile boolean searching = true;

    public static void main(String[] args) {
        System.setProperty("apple.awt.application.name", "Horizon Kinect");
        System.setProperty("awt.useSystemAAFontSettings", "on");
        try {   // su Mac ⌘Q nello schermo del PC va al PC, non chiude l'app
            Desktop.getDesktop().setQuitHandler((e, r) -> {
                Window w = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
                if (w instanceof DesktopViewer) r.cancelQuit(); else r.performQuit();
            });
        } catch (Exception ignored) { }
        SwingUtilities.invokeLater(() -> new DesktopApp().show());
    }

    private void show() {
        frame = new JFrame("Horizon Kinect");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        Image icon = icon();
        if (icon != null) {
            frame.setIconImage(icon);
            try { Taskbar.getTaskbar().setIconImage(icon); } catch (Exception ignored) { }
        }

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBackground(BG);
        col.setBorder(new EmptyBorder(30, 36, 30, 36));

        col.add(label("Horizon Kinect", 30, TEXT, true));
        col.add(para("Usa lo schermo di questo computer come secondo schermo del PC con Horizon OS. "
                + "Sul PC apri Horizon Kinect e premi Avvia."));

        col.add(section("PC trovati nella rete"));
        list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        list.setAlignmentX(0);
        empty = para("Cerco i PC… Controlla che i due computer siano sulla stessa rete.");
        list.add(empty);
        col.add(list);

        col.add(section("Collegati"));
        host = new JTextField(prefs.get("host", ""));
        col.add(field(host, "Indirizzo del PC (es. 192.168.1.20)"));
        col.add(Box.createVerticalStrut(10));
        code = new JPasswordField();
        code.setEchoChar((char) 0);
        col.add(field(code, "Codice mostrato sul PC (8 cifre)"));
        col.add(Box.createVerticalStrut(16));
        Pill go = new Pill("Collegati", ACCENT, Color.WHITE);
        go.addActionListener(e -> connect());
        code.addActionListener(e -> connect());
        host.addActionListener(e -> code.requestFocusInWindow());
        col.add(go);

        col.add(section("Come si usa"));
        col.add(para("Il mouse e la tastiera di questo computer comandano lo schermo del PC.\n"
                + "F11 = schermo intero   ·   chiudi la finestra = scollega"));

        col.add(section("Aggiornamenti"));
        updText = para("Versione " + VERSION + ".");
        col.add(updText);
        col.add(Box.createVerticalStrut(8));
        updButton = new Pill("Cerca aggiornamenti", CARD, TEXT);
        updButton.addActionListener(e -> {
            if (updateUrl != null) browse(updateUrl); else checkUpdate(true);
        });
        col.add(updButton);

        JScrollPane sp = new JScrollPane(col);
        sp.setBorder(null);
        sp.getViewport().setBackground(BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        frame.setContentPane(sp);
        frame.setSize(620, 760);
        frame.setMinimumSize(new Dimension(480, 480));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        new Thread(this::search, "discovery").start();
        if (System.currentTimeMillis() - prefs.getLong("upd_check", 0) > 6 * 3600 * 1000L) checkUpdate(false);
    }

    private void connect() {
        String h = host.getText().trim(), c = new String(code.getPassword()).trim();
        if (h.isEmpty()) { message("Scegli un PC o scrivi il suo indirizzo."); return; }
        if (!c.matches("[0-9]{6,8}")) { message("Scrivi il codice mostrato sul PC."); return; }
        int port = 5900;
        int colon = h.lastIndexOf(':');
        if (colon > 0) {
            try { port = Integer.parseInt(h.substring(colon + 1)); h = h.substring(0, colon); } catch (NumberFormatException ignored) { }
        }
        prefs.put("host", h + (port != 5900 ? ":" + port : ""));
        new DesktopViewer(frame, h, port, c).start();
    }

    void message(String s) {
        JOptionPane.showMessageDialog(frame, s, "Horizon Kinect", JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------ ricerca dei PC
    private void search() {
        try (DatagramSocket sock = new DatagramSocket(null)) {
            sock.setReuseAddress(true);
            sock.setBroadcast(true);
            try {
                sock.bind(new InetSocketAddress(PORT));
            } catch (SocketException e) {      // porta occupata: si ricevono solo le risposte a "HZK?"
                sock.bind(new InetSocketAddress(0));
            }
            sock.setSoTimeout(2000);
            byte[] ask = "HZK?".getBytes(StandardCharsets.US_ASCII), buf = new byte[1024];
            long last = 0;
            while (searching) {
                try {
                    if (System.currentTimeMillis() - last > 2000) {
                        for (InetAddress b : broadcasts())
                            try { sock.send(new DatagramPacket(ask, ask.length, b, PORT)); } catch (Exception ignored) { }
                        last = System.currentTimeMillis();
                    }
                    DatagramPacket pk = new DatagramPacket(buf, buf.length);
                    sock.receive(pk);
                    String s = new String(pk.getData(), 0, pk.getLength(), StandardCharsets.UTF_8);
                    if (!s.startsWith("{") || !"horizon-kinect".equals(str(s, "app"))) continue;
                    String addr = pk.getAddress().getHostAddress();
                    SwingUtilities.invokeLater(() -> addPc(addr, s));
                } catch (SocketTimeoutException ignored) {
                } catch (Exception e) {
                    Thread.sleep(1000);
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** 255.255.255.255 più il broadcast di ogni rete (su macOS il primo esce da una sola interfaccia). */
    private static java.util.List<InetAddress> broadcasts() throws Exception {
        java.util.List<InetAddress> out = new java.util.ArrayList<>();
        out.add(InetAddress.getByName("255.255.255.255"));
        for (NetworkInterface ni : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback()) continue;
            for (InterfaceAddress ia : ni.getInterfaceAddresses())
                if (ia.getBroadcast() != null && !out.contains(ia.getBroadcast())) out.add(ia.getBroadcast());
        }
        return out;
    }

    private void addPc(String addr, String json) {
        if (found.containsKey(addr)) return;
        found.put(addr, json);
        list.remove(empty);
        int port = num(json, "port", 5900);
        String target = addr + (port != 5900 ? ":" + port : "");
        String name = str(json, "name");
        Card card = new Card(name == null || name.isEmpty() ? addr : name,
                addr + "  ·  schermo " + num(json, "w", 0) + " × " + num(json, "h", 0) + "  ·  clic per scegliere");
        card.addActionListener(e -> { host.setText(target); code.requestFocusInWindow(); });
        list.add(card);
        list.add(Box.createVerticalStrut(8));
        list.revalidate();
        list.repaint();
    }

    static String str(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) return null;
        String v = m.group(1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                if (n == 'u' && i + 4 < v.length()) { sb.append((char) Integer.parseInt(v.substring(i + 1, i + 5), 16)); i += 4; }
                else sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else sb.append(ch);
        }
        return sb.toString();
    }

    static int num(String json, String key, int def) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : def;
    }

    // ------------------------------------------------------------------ aggiornamenti
    /** Asset della release per questo sistema: HorizonKinect-VERSIONE-mac.dmg / -windows-setup.exe */
    static String assetSuffix() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return os.contains("mac") ? "-mac.dmg" : os.contains("win") ? "-windows-setup.exe" : null;
    }

    private void checkUpdate(boolean manual) {
        if (manual) updText.setText("Cerco aggiornamenti…");
        new Thread(() -> {
            String best = VERSION, url = null, err = null;
            try {
                String suffix = assetSuffix();
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases?per_page=20").openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "horizon-kinect-desktop");
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                String body;
                try (InputStream in = c.getInputStream()) { body = readAll(in); }
                prefs.putLong("upd_check", System.currentTimeMillis());
                // asset ".../releases/download/TAG/HorizonKinect-VERSIONE-mac.dmg": la pagina è .../releases/tag/TAG
                // (le bozze non compaiono a chi non è il proprietario della repo)
                Matcher an = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"https://github\\.com/" + Pattern.quote(REPO)
                        + "/releases/download/([^/\"]+)/HorizonKinect-([0-9][0-9.]*)" + Pattern.quote(suffix == null ? "\u0000" : suffix) + "\"").matcher(body);
                while (an.find()) {
                    if (!newer(an.group(2), best)) continue;
                    best = an.group(2);
                    url = "https://github.com/" + REPO + "/releases/tag/" + an.group(1);
                }
            } catch (Exception e) {
                err = "Impossibile cercare aggiornamenti: controlla la connessione a internet.";
            }
            String fv = best, fu = url, fe = err;
            SwingUtilities.invokeLater(() -> {
                if (fu != null) {
                    updateUrl = fu;
                    updText.setText("È disponibile Horizon Kinect " + fv + " (hai la " + VERSION + ").");
                    updText.setForeground(TEXT);
                    updButton.set("Scarica la " + fv, ACCENT, Color.WHITE);
                } else if (manual) {
                    updText.setText(fe != null ? "Versione " + VERSION + ". " + fe : "Versione " + VERSION + ": è la più recente.");
                }
            });
        }, "update").start();
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? n(x[i]) : 0, q = i < y.length ? n(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int n(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            bo.write(buf, 0, n);
            if (bo.size() > 4 << 20) throw new java.io.IOException("risposta troppo grande");
        }
        return bo.toString("UTF-8");
    }

    private void browse(String url) {
        try { Desktop.getDesktop().browse(new URI(url)); }
        catch (Exception e) { message("Apri questa pagina nel browser:\n" + url); }
    }

    // ------------------------------------------------------------------ grafica
    static Image icon() {
        java.net.URL u = DesktopApp.class.getResource("/icon.png");
        return u == null ? null : Toolkit.getDefaultToolkit().getImage(u);
    }

    static JLabel label(String s, int size, Color c, boolean bold) {
        JLabel l = new JLabel(s);
        l.setFont(new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, size));
        l.setForeground(c);
        l.setBorder(new EmptyBorder(3, 0, 3, 0));
        l.setAlignmentX(0);
        return l;
    }

    /** Testo che va a capo da solo. */
    static JTextArea para(String s) {
        JTextArea t = new JTextArea(s);
        t.setLineWrap(true);
        t.setWrapStyleWord(true);
        t.setEditable(false);
        t.setFocusable(false);
        t.setOpaque(false);
        t.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        t.setForeground(SUB);
        t.setBorder(new EmptyBorder(3, 0, 3, 0));
        t.setAlignmentX(0);
        return t;
    }

    /** Colonna larga quanto la finestra (così il testo va a capo invece di uscire a destra). */
    static final class Column extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 32; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    static JLabel section(String s) {
        JLabel l = label(s, 14, ACCENT, true);
        l.setBorder(new EmptyBorder(22, 0, 8, 0));
        return l;
    }

    static JComponent field(JTextField f, String hint) {
        f.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        f.setForeground(TEXT);
        f.setCaretColor(TEXT);
        f.setSelectionColor(new Color(0x6A2D85));
        f.setSelectedTextColor(Color.WHITE);
        f.setOpaque(false);
        f.setBorder(new EmptyBorder(10, 18, 10, 18));
        f.setToolTipText(hint);
        JPanel box = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                RoundRectangle2D r = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 24, 24);
                g2.setColor(CARD); g2.fill(r);
                g2.setColor(f.hasFocus() ? ACCENT : LINE); g2.draw(r);
                if (f.getText().isEmpty() && (!(f instanceof JPasswordField) || ((JPasswordField) f).getPassword().length == 0)) {
                    g2.setColor(new Color(0x8E7A9B));
                    g2.setFont(f.getFont());
                    g2.drawString(hint, 18, getHeight() / 2 + g2.getFontMetrics().getAscent() / 2 - 2);
                }
                g2.dispose();
            }
        };
        box.setOpaque(false);
        box.add(f);
        box.setAlignmentX(0);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        f.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { box.repaint(); }
            @Override public void focusLost(FocusEvent e) { box.repaint(); }
        });
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { box.repaint(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { box.repaint(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { box.repaint(); }
        });
        return box;
    }

    /** Pulsante a pillola nello stile di Horizon OS. */
    static final class Pill extends JButton {
        private Color bg, fg;
        Pill(String s, Color bg, Color fg) {
            super(s);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
            setBorder(new EmptyBorder(11, 26, 11, 26));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setAlignmentX(0);
            set(s, bg, fg);
        }
        void set(String s, Color bg, Color fg) {
            this.bg = bg; this.fg = fg;
            setText(s);
            setForeground(fg);
            repaint();
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getModel().isPressed() ? bg.darker() : getModel().isRollover() ? bg.brighter() : bg);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            if (bg.equals(CARD)) { g2.setColor(LINE); g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight()); }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Riquadro di un PC trovato. */
    static final class Card extends JButton {
        Card(String title, String sub) {
            super("<html><b style='font-size:15px'>" + esc(title) + "</b><br><span style='color:#BFA9CC'>" + esc(sub) + "</span></html>");
            setHorizontalAlignment(LEFT);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setForeground(TEXT);
            setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            setBorder(new EmptyBorder(12, 20, 12, 20));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setAlignmentX(0);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getModel().isRollover() ? new Color(0x2A1838) : CARD);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 28, 28);
            g2.setColor(LINE);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 28, 28);
            g2.dispose();
            super.paintComponent(g);
        }
        static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }
    }
}
