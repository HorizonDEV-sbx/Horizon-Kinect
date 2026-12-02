import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Sfondo della finestra del dmg di Horizon Kinect (640 × 400 punti), nello stile di Horizon OS.
 *   java DmgBackground.java uscita.png SCALA        (SCALA 1 o 2 per gli schermi Retina)
 * Le icone stanno a (160, 210) e (480, 210): la freccia le unisce. In basso, dove il Finder scrive i
 * nomi delle icone, il viola ha una luminosità intermedia: si leggono sia le scritte nere (tema chiaro)
 * sia quelle bianche (tema scuro).
 */
public class DmgBackground {
    static final int W = 640, H = 400;

    public static void main(String[] a) throws Exception {
        int s = Integer.parseInt(a[1]);
        BufferedImage img = new BufferedImage(W * s, H * s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(s, s);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        // fondo: dal viola notte di Horizon (in alto) a un viola medio (dove ci sono i nomi delle icone)
        g.setPaint(new LinearGradientPaint(0, 0, 0, H, new float[]{0f, .45f, 1f},
                new Color[]{new Color(0x170A22), new Color(0x4A2763), new Color(0x9466B5)}));
        g.fillRect(0, 0, W, H);
        glow(g, 90, 40, 260, new Color(204, 77, 240, 90));
        glow(g, 590, 330, 300, new Color(104, 178, 247, 55));
        glow(g, 330, 230, 230, new Color(204, 77, 240, 45));

        // colline stilizzate, come lo sfondo di Horizon OS
        g.setColor(new Color(255, 255, 255, 14));
        Path2D hills = new Path2D.Double();
        hills.moveTo(0, 330);
        hills.curveTo(120, 285, 210, 300, 320, 320);
        hills.curveTo(430, 340, 520, 290, 640, 300);
        hills.lineTo(640, 400); hills.lineTo(0, 400); hills.closePath();
        g.fill(hills);
        g.setColor(new Color(255, 255, 255, 10));
        Path2D hills2 = new Path2D.Double();
        hills2.moveTo(0, 360);
        hills2.curveTo(160, 335, 300, 370, 420, 355);
        hills2.curveTo(520, 342, 580, 350, 640, 345);
        hills2.lineTo(640, 400); hills2.lineTo(0, 400); hills2.closePath();
        g.fill(hills2);

        // stelline
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 60; i++) {
            double x = r.nextDouble() * W, y = r.nextDouble() * 150, d = .6 + r.nextDouble() * 1.4;
            g.setColor(new Color(255, 255, 255, 40 + r.nextInt(110)));
            g.fill(new Ellipse2D.Double(x, y, d, d));
        }

        // titolo
        Font title = font(Font.BOLD, 26), sub = font(Font.PLAIN, 14);
        center(g, "Horizon Kinect", title, new Color(0xF3E6F7), 58);
        center(g, "Trascina l'app nella cartella Applicazioni", sub, new Color(0xD9C6E6), 84);

        // freccia tra le due icone
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{1f, 11f}, 0f));
        g.setColor(new Color(255, 255, 255, 170));
        g.draw(new Line2D.Double(246, 210, 384, 210));
        g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D head = new Path2D.Double();
        head.moveTo(380, 198); head.lineTo(394, 210); head.lineTo(380, 222);
        g.setColor(new Color(0xF3E6F7));
        g.draw(head);

        // aloni chiari dietro le icone
        for (int cx : new int[]{160, 480}) {
            g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, 205), 86,
                    new float[]{0f, 1f}, new Color[]{new Color(255, 255, 255, 34), new Color(255, 255, 255, 0)}));
            g.fill(new Ellipse2D.Double(cx - 86, 205 - 86, 172, 172));
        }
        g.dispose();
        ImageIO.write(img, "png", new File(a[0]));
    }

    static void glow(Graphics2D g, double x, double y, double rad, Color c) {
        g.setPaint(new RadialGradientPaint(new Point2D.Double(x, y), (float) rad, new float[]{0f, 1f},
                new Color[]{c, new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)}));
        g.fill(new Ellipse2D.Double(x - rad, y - rad, rad * 2, rad * 2));
    }

    static Font font(int style, int size) {
        for (String n : new String[]{"SF Pro Display", "SF Pro Text", "Helvetica Neue", "Helvetica"}) {
            Font f = new Font(n, style, size);
            if (!f.getFamily().equals(Font.DIALOG)) return f;
        }
        return new Font(Font.SANS_SERIF, style, size);
    }

    static void center(Graphics2D g, String s, Font f, Color c, int y) {
        g.setFont(f);
        g.setColor(c);
        g.drawString(s, (float) (W - g.getFontMetrics().stringWidth(s)) / 2f, y);
    }
}
