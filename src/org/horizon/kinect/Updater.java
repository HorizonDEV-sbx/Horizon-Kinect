package org.horizon.kinect;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Aggiornamenti di Horizon Kinect dalle release GitHub (HorizonKinect-VERSIONE.apk).
 * Scarica l'APK nella cache dell'app e lo installa con PackageInstaller: Android chiede conferma
 * all'utente e accetta l'aggiornamento solo se è firmato con la stessa chiave dell'app installata.
 */
final class Updater {
    static final String REPO = "HorizonDEV-sbx/Horizon-Kinect";
    static final String PREFIX = "HorizonKinect-";
    static final String ACTION = "org.horizon.kinect.INSTALL_STATUS";

    static final class Release {
        String version, url, sha256;
        long size;
    }

    interface Progress { void onProgress(int percent); }

    /** La release più recente con un APK più nuovo di {@code current}, oppure null. */
    static Release check(String current) throws Exception {
        HttpURLConnection c = open("https://api.github.com/repos/" + REPO + "/releases?per_page=20");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        JSONArray rels;
        try (InputStream in = c.getInputStream()) { rels = new JSONArray(readAll(in)); }
        Release best = null;
        String bestV = current;
        for (int i = 0; i < rels.length(); i++) {
            JSONObject r = rels.getJSONObject(i);
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
            JSONArray as = r.optJSONArray("assets");
            for (int j = 0; as != null && j < as.length(); j++) {
                JSONObject a = as.getJSONObject(j);
                String n = a.optString("name");
                if (!n.startsWith(PREFIX) || !n.endsWith(".apk")) continue;
                String v = n.substring(PREFIX.length(), n.length() - 4);
                String url = a.optString("browser_download_url");
                if (!newer(v, bestV) || !url.startsWith("https://github.com/")) continue;
                best = new Release();
                best.version = bestV = v;
                best.url = url;
                best.size = a.optLong("size");
                String d = a.optString("digest", "");        // "sha256:..." (GitHub lo aggiunge da sé)
                best.sha256 = d.startsWith("sha256:") ? d.substring(7).toLowerCase() : null;
            }
        }
        return best;
    }

    /** Scarica l'APK e ne controlla dimensione e SHA-256. */
    static File download(Context ctx, Release r, Progress p) throws Exception {
        File dir = new File(ctx.getCacheDir(), "update");
        dir.mkdirs();
        for (File old : dir.listFiles()) old.delete();
        File f = new File(dir, PREFIX + r.version + ".apk");
        HttpURLConnection c = open(r.url);
        long total = r.size > 0 ? r.size : c.getContentLength();
        if (total > 64L << 20) throw new IOException("file troppo grande");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long got = 0;
        int lastPct = -1;
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) {
            byte[] buf = new byte[1 << 15];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                got += n;
                if (got > 64L << 20) throw new IOException("file troppo grande");
                int pct = total > 0 ? (int) (got * 100 / total) : 0;
                if (pct != lastPct && p != null) p.onProgress(lastPct = pct);
            }
        }
        if (r.size > 0 && got != r.size) { f.delete(); throw new IOException("download incompleto"); }
        if (r.sha256 != null && !r.sha256.equals(hex(md.digest()))) { f.delete(); throw new IOException("file danneggiato (SHA-256 diverso)"); }
        return f;
    }

    /** Avvia l'installazione: Android mostra la richiesta di conferma (vedi {@link Status}). */
    static void install(Context ctx, File apk) throws IOException {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(ctx.getPackageName());
        sp.setSize(apk.length());
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[1 << 15];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(ACTION).setClass(ctx, Status.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 /* FLAG_MUTABLE */ : 0);
            s.commit(PendingIntent.getBroadcast(ctx, id, i, flags).getIntentSender());
        }
    }

    /** Esito dell'installazione: apre la conferma di Android oppure spiega l'errore. */
    public static final class Status extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(ctx, "Aggiornamento non installato" + (st == PackageInstaller.STATUS_FAILURE_ABORTED ? " (annullato)"
                        : msg != null ? ": " + msg : ""), Toast.LENGTH_LONG).show();
            }
        }
    }

    // ------------------------------------------------------------------ utilità
    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "horizon-kinect");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        return c;
    }

    private static String readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            bo.write(buf, 0, n);
            if (bo.size() > 4 << 20) throw new IOException("risposta troppo grande");
        }
        return bo.toString("UTF-8");
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }
}
