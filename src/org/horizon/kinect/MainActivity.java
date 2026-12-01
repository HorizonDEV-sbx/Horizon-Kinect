/*
 * Horizon Kinect (tablet): sceglie il PC e il codice, poi apre lo schermo.
 * Trova i PC con Horizon Kinect attivo ascoltando la porta UDP 47800 e chiedendo "HZK?" in broadcast.
 */
package org.horizon.kinect;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class MainActivity extends Activity {
    static final int ACCENT = 0xFFCC4DF0, TEXT = 0xFFF3E6F7, SUB = 0xFFBFA9CC, BG = 0xFF120818,
            CARD = 0xFF1F1229, LINE = 0xFF3A2448;
    static final int PORT = 47800;

    private final Map<String, JSONObject> found = new LinkedHashMap<>();
    private LinearLayout list;
    private TextView empty;
    private EditText host, code;
    private SharedPreferences prefs;
    private volatile boolean searching;
    private DatagramSocket sock;
    private WifiManager.MulticastLock lock;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("kinect", MODE_PRIVATE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(40), dp(36), dp(40), dp(36));
        col.setBackgroundColor(BG);

        TextView title = text("Horizon Kinect", 34, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        col.addView(text("Usa questo tablet o telefono come secondo schermo del PC con Horizon OS. "
                + "Sul PC apri Horizon Kinect e premi Avvia.", 16, SUB));

        col.addView(section("PC trovati nella rete"));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        empty = text("Cerco i PC… Controlla che PC e tablet siano sulla stessa rete Wi-Fi.", 15, SUB);
        list.addView(empty);

        col.addView(section("Collegati"));
        host = field("Indirizzo del PC (es. 192.168.1.20)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(prefs.getString("host", ""));
        col.addView(host);
        code = field("Codice mostrato sul PC (8 cifre)", InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        col.addView(code);

        TextView go = text("Collegati", 18, Color.WHITE);
        go.setTypeface(Typeface.DEFAULT_BOLD);
        go.setGravity(Gravity.CENTER);
        go.setBackground(pill(ACCENT, 0));
        go.setPadding(dp(30), dp(14), dp(30), dp(14));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(18);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { connect(host.getText().toString().trim(), 5900); }
        });
        col.addView(go, glp);

        col.addView(section("Come si usa"));
        col.addView(text("Tocca = clic   ·   Tieni premuto = clic destro   ·   Trascina = sposta\n"
                + "Due dita su e giù = scorri   ·   Pizzica = zoom   ·   ⌨ = tastiera   ·   Indietro = scollega", 15, SUB));

        col.addView(section("Aggiornamenti"));
        updText = text("Versione " + version() + ".", 15, SUB);
        col.addView(updText);
        updButton = text("Cerca aggiornamenti", 16, TEXT);
        updButton.setTypeface(Typeface.DEFAULT_BOLD);
        updButton.setGravity(Gravity.CENTER);
        updButton.setBackground(pill(CARD, LINE));
        updButton.setPadding(dp(26), dp(12), dp(26), dp(12));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = dp(8);
        updButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (update != null) installUpdate(); else checkUpdate(true);
            }
        });
        col.addView(updButton, ulp);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.addView(col);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        startSearch();
        if (update == null && System.currentTimeMillis() - prefs.getLong("upd_check", 0) > 6 * 3600 * 1000L) checkUpdate(false);
    }

    @Override
    protected void onPause() {
        stopSearch();
        super.onPause();
    }

    private void connect(String h, int port) {
        String c = code.getText().toString().trim();
        if (h.isEmpty()) { Toast.makeText(this, "Scegli un PC o scrivi il suo indirizzo", Toast.LENGTH_SHORT).show(); return; }
        if (c.length() < 6 || c.length() > 8) { Toast.makeText(this, "Scrivi il codice mostrato sul PC", Toast.LENGTH_SHORT).show(); return; }
        int p = port;
        int colon = h.lastIndexOf(':');
        if (colon > 0) {
            try { p = Integer.parseInt(h.substring(colon + 1)); h = h.substring(0, colon); } catch (NumberFormatException ignored) { }
        }
        prefs.edit().putString("host", h + (p != 5900 ? ":" + p : "")).apply();
        startActivity(new Intent(this, ViewerActivity.class)
                .putExtra("host", h).putExtra("port", p).putExtra("code", c));
    }

    // ------------------------------------------------------------------ ricerca dei PC
    private void startSearch() {
        searching = true;
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null) { lock = wm.createMulticastLock("horizon-kinect"); lock.acquire(); }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    sock = new DatagramSocket(null);
                    sock.setReuseAddress(true);
                    sock.setBroadcast(true);
                    sock.bind(new InetSocketAddress(PORT));
                    sock.setSoTimeout(2000);
                } catch (Exception e) {
                    return;
                }
                byte[] ask = "HZK?".getBytes(StandardCharsets.US_ASCII);
                byte[] buf = new byte[1024];
                long last = 0;
                while (searching) {
                    try {
                        if (System.currentTimeMillis() - last > 2000) {
                            sock.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), PORT));
                            last = System.currentTimeMillis();
                        }
                        DatagramPacket pk = new DatagramPacket(buf, buf.length);
                        sock.receive(pk);
                        String s = new String(pk.getData(), 0, pk.getLength(), StandardCharsets.UTF_8);
                        if (!s.startsWith("{")) continue;
                        final JSONObject o = new JSONObject(s);
                        if (!"horizon-kinect".equals(o.optString("app"))) continue;
                        final String addr = pk.getAddress().getHostAddress();
                        o.put("addr", addr);
                        runOnUiThread(new Runnable() { @Override public void run() { addPc(addr, o); } });
                    } catch (Exception ignored) {
                    }
                }
                sock.close();
            }
        }).start();
    }

    private void stopSearch() {
        searching = false;
        if (sock != null) sock.close();
        if (lock != null && lock.isHeld()) lock.release();
    }

    private void addPc(final String addr, final JSONObject o) {
        if (found.containsKey(addr)) return;
        found.put(addr, o);
        list.removeView(empty);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pill(CARD, LINE));
        card.setPadding(dp(24), dp(16), dp(24), dp(16));
        TextView n = text(o.optString("name", addr), 19, TEXT);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(n);
        card.addView(text(addr + "  ·  schermo " + o.optInt("w") + " × " + o.optInt("h") + "  ·  tocca per scegliere", 14, SUB));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                host.setText(addr + (o.optInt("port", 5900) != 5900 ? ":" + o.optInt("port") : ""));
                code.requestFocus();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        list.addView(card, lp);
    }

    // ------------------------------------------------------------------ aggiornamenti
    private TextView updText, updButton;
    private Updater.Release update;
    private volatile boolean updBusy;

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    /** manual: l'utente ha premuto il pulsante (mostra anche "nessun aggiornamento" e gli errori). */
    private void checkUpdate(final boolean manual) {
        if (updBusy) return;
        updBusy = true;
        if (manual) updText.setText("Cerco aggiornamenti…");
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                Updater.Release r = null;
                try {
                    r = Updater.check(version());
                    prefs.edit().putLong("upd_check", System.currentTimeMillis()).apply();
                    msg = r == null ? "Versione " + version() + ": è la più recente." : null;
                } catch (Exception e) {
                    msg = "Versione " + version() + ". Impossibile cercare aggiornamenti: controlla la connessione a internet.";
                }
                final Updater.Release fr = r;
                final String fm = msg;
                runOnUiThread(new Runnable() { @Override public void run() {
                    updBusy = false;
                    if (fr != null) {
                        update = fr;
                        updText.setText("È disponibile Horizon Kinect " + fr.version + " (hai la " + version() + ").");
                        updText.setTextColor(TEXT);
                        updButton.setText("Scarica e installa " + fr.version);
                        updButton.setTextColor(Color.WHITE);
                        updButton.setBackground(pill(ACCENT, 0));
                    } else if (manual) {
                        updText.setText(fm);
                    }
                } });
            }
        }).start();
    }

    private void installUpdate() {
        if (updBusy) return;
        updBusy = true;
        final Updater.Release r = update;
        updText.setText("Scarico Horizon Kinect " + r.version + "…");
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    java.io.File apk = Updater.download(MainActivity.this, r, new Updater.Progress() {
                        @Override public void onProgress(final int pct) {
                            runOnUiThread(new Runnable() { @Override public void run() {
                                updText.setText("Scarico Horizon Kinect " + r.version + "… " + pct + "%");
                            } });
                        }
                    });
                    Updater.install(MainActivity.this, apk);
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String fe = err;
                runOnUiThread(new Runnable() { @Override public void run() {
                    updBusy = false;
                    updText.setText(fe == null ? "Conferma l'installazione nella finestra di Android."
                            : "Aggiornamento non riuscito" + (fe != null && !fe.isEmpty() ? " (" + fe + ")" : "") + ". Riprova.");
                } });
            }
        }).start();
    }

    // ------------------------------------------------------------------ grafica
    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    GradientDrawable pill(int color, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(22));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    TextView section(String s) {
        TextView t = text(s, 15, ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(26), 0, dp(10));
        return t;
    }

    EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF8E7A9B);
        e.setTextColor(TEXT);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setBackground(pill(CARD, LINE));
        e.setPadding(dp(20), dp(14), dp(20), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        e.setLayoutParams(lp);
        return e;
    }
}
