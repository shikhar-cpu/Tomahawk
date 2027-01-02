package tools.tomahawk.print;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;

/** One screen: which printer, print a PDF (chosen here or shared from WhatsApp), test label. */
public class MainActivity extends Activity {
    static final int INK = 0xFF181818, QUIET = 0xFF6E6E68, LINE = 0xFFE4E4DE, HERO = 0xFFF7A600, GOOD = 0xFF188A54, BAD = 0xFFC2331A, GROUND = 0xFFFAFAF7;
    static final int PICK = 1; static boolean away;      // away = choosing a file, coming back soon
    SharedPreferences set; LinearLayout body; boolean busy; String note = ""; int noteColor = QUIET;
    File pdf; String pdfName = ""; int pages, copies = 1; boolean toA4; float wmm, hmm; Bitmap look;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        set = getSharedPreferences("set", MODE_PRIVATE);
        final ScrollView sc = new ScrollView(this); sc.setBackgroundColor(GROUND); sc.setFillViewport(true);
        body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); int p = dp(18); body.setPadding(p, p, p, p); sc.addView(body);
        setContentView(sc);
        getWindow().setStatusBarColor(INK);
        draw();
        if (b == null) take(getIntent());
        if (ip().isEmpty()) find(false);
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); take(i); }

    String ip() { return set.getString("ip", ""); }
    String a4() { return set.getString("a4ip", ""); }
    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ── the screen ──
    void draw() {
        body.removeAllViews();
        text("Printers", 24, true, INK, 0);
        LinearLayout c = card();
        text(c, "LABEL PRINTER (4 x 6 inch)", 11, true, QUIET, 0);
        text(c, ip().isEmpty() ? "Not chosen yet" : set.getString("name", "Printer"), 18, true, INK, 4);
        if (!ip().isEmpty()) text(c, ip(), 14, false, QUIET, 0);
        if (!ip().isEmpty()) button(c, "Print a test label", true, new View.OnClickListener() { public void onClick(View v) { test(); } });
        button(c, ip().isEmpty() ? "Find the printer" : "Change printer", false, new View.OnClickListener() { public void onClick(View v) { find(true); } });
        c = card();
        text(c, "OFFICE PRINTER (A4)", 11, true, QUIET, 0);
        text(c, a4().isEmpty() ? "Not added yet" : set.getString("a4name", "Office printer"), 18, true, INK, 4);
        if (!a4().isEmpty()) { text(c, a4(), 14, false, QUIET, 0); button(c, "Print a test page", true, new View.OnClickListener() { public void onClick(View v) { testA4(); } }); button(c, "Check the connection", false, new View.OnClickListener() { public void onClick(View v) { checkA4(); } }); }
        button(c, a4().isEmpty() ? "Add the Epson" : "Change office printer", false, new View.OnClickListener() { public void onClick(View v) { findA4(); } });
        if (!note.isEmpty()) { TextView n = text(body, note, 16, true, noteColor, 14); n.setTag("note"); }

        c = card();
        if (pdf == null) {
            text(c, "Print a PDF", 18, true, INK, 0);
            text(c, "A4 goes to the Epson, labels go to the TSC. Choose a PDF here. Or open it in WhatsApp, press Share and choose Tomahawk Print.", 14, false, QUIET, 4);
            button(c, "Choose a PDF", true, new View.OnClickListener() { public void onClick(View v) { choose(); } });
        } else {
            text(c, pdfName, 17, true, INK, 0);
            text(c, pages + (pages == 1 ? " page" : " pages") + ", " + Math.round(wmm) + " x " + Math.round(hmm) + " mm" + (big() && !toA4 ? ". Made smaller to fit a 4 x 6 inch label" : ""), 14, false, big() && !toA4 ? BAD : QUIET, 2);
            text(c, "PRINT ON", 11, true, QUIET, 12); LinearLayout w = new LinearLayout(this); c.addView(w, new LinearLayout.LayoutParams(-1, -2)); where(w, "TSC\nLabel 4 x 6", false); where(w, "Epson\nA4 paper", true);
            if (look != null) {
                ImageView im = new ImageView(this); im.setImageBitmap(look); im.setAdjustViewBounds(true); im.setMaxHeight(dp(260)); im.setBackground(box(Color.WHITE, LINE, 6)); im.setPadding(dp(4), dp(4), dp(4), dp(4));
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.topMargin = dp(12); l.gravity = Gravity.CENTER_HORIZONTAL; c.addView(im, l);
            }
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(12); c.addView(r, rl);
            TextView t = new TextView(this); t.setText(toA4 ? "Copies" : pages == 1 ? "How many labels" : "Copies of each page"); t.setTextSize(16); t.setTextColor(INK); r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            step(r, "\u2212", -1); TextView n = new TextView(this); n.setText("" + copies); n.setTextSize(22); n.setTypeface(Typeface.DEFAULT_BOLD); n.setTextColor(INK); n.setGravity(Gravity.CENTER); r.addView(n, new LinearLayout.LayoutParams(dp(56), -2)); step(r, "+", 1);
            int all = pages * copies;
            button(c, "Print " + all + (toA4 ? all == 1 ? " page on the Epson" : " pages on the Epson" : all == 1 ? " label on the TSC" : " labels on the TSC"), true, new View.OnClickListener() { public void onClick(View v) { print(); } });
            button(c, "Choose another PDF", false, new View.OnClickListener() { public void onClick(View v) { choose(); } });
        }
        c = card();
        text(c, "Label roll", 18, true, INK, 0);
        button(c, "New roll: learn the label size", false, new View.OnClickListener() { public void onClick(View v) { learn(); } });
        button(c, set.getBoolean("turned", false) ? "Label direction: turned" : "Label direction: normal", false, new View.OnClickListener() { public void onClick(View v) { set.edit().putBoolean("turned", !set.getBoolean("turned", false)).apply(); draw(); } });
    }
    GradientDrawable box(int fill, int line, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setStroke(dp(1), line); g.setCornerRadius(dp(r)); return g; }
    LinearLayout card() {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); int p = dp(16); c.setPadding(p, p, p, p); c.setBackground(box(Color.WHITE, LINE, 12));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(14); body.addView(c, l); return c;
    }
    void text(String s, int size, boolean bold, int color, int top) { text(body, s, size, bold, color, top); }
    TextView text(LinearLayout in, String s, int size, boolean bold, int color, int top) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top); in.addView(t, l); return t;
    }
    TextView press(String s, boolean main, View.OnClickListener go) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(main ? 17 : 15); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(INK); t.setGravity(Gravity.CENTER); t.setMinHeight(dp(main ? 56 : 48));
        t.setPadding(dp(10), dp(6), dp(10), dp(6)); t.setBackground(box(main ? HERO : Color.WHITE, main ? HERO : LINE, 10)); t.setClickable(true); t.setFocusable(true); t.setEnabled(!busy); t.setAlpha(busy ? .5f : 1); t.setOnClickListener(go); return t;
    }
    void button(LinearLayout in, String s, boolean main, View.OnClickListener go) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(12); in.addView(press(s, main, go), l); }
    void where(LinearLayout in, String s, final boolean a4) {
        TextView t = press(s, false, new View.OnClickListener() { public void onClick(View v) { if (a4 && a4().isEmpty()) { say("Add the Epson first", BAD); return; } toA4 = a4; draw(); } });
        GradientDrawable g = box(Color.WHITE, LINE, 10); if (toA4 == a4) g.setStroke(dp(2), INK); t.setBackground(g); t.setMinHeight(dp(56)); t.setSelected(toA4 == a4);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1); l.topMargin = dp(6); if (a4) l.leftMargin = dp(8); in.addView(t, l);
    }
    void step(LinearLayout in, String s, final int d) { in.addView(press(s, false, new View.OnClickListener() { public void onClick(View v) { copies = Math.max(1, Math.min(200, copies + d)); draw(); } }), new LinearLayout.LayoutParams(dp(52), dp(52))); }
    void say(String s, int color) { note = s; noteColor = color; draw(); }

    // ── work away from the screen thread ──
    interface Job { String run() throws Exception; }
    void work(String wait, final Job j, final Runnable after) {
        if (busy) return; busy = true; FieldActivity.WORK.incrementAndGet(); say(wait, QUIET);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(new Runnable() { public void run() {
            String ok = null, bad = null;
            try { ok = j.run(); } catch (Tsc.Trouble e) { bad = e.getMessage(); } catch (OutOfMemoryError e) { bad = "This PDF is too big for the phone"; } catch (Exception e) { bad = "It did not work: " + (e.getMessage() == null ? e.toString() : e.getMessage()); }
            final String o = ok, x = bad;
            runOnUiThread(new Runnable() { public void run() {
                busy = false; FieldActivity.WORK.decrementAndGet(); if (isDestroyed()) return; getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (x != null) say(x, BAD); else { say(o, GOOD); if (after != null) after.run(); }
            } });
        } }).start();
    }

    // ── printer ──
    String myIp() { return wifi(this); }
    boolean onWifi() { return myIp() != null; }
    /** This phone's address on the Wi-Fi, or null. Printer traffic then stays on that Wi-Fi. */
    static String wifi(Context x) {
        ConnectivityManager cm = (ConnectivityManager) x.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (final Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n); LinkProperties l = cm.getLinkProperties(n);
            if (k == null || l == null || k.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !(k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || k.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
            for (LinkAddress a : l.getLinkAddresses()) if (a.getAddress() instanceof Inet4Address) {
                Tsc.bind = new Tsc.Bind() { public void to(java.net.Socket s) throws java.io.IOException { n.bindSocket(s); } }; return a.getAddress().getHostAddress();
            }
        }
        return null;
    }

    List<Tsc.Found> found;
    void find(final boolean asked) {
        if (!onWifi()) { say("Connect this phone to the Wi-Fi first", BAD); if (asked) type(); return; }
        final String me = myIp();
        work("Looking for the printer...", new Job() { public String run() { found = Tsc.find(me); return ""; } }, new Runnable() { public void run() {
            int t = 0; for (Tsc.Found f : found) if (f.tsc()) t++;
            if (!asked && t == 1) { use(found.get(0).ip, found.get(0).name); return; }
            List<String> l = new ArrayList<String>(); for (Tsc.Found f : found) l.add((f.tsc() ? f.name : "Other printer") + "\n" + f.ip); l.add("Type the address");
            new AlertDialog.Builder(MainActivity.this).setTitle(found.isEmpty() ? "No printer found on this Wi-Fi" : "Choose the label printer").setItems(l.toArray(new String[0]), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
                if (i < found.size()) use(found.get(i).ip, found.get(i).tsc() ? found.get(i).name : "Label printer"); else type();
            } }).show();
        } });
    }
    List<Office.Info> offices;
    void findA4() {
        final String me = myIp(); if (me == null) { say("Connect this phone to the Wi-Fi first", BAD); return; }
        final java.util.LinkedHashSet<String> nets = new java.util.LinkedHashSet<String>(); nets.add(net(me)); if (!ip().isEmpty()) nets.add(net(ip())); if (!a4().isEmpty()) nets.add(net(a4()));
        final boolean first = a4().isEmpty();
        work("Looking for the Epson. This takes up to a minute...", new Job() { public String run() { offices = Office.find(me, named(), nets); return ""; } }, new Runnable() { public void run() {
            int good = 0; for (Office.Info f : offices) if (f.answers && f.epson()) good++;
            if (first && good == 1) { useA4(offices.get(0)); return; }
            List<String> l = new ArrayList<String>(); for (Office.Info f : offices) l.add(f.name + "\n" + f.ip + (f.answers ? "" : ", does not answer to printing")); l.add("Type the address");
            StringBuilder w = new StringBuilder(); for (String n : nets) w.append(w.length() > 0 ? " and " : "").append(n).append("x");
            if (offices.isEmpty()) say("No office printer found. Searched " + w + ". This phone is " + me, BAD);
            new AlertDialog.Builder(MainActivity.this).setTitle(offices.isEmpty() ? "No office printer found on " + w : "Choose the office printer").setItems(l.toArray(new String[0]), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
                if (i >= offices.size()) typeA4(); else if (offices.get(i).answers) useA4(offices.get(i));
                else say(offices.get(i).name + " found at " + offices.get(i).ip + ", but it does not take printing from phones. Switch on IPP (AirPrint) in the printer's network settings.", BAD);
            } }).show();
        } });
    }
    static String net(String ip) { return ip.substring(0, ip.lastIndexOf('.') + 1); }
    /** Addresses of printers that announce themselves on the network by name (Bonjour), also outside this phone's own address range. */
    java.util.Collection<String> named() {
        final java.util.Set<String> out = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<String>()); final java.util.LinkedList<android.net.nsd.NsdServiceInfo> wait = new java.util.LinkedList<android.net.nsd.NsdServiceInfo>(); final boolean[] busy = { false };
        List<android.net.nsd.NsdManager.DiscoveryListener> on = new ArrayList<android.net.nsd.NsdManager.DiscoveryListener>(); android.net.nsd.NsdManager m = null;
        try {
            m = (android.net.nsd.NsdManager) getSystemService(NSD_SERVICE); final android.net.nsd.NsdManager n = m;
            for (String type : new String[] { "_ipp._tcp", "_ipps._tcp", "_printer._tcp", "_pdl-datastream._tcp" }) {
                android.net.nsd.NsdManager.DiscoveryListener l = new android.net.nsd.NsdManager.DiscoveryListener() {
                    public void onServiceFound(android.net.nsd.NsdServiceInfo i) { synchronized (wait) { wait.add(i); } next(n, wait, busy, out); }
                    public void onServiceLost(android.net.nsd.NsdServiceInfo i) { } public void onDiscoveryStarted(String t) { } public void onDiscoveryStopped(String t) { }
                    public void onStartDiscoveryFailed(String t, int e) { } public void onStopDiscoveryFailed(String t, int e) { }
                };
                m.discoverServices(type, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, l); on.add(l);
            }
            Thread.sleep(6000);
        } catch (Exception e) { }      // the search by address still runs
        for (android.net.nsd.NsdManager.DiscoveryListener l : on) try { m.stopServiceDiscovery(l); } catch (Exception e) { }
        synchronized (out) { return new ArrayList<String>(out); }
    }
    /** Android looks up only one name at a time. */
    static void next(final android.net.nsd.NsdManager n, final java.util.LinkedList<android.net.nsd.NsdServiceInfo> wait, final boolean[] busy, final java.util.Set<String> out) {
        android.net.nsd.NsdServiceInfo i; synchronized (wait) { if (busy[0] || wait.isEmpty()) return; busy[0] = true; i = wait.removeFirst(); }
        try {
            n.resolveService(i, new android.net.nsd.NsdManager.ResolveListener() {
                void done() { synchronized (wait) { busy[0] = false; } next(n, wait, busy, out); }
                public void onResolveFailed(android.net.nsd.NsdServiceInfo i, int e) { done(); }
                public void onServiceResolved(android.net.nsd.NsdServiceInfo i) { if (i.getHost() instanceof Inet4Address) out.add(i.getHost().getHostAddress()); done(); }
            });
        } catch (RuntimeException e) { synchronized (wait) { busy[0] = false; } }
    }
    void typeA4() {
        final EditText e = new EditText(this); e.setHint("192.168.1.60"); e.setText(a4()); e.setInputType(InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(this).setTitle("Address of the office printer").setView(e).setNegativeButton("Cancel", null).setPositiveButton("Save", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
            String s = e.getText().toString().trim(); if (s.matches("\\d{1,3}(\\.\\d{1,3}){3}")) lookA4(s, true); else say("The address looks like 192.168.1.60", BAD);
        } }).show();
    }
    void useA4(Office.Info f) { set.edit().putString("a4ip", f.ip).putString("a4name", f.name).apply(); String t = f.trouble(); if (t.isEmpty()) say("Office printer added and connected", GOOD); else say("Office printer added. " + t, BAD); }
    void checkA4() { lookA4(a4(), false); }
    void lookA4(final String ip, final boolean add) {
        if (!onWifi()) { say("Connect this phone to the Wi-Fi first", BAD); return; }
        final Office.Info[] got = new Office.Info[1];
        work("Asking the office printer...", new Job() { public String run() throws Exception {
            try { got[0] = Office.ask(ip); } catch (java.io.IOException e) { throw new Tsc.Trouble("The office printer does not answer. Is it on, and on the same Wi-Fi as this phone?"); }
            if (got[0] == null) throw new Tsc.Trouble("No office printer answers at " + ip);
            String t = got[0].trouble(); if (!add && !t.isEmpty()) throw new Tsc.Trouble(t); String h = got[0].hint(); return "Office printer is connected and ready" + (h.isEmpty() ? "" : ". " + h);
        } }, add ? new Runnable() { public void run() { useA4(got[0]); } } : null);
    }
    void type() {
        final EditText e = new EditText(this); e.setHint("192.168.1.50"); e.setText(ip()); e.setInputType(InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(this).setTitle("Address of the printer").setView(e).setNegativeButton("Cancel", null).setPositiveButton("Save", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
            String s = e.getText().toString().trim(); if (s.matches("\\d{1,3}(\\.\\d{1,3}){3}")) use(s, "Label printer"); else say("The address looks like 192.168.1.50", BAD);
        } }).show();
    }
    void use(String ip, String name) { set.edit().putString("ip", ip).putString("name", name).apply(); say("Printer saved. Print a test label now.", GOOD); }

    void run(final String wait, final String done, final int seconds, final byte[] job) {
        work(wait, new Job() { public String run() throws Exception { return Tsc.send(ip(), job, seconds) ? done : "Sent to the printer"; } }, null);
    }
    boolean ready() {
        if (ip().isEmpty()) { say("Choose the printer first", BAD); return false; }
        if (!onWifi()) { say("Connect this phone to the Wi-Fi first", BAD); return false; }
        return true;
    }
    void test() { if (ready()) try { run("Printing...", "Test label printed", 15, Tsc.test(101.6, 152.4, set.getBoolean("turned", false))); } catch (Exception e) { say("" + e, BAD); } }
    void learn() {
        if (!ready()) return;
        new AlertDialog.Builder(this).setTitle("Learn the new roll?").setMessage("The printer feeds a few empty labels to measure them.").setNegativeButton("Cancel", null).setPositiveButton("Start", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
            try { run("Measuring the labels...", "The printer knows the new roll", 20, Tsc.learnRoll()); } catch (Exception e) { say("" + e, BAD); }
        } }).show();
    }

    // ── PDF ──
    void choose() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/pdf");
        try { startActivityForResult(i, PICK); away = true; } catch (Exception e) { say("This phone cannot open files", BAD); }
    }
    @Override protected void onActivityResult(int q, int r, Intent d) { away = false; if (q == PICK && r == RESULT_OK && d != null && d.getData() != null) load(d.getData()); }
    void take(Intent i) {
        if (i == null || i.getAction() == null) return; Uri u = null;
        if (Intent.ACTION_SEND.equals(i.getAction())) u = i.getParcelableExtra(Intent.EXTRA_STREAM); else if (Intent.ACTION_VIEW.equals(i.getAction())) u = i.getData();
        if (u != null && "content".equals(u.getScheme())) load(u);
    }
    boolean big() { return wmm > 110; }
    void load(final Uri u) {
        final File f = new File(getCacheDir(), "label.pdf"); final String[] nm = { "Label" }; final Object[] got = new Object[4];
        work("Opening the PDF...", new Job() { public String run() throws Exception {
            android.database.Cursor c = getContentResolver().query(u, new String[] { android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null);
            if (c != null) try { if (c.moveToFirst() && c.getString(0) != null) nm[0] = c.getString(0); } finally { c.close(); }
            InputStream in = getContentResolver().openInputStream(u); OutputStream o = new FileOutputStream(f);
            try { byte[] b = new byte[65536]; int n; long all = 0; while ((n = in.read(b)) > 0) { all += n; if (all > 40000000) throw new Tsc.Trouble("This PDF is too big"); o.write(b, 0, n); } } finally { in.close(); o.close(); }
            PdfRenderer r = open(f);
            try { PdfRenderer.Page p = r.openPage(0); try {
                got[0] = r.getPageCount(); got[1] = p.getWidth() / 72f * 25.4f; got[2] = p.getHeight() / 72f * 25.4f;
                int w = 600, h = Math.max(1, Math.round(600f * p.getHeight() / p.getWidth())); Bitmap b = Bitmap.createBitmap(w, Math.min(h, 3000), Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); got[3] = b;
            } finally { p.close(); } } finally { r.close(); }
            return "";
        } }, new Runnable() { public void run() { pdf = f; pdfName = nm[0]; pages = (Integer) got[0]; wmm = (Float) got[1]; hmm = (Float) got[2]; look = (Bitmap) got[3]; copies = 1; toA4 = big() && !a4().isEmpty(); draw(); } });
    }
    void print() {
        if (toA4) { printA4(pdf, pdfName, copies, pages * copies + (pages * copies == 1 ? " page" : " pages") + " printed on the Epson"); return; }
        if (!ready()) return;
        final int n = copies, all = pages * n; final boolean turned = set.getBoolean("turned", false);
        work("Printing...", new Job() { public String run() throws Exception {
            return printPdf(pdf, ip(), n, turned) ? all + (all == 1 ? " label printed" : " labels printed") : "Sent to the printer";
        } }, null);
    }
    // ── the A4 printer ──
    void printA4(final File f, final String name, final int n, final String done) {
        if (a4().isEmpty()) { say("Add the Epson first", BAD); return; }
        if (!onWifi()) { say("Connect this phone to the Wi-Fi first", BAD); return; }
        final String ip = a4();
        work("Printing on the Epson...", new Job() { public String run() throws Exception {
            A4 d = new A4(f); try { return Office.print(ip, d, n, name) ? done : "Sent to the Epson. See if the paper came out."; } finally { d.close(); }
        } }, null);
    }
    /** The test page is made as a PDF, so it goes the same way as every other PDF. */
    void testA4() {
        File f = new File(getCacheDir(), "test-a4.pdf");
        try {
            android.graphics.pdf.PdfDocument d = new android.graphics.pdf.PdfDocument(); android.graphics.pdf.PdfDocument.Page p = d.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create());
            testPage(p.getCanvas(), set.getString("a4name", "Office printer")); d.finishPage(p);
            FileOutputStream o = new FileOutputStream(f); try { d.writeTo(o); } finally { o.close(); d.close(); }
        } catch (Exception e) { say("The test page could not be made: " + e.getMessage(), BAD); return; }
        printA4(f, "Tomahawk test page", 1, "Test page printed on the Epson");
    }
    static void testPage(Canvas c, String name) {
        android.graphics.Paint t = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); t.setColor(Color.BLACK); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(28); c.drawText("TOMAHAWK test page", 48, 78, t);
        t.setTypeface(Typeface.DEFAULT); t.setTextSize(14); c.drawText(name + ", A4, 210 x 297 mm", 48, 106, t); c.drawText(new java.text.SimpleDateFormat("d MMM yyyy, h:mm a", java.util.Locale.ENGLISH).format(new java.util.Date()), 48, 128, t);
        int[] k = { Color.BLACK, 0xFF00AEEF, 0xFFE0087F, 0xFFFFDD00 }; for (int i = 0; i < 4; i++) { t.setColor(k[i]); c.drawRect(48 + i * 125, 152, 48 + (i + 1) * 125, 200, t); }
        t.setColor(Color.BLACK); c.drawText("If the 4 colours are clear, the printer is ready.", 48, 230, t);
    }
    /** A PDF for the A4 printer: the file itself, or its pages as A4 pictures at 300 dpi. */
    static final class A4 implements Office.Source {
        static final int W = 2480, H = 3508; final File f; final PdfRenderer r; final int n;
        A4(File f) throws Exception { this.f = f; r = open(f); n = r.getPageCount(); }
        public int pages() { return n; }
        public byte[] pdf() throws Exception { java.io.RandomAccessFile a = new java.io.RandomAccessFile(f, "r"); try { byte[] b = new byte[(int) a.length()]; a.readFully(b); return b; } finally { a.close(); } }
        public byte[] jpeg(int i) { Bitmap b = picture(i); try { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 92, o); return o.toByteArray(); } finally { b.recycle(); } }
        public byte[] pwg(int i) throws Exception { final Bitmap b = picture(i); try { return Office.pwg(W, H, 300, new Office.Rows() { public void row(int y, int[] to) { b.getPixels(to, 0, W, 0, y, W, 1); } }); } finally { b.recycle(); } }
        /** Real size in the middle of the sheet, turned when it is wide, made smaller only when it does not fit. */
        Bitmap picture(int i) {
            PdfRenderer.Page p = r.openPage(i);
            try {
                Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); p.render(b, null, place(p.getWidth(), p.getHeight()), PdfRenderer.Page.RENDER_MODE_FOR_PRINT); return b;
            } finally { p.close(); }
        }
        static Matrix place(int w, int h) {
            boolean wide = w > h; float a = wide ? h : w, b = wide ? w : h, k = Math.min(300 / 72f, Math.min(W / a, H / b)); Matrix m = new Matrix();
            if (wide) { m.postRotate(90); m.postTranslate(h, 0); } m.postScale(k, k); m.postTranslate((W - a * k) / 2, (H - b * k) / 2); return m;
        }
        void close() { r.close(); }
    }
    static PdfRenderer open(File f) throws Exception {
        try { return new PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)); } catch (SecurityException e) { throw new Tsc.Trouble("This PDF has a password"); } catch (java.io.IOException e) { throw new Tsc.Trouble("This file is not a proper PDF"); }
    }
    /** One page at a time, so a long PDF does not fill the phone's memory. True = the printer confirmed every page. */
    static synchronized boolean printPdf(File f, String ip, int copies, boolean turned) throws Exception {
        boolean sure = true; PdfRenderer r = open(f); int all = r.getPageCount();
        try { for (int i = 0; i < all; i++) {
            List<Tsc.Page> one = new ArrayList<Tsc.Page>(); one.add(dots(r, i));
            try { sure &= Tsc.send(ip, Tsc.job(one, copies, turned), 20 + 3 * copies); } catch (Tsc.Trouble e) { throw new Tsc.Trouble((all > 1 ? "Page " + (i + 1) + " of " + all + ": " : "") + e.getMessage(), e.nothing && i == 0); }
        } } finally { r.close(); }
        return sure;
    }
    static Tsc.Page dots(PdfRenderer r, int i) {
        PdfRenderer.Page p = r.openPage(i);
        try {
            float k = Tsc.DOTS * 25.4f / 72, w = p.getWidth() * k, h = p.getHeight() * k;
            if (w > 110 * Tsc.DOTS) k *= Math.min(101.6f * Tsc.DOTS / w, 152.4f * Tsc.DOTS / h);
            Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(p.getWidth() * k)), Math.max(1, Math.round(p.getHeight() * k)), Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE);
            Matrix m = new Matrix(); m.setScale(k, k); p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            Tsc.Page o = toDots(b); b.recycle(); return o;
        } finally { p.close(); }
    }
    static Tsc.Page toDots(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(); Tsc.Page o = new Tsc.Page(w, h); int[] row = new int[w];
        for (int y = 0; y < h; y++) { b.getPixels(row, 0, w, 0, y, w, 1); for (int x = 0; x < w; x++) { int c = row[x]; if (((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114 < 160000) o.black(x, y); } }
        return o;
    }
}
