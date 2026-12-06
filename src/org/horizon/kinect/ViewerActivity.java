/*
 * Horizon Kinect (tablet): lo schermo virtuale del PC a tutto schermo, comandato con il touch.
 * Tocca = clic sinistro, tieni premuto = clic destro, trascina = trascinamento, due dita = rotella,
 * pulsante ⌨ = tastiera (i caratteri arrivano al PC come tasti VNC).
 */
package org.horizon.kinect;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ViewerActivity extends Activity implements Rfb.Listener {
    private final Rfb rfb = new Rfb(new Decoder());
    private final ExecutorService tx = Executors.newSingleThreadExecutor();   // invio di tocchi e tasti
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FbView view;
    private TextView status;
    private EditText keys;
    private Bitmap bmp;
    private final Rect dirty = new Rect();
    private volatile boolean running = true;
    private WifiManager.WifiLock wifi;

    /** JPEG con BitmapFactory; ogni thread riusa la sua bitmap. */
    private static final class Decoder implements Rfb.Jpeg {
        private final ThreadLocal<Bitmap> reuse = new ThreadLocal<>();

        @Override public void decode(byte[] d, int w, int h, int[] fb, int off, int stride) throws IOException {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = true;
            o.inSampleSize = 1;
            o.inScaled = false;
            o.inBitmap = reuse.get();
            Bitmap b = null;
            try {
                b = BitmapFactory.decodeByteArray(d, 0, d.length, o);
            } catch (IllegalArgumentException ignored) { }      // bitmap troppo piccola per questa immagine
            if (b == null && o.inBitmap != null) {
                o.inBitmap = null;
                b = BitmapFactory.decodeByteArray(d, 0, d.length, o);
            }
            if (b == null || b.getWidth() < w || b.getHeight() < h) throw new IOException("immagine JPEG non valida");
            b.getPixels(fb, off, stride, 0, 0, w, h);
            reuse.set(b);
        }
    }

    /** Wi-Fi senza risparmio energetico mentre si guarda lo schermo: le pause della radio sono scatti. */
    private void wifiFast() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29 ? 4 /* FULL_LOW_LATENCY */ : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifi = wm.createWifiLock(mode, "horizon-kinect");
            wifi.acquire();
        } catch (RuntimeException ignored) { }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        view = new FbView(this);
        root.addView(view);

        status = new TextView(this);
        status.setTextColor(MainActivity.TEXT);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        status.setGravity(Gravity.CENTER);
        status.setText("Collegamento a " + getIntent().getStringExtra("host") + "…");
        root.addView(status, new FrameLayout.LayoutParams(-1, -1));

        // tastiera: campo invisibile che riceve il testo e lo trasforma in tasti
        keys = new EditText(this);
        keys.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keys.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        keys.setAlpha(0f);
        keys.setText(" ");
        keys.setSelection(1);
        keys.addTextChangedListener(new TextWatcher() {
            String before = " ";
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) { before = s.toString(); }
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void afterTextChanged(Editable e) {
                String now = e.toString();
                if (now.equals(" ")) return;
                if (now.length() < before.length()) sendKey(0xff08);          // Backspace
                else for (int i = before.length(); i < now.length(); i++) {
                    char ch = now.charAt(i);
                    sendKey(ch == '\n' ? 0xff0d : ch < 0x100 ? ch : 0x01000000 | ch);
                }
                e.replace(0, e.length(), " ");
            }
        });
        keys.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_ENTER) { sendKey(0xff0d); return true; }
                if (code == KeyEvent.KEYCODE_DEL) { sendKey(0xff08); return true; }
                return false;
            }
        });
        root.addView(keys, new FrameLayout.LayoutParams(1, 1));

        // pillola di comandi in stile Horizon (tastiera, scollega)
        LinearLayout pillBar = new LinearLayout(this);
        pillBar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x9E4A1F5C);
        bg.setCornerRadius(dp(999));
        pillBar.setBackground(bg);
        pillBar.setPadding(dp(6), dp(4), dp(6), dp(4));
        pillBar.addView(button("⌨", new View.OnClickListener() {
            @Override public void onClick(View v) { toggleKeyboard(); }
        }));
        pillBar.addView(button("✕", new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        pillBar.setAlpha(0.85f);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        plp.setMargins(0, 0, dp(16), dp(16));
        root.addView(pillBar, plp);

        setContentView(root);
        immersive();
        wifiFast();

        final String host = getIntent().getStringExtra("host");
        final int port = getIntent().getIntExtra("port", 5900);
        final String code = getIntent().getStringExtra("code");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    rfb.connect(host, port, code);
                    ui.post(new Runnable() { @Override public void run() { onResize(rfb.width, rfb.height); status.setVisibility(View.GONE); } });
                    rfb.loop(ViewerActivity.this);
                } catch (final Rfb.AuthException e) {
                    fail("Codice errato: controlla il codice mostrato sul PC");
                } catch (final Exception e) {
                    fail(running ? "Collegamento interrotto: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) : null);
                }
            }
        }).start();
    }

    private void fail(final String msg) {
        if (msg == null) return;
        ui.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(ViewerActivity.this, msg, Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    @Override
    protected void onDestroy() {
        running = false;
        rfb.close();
        if (wifi != null && wifi.isHeld()) wifi.release();
        tx.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) immersive();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        keys.requestFocus();
        imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
    }

    private TextView button(String s, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(MainActivity.TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(48)));
        return t;
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------------ invio al PC
    private void sendPointer(final int buttons, final int x, final int y) {
        try {
            tx.execute(new Runnable() {
                @Override public void run() { try { rfb.pointer(buttons, x, y); } catch (Exception ignored) { } }
            });
        } catch (Exception ignored) { }
    }

    private void sendKey(final int keysym) {
        try {
            tx.execute(new Runnable() {
                @Override public void run() {
                    try { rfb.key(keysym, true); rfb.key(keysym, false); } catch (Exception ignored) { }
                }
            });
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ Rfb.Listener (thread di rete)
    @Override
    public void onResize(final int w, final int h) {
        Runnable r = new Runnable() {
            @Override public void run() {
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                synchronized (dirty) { dirty.set(0, 0, w, h); }
                view.invalidate();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else ui.post(r);
    }

    @Override
    public void onUpdate(int x, int y, int w, int h) {
        synchronized (dirty) {
            if (dirty.isEmpty()) dirty.set(x, y, x + w, y + h); else dirty.union(x, y, x + w, y + h);
        }
        view.postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ vista dello schermo
    class FbView extends View {
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        final RectF dst = new RectF();
        float scale = 1, ox, oy, fit = 1;
        float zoom = 1;                  // zoom a due dita (utile sui telefoni): 1 = schermo intero
        // gesti
        float downX, downY, lastY;
        boolean dragging, longDone, multi;
        float scrollAcc;
        int twoFinger;                   // 0 da decidere, 1 zoom/spostamento, 2 rotella
        float startDist, startZoom, startCy, gfx, gfy;
        final Runnable longPress = new Runnable() {
            @Override public void run() {
                if (dragging || multi) return;
                longDone = true;
                int[] p = toFb(downX, downY);
                sendPointer(4, p[0], p[1]);
                sendPointer(0, p[0], p[1]);
                performHapticFeedback(0);
            }
        };

        FbView(Context c) { super(c); }

        @Override
        protected void onDraw(Canvas c) {
            Bitmap b = bmp;
            int[] f = rfb.fb;
            if (b == null || f == null || b.getWidth() != rfb.width || b.getHeight() != rfb.height) return;
            Rect d = new Rect();
            synchronized (dirty) { d.set(dirty); dirty.setEmpty(); }
            if (!d.isEmpty() && d.intersect(0, 0, rfb.width, rfb.height))
                b.setPixels(f, d.top * rfb.width + d.left, rfb.width, d.left, d.top, d.width(), d.height());
            fit = Math.min(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
            scale = fit * zoom;
            float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
            // centrato se più piccolo della vista, altrimenti senza bordi vuoti
            ox = bw <= getWidth() ? (getWidth() - bw) / 2 : Math.max(getWidth() - bw, Math.min(0, ox));
            oy = bh <= getHeight() ? (getHeight() - bh) / 2 : Math.max(getHeight() - bh, Math.min(0, oy));
            dst.set(ox, oy, ox + b.getWidth() * scale, oy + b.getHeight() * scale);
            c.drawBitmap(b, null, dst, paint);
        }

        int[] toFb(float x, float y) {
            return new int[]{Math.round((x - ox) / scale), Math.round((y - oy) / scale)};
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (bmp == null) return true;
            int slop = dp(10);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = e.getX(); downY = e.getY();
                    dragging = longDone = multi = false;
                    int[] p = toFb(downX, downY);
                    sendPointer(0, p[0], p[1]);              // sposta il puntatore lì
                    postDelayed(longPress, 550);
                    break;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    multi = true;
                    removeCallbacks(longPress);
                    if (dragging) {                          // un trascinamento in corso finisce qui
                        int[] p = toFb(e.getX(0), e.getY(0));
                        sendPointer(0, p[0], p[1]);
                        dragging = false;
                    }
                    float cx = (e.getX(0) + e.getX(1)) / 2, cy = (e.getY(0) + e.getY(1)) / 2;
                    lastY = startCy = cy;
                    scrollAcc = 0;
                    twoFinger = 0;
                    startDist = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                    startZoom = zoom;
                    gfx = (cx - ox) / scale;                 // punto dello schermo del PC sotto le dita
                    gfy = (cy - oy) / scale;
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (multi && e.getPointerCount() >= 2) {
                        float cx = (e.getX(0) + e.getX(1)) / 2, cy = (e.getY(0) + e.getY(1)) / 2;
                        float dist = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                        if (twoFinger == 0) {
                            if (Math.abs(dist - startDist) > dp(24)) twoFinger = 1;
                            else if (Math.abs(cy - startCy) > dp(16)) { twoFinger = 2; lastY = cy; }
                        }
                        if (twoFinger == 1) {                // pizzica = zoom, sposta le dita = scorri la vista
                            zoom = Math.max(1f, Math.min(4f, startZoom * dist / Math.max(1f, startDist)));
                            float sc = fit * zoom;
                            ox = cx - gfx * sc;
                            oy = cy - gfy * sc;
                            invalidate();
                            break;
                        }
                        if (twoFinger != 2) break;
                        float y = cy;
                        scrollAcc += y - lastY;
                        lastY = y;
                        int[] p = toFb(e.getX(0), y);
                        while (Math.abs(scrollAcc) > dp(28)) {
                            int btn = scrollAcc > 0 ? 8 : 16;      // dita in giù = contenuto in su
                            sendPointer(btn, p[0], p[1]);
                            sendPointer(0, p[0], p[1]);
                            scrollAcc -= Math.signum(scrollAcc) * dp(28);
                        }
                        break;
                    }
                    if (multi || longDone) break;
                    if (!dragging && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                        dragging = true;
                        removeCallbacks(longPress);
                        int[] p = toFb(downX, downY);
                        sendPointer(1, p[0], p[1]);           // premi dove è iniziato il trascinamento
                    }
                    if (dragging) {
                        int[] p = toFb(e.getX(), e.getY());
                        sendPointer(1, p[0], p[1]);
                    }
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    removeCallbacks(longPress);
                    int[] p = toFb(e.getX(), e.getY());
                    if (dragging) {
                        sendPointer(0, p[0], p[1]);
                    } else if (!longDone && !multi) {
                        int[] q = toFb(downX, downY);
                        sendPointer(1, q[0], q[1]);
                        sendPointer(0, q[0], q[1]);
                    }
                    dragging = false;
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longPress);
                    if (dragging) { int[] p = toFb(e.getX(), e.getY()); sendPointer(0, p[0], p[1]); }
                    dragging = false;
                    break;
            }
            return true;
        }
    }
}
