package tools.tomahawk.print;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Self-update. app.json next to the app file says the newest version and its sha256. A newer file is fetched quietly.
 * Android 12 and later: installed by itself when the app is left, once this app has updated itself one time.
 * Before that, and on older phones: one tap. Android itself refuses a file that is not signed with our key.
 */
public class Update extends BroadcastReceiver {
    static String BASE = "https://shikhar-cpu.github.io/Tomahawk/Label-Printer/";
    static final long EVERY = 60 * 60000L;
    static volatile boolean busy; static boolean asked;

    static SharedPreferences p(Context c) { return c.getSharedPreferences("update", Context.MODE_PRIVATE); }
    static File file(Context c) { return new File(c.getFilesDir(), "update.apk"); }
    static int mine(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return Integer.MAX_VALUE; } }
    static boolean ready(Context c) { return !busy && p(c).getInt("ready", 0) > mine(c) && file(c).exists(); }

    /** On opening the app: look for a newer version, at most once an hour. */
    static void look(Context x) {
        final Context c = x.getApplicationContext(); long now = System.currentTimeMillis();
        if (busy || Math.abs(now - p(c).getLong("looked", 0)) < EVERY) return;
        busy = true; p(c).edit().putLong("looked", now).apply();
        new Thread(new Runnable() { public void run() { try { fetch(c); } catch (Exception e) { p(c).edit().remove("looked").apply(); } finally { busy = false; } } }).start();
    }
    static void fetch(Context c) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); get(BASE + "app.json?t=" + System.currentTimeMillis(), o, 10000);
        JSONObject j = new JSONObject(o.toString("UTF-8")); int v = j.getInt("version");
        if (v <= mine(c)) { file(c).delete(); p(c).edit().remove("ready").apply(); return; }
        if (p(c).getInt("ready", 0) == v && file(c).exists()) return;
        p(c).edit().remove("ready").apply();
        File t = new File(c.getFilesDir(), "update.tmp"); OutputStream f = new FileOutputStream(t);
        try { get(BASE + "tomahawk-field.apk?v=" + v, f, 60000000); } finally { f.close(); }
        if (!sha(t).equalsIgnoreCase(j.getString("sha256")) || !t.renameTo(file(c))) { t.delete(); throw new IOException("file does not match"); }
        p(c).edit().putInt("ready", v).commit();
    }
    static void get(String u, OutputStream o, int max) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection(); h.setConnectTimeout(15000); h.setReadTimeout(30000); h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("answer " + h.getResponseCode());
            InputStream in = h.getInputStream(); byte[] b = new byte[32768]; int n, all = 0; while ((n = in.read(b)) > 0) { if ((all += n) > max) throw new IOException("too big"); o.write(b, 0, n); }
        } finally { h.disconnect(); }
    }
    static String sha(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256"); InputStream in = new FileInputStream(f); try { byte[] b = new byte[32768]; int n; while ((n = in.read(b)) > 0) d.update(b, 0, n); } finally { in.close(); }
        StringBuilder s = new StringBuilder(); for (byte x : d.digest()) s.append(String.format("%02x", x)); return s.toString();
    }

    /** The app was left: install without a question where Android allows it. */
    static void left(Context c) { if (Build.VERSION.SDK_INT >= 31 && ready(c) && p(c).getInt("tap", 0) != p(c).getInt("ready", 0)) install(c, true); }
    /** The app is open: ask, when this phone needs a tap. Once per opening. */
    static void offer(final Activity a) {
        if (asked || !ready(a) || (Build.VERSION.SDK_INT >= 31 && p(a).getInt("tap", 0) != p(a).getInt("ready", 0))) return; asked = true;
        new AlertDialog.Builder(a).setTitle("New version of the app").setMessage("It takes a few seconds. If Android asks, allow it and press Update.").setNegativeButton("Later", null).setPositiveButton("Update", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { install(a, false); } }).show();
    }
    static void install(Context c, boolean quiet) {
        PackageInstaller.Session s = null;
        try {
            PackageInstaller in = c.getPackageManager().getPackageInstaller(); PackageInstaller.SessionParams q = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            q.setAppPackageName(c.getPackageName());
            if (Build.VERSION.SDK_INT >= 31) PackageInstaller.SessionParams.class.getMethod("setRequireUserAction", int.class).invoke(q, 2);      // 2 = not required
            File f = file(c); s = in.openSession(in.createSession(q)); OutputStream o = s.openWrite("app", 0, f.length()); InputStream r = new FileInputStream(f);
            try { byte[] b = new byte[32768]; int n; while ((n = r.read(b)) > 0) o.write(b, 0, n); s.fsync(o); } finally { r.close(); o.close(); }
            Intent i = new Intent(c, Update.class).putExtra("quiet", quiet);
            s.commit(PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0)).getIntentSender());      // Android fills in the result, so the intent must be changeable
        } catch (Exception e) { if (s != null) s.abandon(); tap(c); }
    }
    static void tap(Context c) { p(c).edit().putInt("tap", p(c).getInt("ready", 0)).commit(); }
    @Override public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_SUCCESS) return;
        if (st != PackageInstaller.STATUS_PENDING_USER_ACTION || i.getBooleanExtra("quiet", false)) {
            tap(c); int id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) try { c.getPackageManager().getPackageInstaller().abandonSession(id); } catch (Exception e) { }
            return;                                      // asked at the next opening instead
        }
        Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
        if (ask != null) try { c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) { }
    }
}
