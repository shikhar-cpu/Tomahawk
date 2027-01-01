package tools.tomahawk.print;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** The Tomahawk Field pages, with one extra: they can print on the TSC (see ../../print.js for the page side). */
public class FieldActivity extends Activity {
    static final String HOST = "team.tomahawk.tools", HOME = "https://" + HOST + "/Tomahawk/Team-App/";
    static final int CAMERA = 2, FILES = 3;
    static final ExecutorService LINE = Executors.newSingleThreadExecutor();      // one label after the other
    static final java.util.concurrent.atomic.AtomicInteger WORK = new java.util.concurrent.atomic.AtomicInteger();      // labels printing now: no update then
    WebView web; PermissionRequest wants; ValueCallback<Uri[]> files; volatile boolean ours; long left;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF181818);
        web = new WebView(this); web.setBackgroundColor(0xFFF4F4F2); setContentView(web);
        WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setMediaPlaybackRequiresUserGesture(false); s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        web.addJavascriptInterface(new Bridge(), "TomahawkPrinter");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String u) {
                if (mine(Uri.parse(u))) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) { }      // calls, WhatsApp and other sites open outside
                return true;
            }
            @Override public void onPageStarted(WebView v, String u, android.graphics.Bitmap i) { ours = u != null && mine(Uri.parse(u)); }
            @Override public void onPageFinished(WebView v, String u) { CookieManager.getInstance().flush(); }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) v.loadDataWithBaseURL(null, "<meta name=viewport content='width=device-width'><body style='font:18px sans-serif;text-align:center;padding:80px 24px'><p><b>No connection</b></p><p>Check the internet, then try again.</p><p style='margin-top:32px'><a href='" + HOME + "' style='background:#F7A600;color:#181818;font-weight:bold;padding:16px 32px;border-radius:10px;text-decoration:none'>Try again</a></p>", "text/html", "utf-8", null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {      // the barcode scanner
                boolean cam = false; for (String x : r.getResources()) cam |= PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x);
                if (!cam || !mine(r.getOrigin())) { r.deny(); return; }
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { grant(r, true); return; }
                if (wants != null) wants.deny(); wants = r; requestPermissions(new String[] { Manifest.permission.CAMERA }, CAMERA);
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> c, FileChooserParams p) {
                if (files != null) files.onReceiveValue(null); files = c;
                try { startActivityForResult(p.createIntent(), FILES); return true; } catch (Exception e) { files = null; return false; }
            }
        });
        if (b == null || web.restoreState(b) == null) web.loadUrl(HOME);
    }
    static boolean mine(Uri u) { return u != null && "https".equals(u.getScheme()) && HOST.equals(u.getHost()); }
    static void grant(PermissionRequest r, boolean yes) { if (yes) r.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE }); else r.deny(); }
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] g) { if (q == CAMERA && wants != null) { grant(wants, g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED); wants = null; } }
    @Override protected void onActivityResult(int q, int r, Intent d) { if (q == FILES && files != null) { files.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r, d)); files = null; } }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else moveTaskToBack(true); }      // stays ready, so the next opening is instant
    @Override protected void onPause() { super.onPause(); web.onPause(); left = android.os.SystemClock.elapsedRealtime(); }
    @Override protected void onResume() { super.onResume(); web.onResume();
        if (left > 0 && android.os.SystemClock.elapsedRealtime() - left > 30 * 60000L && WORK.get() == 0 && HOME.equals(web.getUrl())) web.reload();      // away for long: the newest home page
        Update.offer(this); Update.look(this); }
    @Override public void onTrimMemory(int level) { super.onTrimMemory(level); if (level == TRIM_MEMORY_UI_HIDDEN && files == null && wants == null && !MainActivity.away && WORK.get() == 0) Update.left(this); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    void answer(final String id, boolean ok, boolean sure, boolean already, String message) {
        final String js;
        try { js = "window.onTomahawkPrint&&onTomahawkPrint(" + JSONObject.quote(id) + "," + new JSONObject().put("ok", ok).put("sure", sure).put("already", already).put("message", message) + ")"; } catch (org.json.JSONException e) { return; }
        runOnUiThread(new Runnable() { public void run() { if (!isDestroyed() && ours) web.evaluateJavascript(js, null); } });
    }
    /** The last 300 job names with "began" or "done". */
    static final class Jobs {
        final SharedPreferences p; Jobs(SharedPreferences p) { this.p = p; }
        String state(String job) { return p.getString("j:" + job, ""); }
        void put(String job, String state) {
            if (job == null || job.isEmpty()) return;
            List<String> l = new ArrayList<String>(Arrays.asList(p.getString("list", "").split("\n"))); l.remove(""); l.remove(job); SharedPreferences.Editor e = p.edit();
            if (state.isEmpty()) e.remove("j:" + job); else { e.putString("j:" + job, state); l.add(job); }
            while (l.size() > 300) e.remove("j:" + l.remove(0));
            StringBuilder b = new StringBuilder(); for (String x : l) b.append(x).append('\n');
            e.putString("list", b.toString()).commit();
        }
    }
    final class Bridge {
        @JavascriptInterface public String version() { return "1"; }
        @JavascriptInterface public String appVersion() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }
        @JavascriptInterface public String printer() { return ours ? getSharedPreferences("set", MODE_PRIVATE).getString("name", "") : ""; }
        @JavascriptInterface public void settings() { if (ours) startActivity(new Intent(FieldActivity.this, MainActivity.class)); }
        @JavascriptInterface public void print(final String id, final String base64, final int copies, final String job, final boolean reprint) {
            if (!ours) return; WORK.incrementAndGet();
            LINE.execute(new Runnable() { public void run() {
                File f = new File(getCacheDir(), "page-label.pdf"); SharedPreferences set = getSharedPreferences("set", MODE_PRIVATE); String ip = set.getString("ip", ""); boolean began = false; Jobs jobs = new Jobs(getSharedPreferences("jobs", MODE_PRIVATE));
                try {
                    String was = job == null || job.isEmpty() || reprint ? "" : jobs.state(job);
                    if (was.equals("done")) { answer(id, true, true, true, "Already printed"); return; }
                    if (was.equals("began")) { answer(id, false, false, false, "This label may have come out already. Check the printer before printing it again."); return; }
                    if (ip.isEmpty()) throw new Tsc.Trouble("The label printer is not set up on this phone yet. Tap the profile icon on the home page, then Printers.");
                    if (MainActivity.wifi(FieldActivity.this) == null) throw new Tsc.Trouble("This phone is not on the Wi-Fi. Nothing was printed.");
                    FileOutputStream o = new FileOutputStream(f); try { o.write(Base64.decode(base64, Base64.DEFAULT)); } finally { o.close(); }
                    began = true; if (job != null && !job.isEmpty()) jobs.put(job, "began");      // written down before printing, so a lost connection cannot print it twice
                    boolean sure = MainActivity.printPdf(f, ip, Math.max(1, Math.min(200, copies)), set.getBoolean("turned", false));
                    jobs.put(job, "done"); answer(id, true, sure, false, sure ? "Printed" : "Sent to the printer");
                } catch (Tsc.Trouble e) { if (e.nothing && began) jobs.put(job, ""); answer(id, false, e.nothing, false, e.getMessage()); }
                catch (Throwable e) { answer(id, false, false, false, "The label could not be printed: " + e.getMessage()); }
                finally { WORK.decrementAndGet(); }
            } });
        }
    }
}
