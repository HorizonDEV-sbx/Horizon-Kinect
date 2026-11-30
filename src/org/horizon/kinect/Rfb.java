package org.horizon.kinect;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Client RFB (VNC) 3.3/3.7/3.8 minimo per lo schermo virtuale di krfb-virtualmonitor.
 * Formato pixel 32 bit little endian (BGRX); codifiche ZRLE, CopyRect, Raw e DesktopSize.
 */
final class Rfb {
    interface Listener {
        void onResize(int w, int h);          // fb ricreato
        void onUpdate(int x, int y, int w, int h);
    }

    static final class AuthException extends IOException {
        AuthException(String m) { super(m); }
    }

    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private final Inflater zlib = new Inflater();
    private byte[] zbuf = new byte[1 << 16];
    int width, height;
    String name = "";
    volatile int[] fb;
    private volatile boolean closed;

    void connect(String host, int port, String password) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 6000);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(0);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 1 << 16));
        out = new BufferedOutputStream(socket.getOutputStream(), 1 << 14);

        byte[] ver = new byte[12];
        in.readFully(ver);
        String v = new String(ver, StandardCharsets.US_ASCII);
        if (!v.startsWith("RFB ")) throw new IOException("non è un server VNC");
        int minor = Integer.parseInt(v.substring(8, 11));
        minor = minor >= 8 ? 8 : minor >= 7 ? 7 : 3;
        out.write(String.format("RFB 003.%03d\n", minor).getBytes(StandardCharsets.US_ASCII));
        out.flush();

        int type;
        if (minor >= 7) {
            int n = in.readUnsignedByte();
            if (n == 0) throw new IOException(readReason());
            type = 0;
            for (int i = 0; i < n; i++) {
                int t = in.readUnsignedByte();
                if (t == 2 || (t == 1 && type == 0)) type = t;
            }
            if (type == 0) throw new IOException("sicurezza VNC non supportata");
            out.write(type);
            out.flush();
        } else {
            type = in.readInt();
            if (type == 0) throw new IOException(readReason());
        }
        if (type == 2) {
            byte[] ch = new byte[16];
            in.readFully(ch);
            out.write(Des.vncResponse(password, ch));
            out.flush();
        }
        if (type == 2 || minor >= 8) {
            int res = in.readInt();
            if (res != 0) throw new AuthException(minor >= 8 ? readReason() : "codice errato");
        }

        out.write(1);   // ClientInit: condiviso
        out.flush();
        width = in.readUnsignedShort();
        height = in.readUnsignedShort();
        in.readFully(new byte[16]);           // formato pixel del server (lo sostituiamo)
        byte[] nb = new byte[in.readInt()];
        in.readFully(nb);
        name = new String(nb, StandardCharsets.UTF_8);
        fb = new int[width * height];

        // SetPixelFormat: 32 bpp, profondità 24, little endian, colore vero, R<<16 G<<8 B
        byte[] pf = {0, 0, 0, 0, 32, 24, 0, 1, 0, (byte) 255, 0, (byte) 255, 0, (byte) 255, 16, 8, 0, 0, 0, 0};
        out.write(pf);
        // SetEncodings: ZRLE, CopyRect, Raw, DesktopSize
        int[] enc = {16, 1, 0, -223};
        byte[] se = new byte[4 + 4 * enc.length];
        se[0] = 2; se[3] = (byte) enc.length;
        for (int i = 0; i < enc.length; i++) putInt(se, 4 + 4 * i, enc[i]);
        out.write(se);
        requestUpdate(false);
    }

    private String readReason() throws IOException {
        byte[] b = new byte[in.readInt()];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static void putInt(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24); b[off + 1] = (byte) (v >>> 16); b[off + 2] = (byte) (v >>> 8); b[off + 3] = (byte) v;
    }

    synchronized void requestUpdate(boolean incremental) throws IOException {
        byte[] r = {3, (byte) (incremental ? 1 : 0), 0, 0, 0, 0,
                (byte) (width >> 8), (byte) width, (byte) (height >> 8), (byte) height};
        out.write(r);
        out.flush();
    }

    /** buttons: bit0 sinistro, bit1 centrale, bit2 destro, bit3/bit4 rotella su/giù. */
    synchronized void pointer(int buttons, int x, int y) throws IOException {
        x = Math.max(0, Math.min(width - 1, x));
        y = Math.max(0, Math.min(height - 1, y));
        out.write(new byte[]{5, (byte) buttons, (byte) (x >> 8), (byte) x, (byte) (y >> 8), (byte) y});
        out.flush();
    }

    synchronized void key(int keysym, boolean down) throws IOException {
        byte[] k = {4, (byte) (down ? 1 : 0), 0, 0, 0, 0, 0, 0};
        putInt(k, 4, keysym);
        out.write(k);
        out.flush();
    }

    void close() {
        closed = true;
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }

    /** Legge i messaggi del server finché la connessione resta aperta. */
    void loop(Listener l) throws IOException {
        while (!closed) {
            int t = in.readUnsignedByte();
            switch (t) {
                case 0: frameUpdate(l); requestUpdate(true); break;
                case 1: in.readUnsignedByte(); in.readUnsignedShort(); skip(6L * in.readUnsignedShort()); break;
                case 2: break;   // campanello
                case 3: in.readFully(new byte[3]); skip(in.readInt() & 0xFFFFFFFFL); break;
                default: throw new IOException("messaggio VNC sconosciuto: " + t);
            }
        }
    }

    private void skip(long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) { in.readUnsignedByte(); s = 1; }
            n -= s;
        }
    }

    private void frameUpdate(Listener l) throws IOException {
        in.readUnsignedByte();
        int n = in.readUnsignedShort();
        for (int i = 0; i < n; i++) {
            int x = in.readUnsignedShort(), y = in.readUnsignedShort();
            int w = in.readUnsignedShort(), h = in.readUnsignedShort();
            int enc = in.readInt();
            switch (enc) {
                case 0: raw(x, y, w, h); break;
                case 1: copyRect(x, y, w, h); break;
                case 16: zrle(x, y, w, h); break;
                case -223:
                    width = w; height = h; fb = new int[w * h];
                    l.onResize(w, h);
                    continue;
                default: throw new IOException("codifica VNC non supportata: " + enc);
            }
            l.onUpdate(x, y, w, h);
        }
    }

    private void raw(int x, int y, int w, int h) throws IOException {
        byte[] row = new byte[w * 4];
        int[] f = fb;
        for (int j = 0; j < h; j++) {
            in.readFully(row);
            int o = (y + j) * width + x;
            for (int i = 0, p = 0; i < w; i++, p += 4)
                f[o + i] = 0xFF000000 | ((row[p + 2] & 0xFF) << 16) | ((row[p + 1] & 0xFF) << 8) | (row[p] & 0xFF);
        }
    }

    private void copyRect(int x, int y, int w, int h) throws IOException {
        int sx = in.readUnsignedShort(), sy = in.readUnsignedShort();
        int[] f = fb, tmp = new int[w * h];
        for (int j = 0; j < h; j++) System.arraycopy(f, (sy + j) * width + sx, tmp, j * w, w);
        for (int j = 0; j < h; j++) System.arraycopy(tmp, j * w, f, (y + j) * width + x, w);
    }

    // ------------------------------------------------------------------ ZRLE
    private byte[] zdata = new byte[0];
    private int zpos, zlen;

    private void zrle(int x, int y, int w, int h) throws IOException {
        int len = in.readInt();
        if (zbuf.length < len) zbuf = new byte[len];
        in.readFully(zbuf, 0, len);
        zlib.setInput(zbuf, 0, len);
        // Il flusso zlib è unico per tutta la connessione: si decomprime ciò che arriva con questo rettangolo
        zlen = 0;
        try {
            while (true) {
                if (zlen == zdata.length) zdata = java.util.Arrays.copyOf(zdata, Math.max(1 << 16, zdata.length * 2));
                int got = zlib.inflate(zdata, zlen, zdata.length - zlen);
                zlen += got;
                if (got == 0 && (zlib.needsInput() || zlib.finished())) break;
            }
        } catch (DataFormatException e) {
            throw new IOException("dati ZRLE danneggiati");
        }
        zpos = 0;
        int[] f = fb, pal = new int[128];
        for (int ty = y; ty < y + h; ty += 64) {
            int th = Math.min(64, y + h - ty);
            for (int tx = x; tx < x + w; tx += 64) {
                int tw = Math.min(64, x + w - tx);
                int sub = zu8(), rle = sub & 128, ps = sub & 127;
                for (int i = 0; i < ps; i++) pal[i] = cpixel();
                if (rle == 0) {
                    if (ps == 0) {
                        for (int j = 0; j < th; j++) {
                            int o = (ty + j) * width + tx;
                            for (int i = 0; i < tw; i++) f[o + i] = cpixel();
                        }
                    } else if (ps == 1) {
                        fill(f, tx, ty, tw, th, pal[0]);
                    } else {
                        int bits = ps == 2 ? 1 : ps <= 4 ? 2 : 4, mask = (1 << bits) - 1;
                        for (int j = 0; j < th; j++) {
                            int o = (ty + j) * width + tx, b = 0, nb = 0;
                            for (int i = 0; i < tw; i++) {
                                if (nb == 0) { b = zu8(); nb = 8; }
                                nb -= bits;
                                f[o + i] = pal[(b >>> nb) & mask];
                            }
                        }
                    }
                } else {
                    int total = tw * th, k = 0;
                    while (k < total) {
                        int color, run = 1;
                        if (ps == 0) {
                            color = cpixel();
                            run = runLength();
                        } else {
                            int idx = zu8();
                            if ((idx & 128) != 0) run = runLength();
                            color = pal[idx & 127];
                        }
                        for (int e = Math.min(total, k + run); k < e; k++)
                            f[(ty + k / tw) * width + tx + k % tw] = color;
                    }
                }
            }
        }
    }

    private int runLength() throws IOException {
        int n = 1, b;
        do { b = zu8(); n += b; } while (b == 255);
        return n;
    }

    private void fill(int[] f, int x, int y, int w, int h, int c) {
        for (int j = 0; j < h; j++) {
            int o = (y + j) * width + x;
            java.util.Arrays.fill(f, o, o + w, c);
        }
    }

    private int zu8() throws IOException {
        if (zpos >= zlen) throw new EOFException("ZRLE troncato");
        return zdata[zpos++] & 0xFF;
    }

    private int cpixel() throws IOException {   // 3 byte: B, G, R
        if (zpos + 3 > zlen) throw new EOFException("ZRLE troncato");
        int c = 0xFF000000 | ((zdata[zpos + 2] & 0xFF) << 16) | ((zdata[zpos + 1] & 0xFF) << 8) | (zdata[zpos] & 0xFF);
        zpos += 3;
        return c;
    }
}
