package tools.tomahawk.print;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The A4 office printer (Epson), over the network by IPP, the way phones and PCs talk to such printers (port 631).
 * Finds the printer, asks how it is and prints (user, 2-Jan-2027: print on the Epson like on the TSC). Pages come in as PDF, JPEG or PWG raster, whichever the printer knows.
 * No Android in here, so it is tested on a PC.
 */
public final class Office {
    public static int PORT = 631;
    public static final class Info {
        public final String ip; public String path = "/ipp/print"; public int most = 1; public String name = "", state = ""; public boolean accepting = true, answers = true;      // answers false = it is there, but takes no printing from phones
       
        public final List<String> reasons = new ArrayList<String>(), formats = new ArrayList<String>(), paper = new ArrayList<String>();
        Info(String ip) { this.ip = ip; }
        public boolean epson() { return name.toLowerCase(java.util.Locale.US).contains("epson"); }
        /** What stops it now, in plain words, or "". */
        public String trouble() {
            for (String r : reasons) {
                if (r.startsWith("media-empty") || r.startsWith("media-needed")) return "The paper is empty";
                if (r.startsWith("media-jam")) return "The paper is jammed";
                if (r.startsWith("cover-open") || r.startsWith("door-open") || r.startsWith("interlock-open")) return "The printer cover is open";
                if (r.startsWith("marker-supply-empty") || r.startsWith("toner-empty")) return "The ink is empty";
                if (r.startsWith("marker-waste-full")) return "The waste ink box is full";
                if (r.startsWith("input-tray-missing")) return "The paper tray is missing";
            }
            if (state.equals("5")) return "The printer has stopped. Look at its screen"; 
            return accepting ? "" : "The printer takes no jobs now";
        }
        public String hint() { for (String r : reasons) { if (r.startsWith("marker-supply-low") || r.startsWith("toner-low")) return "The ink is low"; if (r.startsWith("media-low")) return "Only little paper is left"; } return ""; }
    }

    /** Asks the printer for its name and state. null = something else answers there. */
    public static Info ask(String ip) throws IOException {
        IOException bad = null; boolean first = SECURE.contains(ip);
        for (int k = 0; k < 2; k++) {      // the plain way, then the encrypted way: some Epsons allow only that
            if (k == 0 == first) SECURE.add(ip); else SECURE.remove(ip);
            try {
                for (String path : new String[] { "/ipp/print", "/ipp", "/Epson_IPP_Printer" }) for (int old = 0; old < 2; old++) {
                    if (old == 1) OLD.add(ip); else OLD.remove(ip);
                    byte[] a = post(ip, path, question(ip, path)); Info i = a == null ? null : read(ip, a); if (i != null) { i.path = path; return i; }
                    if (a == null || a.length < 4 || a[2] != 5 || a[3] != 3) break;      // 0503 = it wants the older IPP 1.1
                }
            } catch (Away e) { throw e; } catch (IOException e) { bad = e; }
        }
        SECURE.remove(ip); OLD.remove(ip); if (bad != null) throw bad; return null;
    }
    private static final java.util.Set<String> SECURE = Collections.synchronizedSet(new java.util.HashSet<String>()), OLD = Collections.synchronizedSet(new java.util.HashSet<String>());
    private static String uri(String ip, String path) { return (SECURE.contains(ip) ? "ipps://" : "ipp://") + ip + ":" + PORT + path; }
    private static int ver(String ip) { return OLD.contains(ip) ? 0x0101 : 0x0200; }
    /** A printer signs its own certificate, so it cannot be checked. It is still no worse than the plain way on the same network. */
    private static Socket lock(Socket s, String ip) throws IOException {
        try {
            javax.net.ssl.SSLContext c = javax.net.ssl.SSLContext.getInstance("TLS");
            c.init(null, new javax.net.ssl.TrustManager[] { new javax.net.ssl.X509TrustManager() {
                public void checkClientTrusted(java.security.cert.X509Certificate[] a, String b) { } public void checkServerTrusted(java.security.cert.X509Certificate[] a, String b) { }
                public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
            } }, null);
            javax.net.ssl.SSLSocket t = (javax.net.ssl.SSLSocket) c.getSocketFactory().createSocket(s, ip, PORT, true); t.startHandshake(); return t;
        } catch (java.security.GeneralSecurityException e) { throw new IOException("" + e.getMessage()); }
    }
    static byte[] question(String ip, String path) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b);
        o.writeShort(ver(ip)); o.writeShort(0x000B); o.writeInt(1); o.writeByte(1);      // IPP 2.0, Get-Printer-Attributes
        put(o, 0x47, "attributes-charset", "utf-8"); put(o, 0x48, "attributes-natural-language", "en"); put(o, 0x45, "printer-uri", uri(ip, path));
        String[] want = { "printer-make-and-model", "printer-state", "printer-state-reasons", "printer-is-accepting-jobs", "document-format-supported", "media-ready", "copies-supported" };
        for (int i = 0; i < want.length; i++) put(o, 0x44, i == 0 ? "requested-attributes" : "", want[i]);
        o.writeByte(3); return b.toByteArray();
    }
    private static void put(DataOutputStream o, int tag, String name, String v) throws IOException { byte[] n = name.getBytes("US-ASCII"), x = v.getBytes("UTF-8"); o.writeByte(tag); o.writeShort(n.length); o.write(n); o.writeShort(x.length); o.write(x); }

    static byte[] post(String ip, String path, byte[] body) throws IOException { return post(ip, path, body, 5000); }
    /** The printer could not be reached at all, so it is certain that nothing was sent. */
    static final class Away extends IOException { Away(String m) { super(m); } }
    static byte[] post(String ip, String path, byte[] body, int wait) throws IOException {
        Socket s = Tsc.socket();
        try {
            try { s.connect(new InetSocketAddress(ip, PORT), 2500); } catch (IOException e) { throw new Away("" + e.getMessage()); } s.setSoTimeout(wait); if (SECURE.contains(ip)) s = lock(s, ip);
            ByteArrayOutputStream q = new ByteArrayOutputStream(); q.write(("POST " + path + " HTTP/1.1\r\nHost: " + ip + ":" + PORT + "\r\nContent-Type: application/ipp\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII")); q.write(body);
            try { s.getOutputStream().write(q.toByteArray()); s.getOutputStream().flush(); } catch (IOException e) { }      // a printer that refuses early has still answered
            InputStream in = s.getInputStream(); String h; int code; int len; boolean parts;
            do { h = head(in); java.util.regex.Matcher m = java.util.regex.Pattern.compile("^HTTP/1\\.\\d (\\d{3})").matcher(h); if (!m.find()) return null; code = Integer.parseInt(m.group(1)); } while (code == 100);
            if (code != 200) return null;
            String l = h.toLowerCase(java.util.Locale.US); parts = l.contains("transfer-encoding: chunked"); java.util.regex.Matcher m = java.util.regex.Pattern.compile("content-length: *(\\d{1,7})").matcher(l); len = m.find() ? Integer.parseInt(m.group(1)) : -1;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            if (parts) for (;;) { String z = line(in).split(";")[0].trim(); int n; try { n = Integer.parseInt(z, 16); } catch (NumberFormatException e) { return null; } if (n <= 0) break; copy(in, o, n); line(in); }
            else copy(in, o, len);
            return o.toByteArray();
        } finally { try { s.close(); } catch (IOException e) { } }
    }
    private static void copy(InputStream in, ByteArrayOutputStream o, int n) throws IOException {
        byte[] b = new byte[8192]; int got = 0, k;
        while ((n < 0 || got < n) && (k = in.read(b, 0, n < 0 ? b.length : Math.min(b.length, n - got))) > 0) { o.write(b, 0, k); got += k; if (o.size() > 2000000) throw new IOException("too long"); }
        if (n >= 0 && got < n) throw new IOException("cut off");
    }
    private static String line(InputStream in) throws IOException { StringBuilder s = new StringBuilder(); int c; while ((c = in.read()) >= 0 && c != '\n') { if (c != '\r') s.append((char) c); if (s.length() > 8000) throw new IOException("too long"); } return s.toString(); }
    private static String head(InputStream in) throws IOException { StringBuilder s = new StringBuilder(); String l; while (!(l = line(in)).isEmpty()) { s.append(l).append('\n'); if (s.length() > 60000) throw new IOException("too long"); } return s.toString(); }

    static Info read(String ip, byte[] a) {
        if (a.length < 9 || (a[2] & 255) != 0 || (a[3] & 255) > 2) return null;            // not successful-ok
        Map<String, List<String>> all = new LinkedHashMap<String, List<String>>(); String name = ""; int p = 8;
        try {
            while (p < a.length) {
                int tag = a[p++] & 255; if (tag == 3) break; if (tag < 0x10) { name = ""; continue; }
                int n = (a[p] & 255) << 8 | a[p + 1] & 255; p += 2; if (n > 0) name = new String(a, p, n, "UTF-8"); p += n;
                int v = (a[p] & 255) << 8 | a[p + 1] & 255; p += 2; String s;
                if ((tag == 0x21 || tag == 0x23) && v == 4) s = "" + ((a[p] & 255) << 24 | (a[p + 1] & 255) << 16 | (a[p + 2] & 255) << 8 | a[p + 3] & 255);
                else if (tag == 0x33 && v == 8) s = "" + ((a[p + 4] & 255) << 24 | (a[p + 5] & 255) << 16 | (a[p + 6] & 255) << 8 | a[p + 7] & 255);      // a range: its upper end
                else if (tag == 0x22 && v == 1) s = a[p] == 0 ? "false" : "true";
                else if ((tag == 0x35 || tag == 0x36) && v >= 4) { int k = (a[p] & 255) << 8 | a[p + 1] & 255; s = new String(a, p + 4 + k, v - 4 - k, "UTF-8"); }
                else s = new String(a, p, v, "UTF-8");
                p += v; List<String> l = all.get(name); if (l == null) all.put(name, l = new ArrayList<String>()); l.add(s);
            }
        } catch (IndexOutOfBoundsException e) { return null; } catch (java.io.UnsupportedEncodingException e) { return null; }
        if (!all.containsKey("printer-state")) return null;
        Info i = new Info(ip); i.name = one(all, "printer-make-and-model"); i.state = one(all, "printer-state"); i.accepting = !one(all, "printer-is-accepting-jobs").equals("false");
        if (all.containsKey("printer-state-reasons")) i.reasons.addAll(all.get("printer-state-reasons")); if (all.containsKey("document-format-supported")) i.formats.addAll(all.get("document-format-supported")); try { i.most = Math.max(1, Integer.parseInt(one(all, "copies-supported"))); } catch (NumberFormatException e) { } if (all.containsKey("media-ready")) i.paper.addAll(all.get("media-ready"));
        if (i.name.isEmpty()) i.name = "Office printer"; return i;
    }
    private static String one(Map<String, List<String>> m, String k) { List<String> l = m.get(k); return l == null ? "" : l.get(0).trim(); }

    /**
     * Every office printer: the addresses that announced themselves by name, and every address in the given networks ("192.168.0."). Epson first. Nothing is printed.
     * A printer that is there but takes no printing from phones is in the list too, with answers = false.
     */
    public static List<Info> find(final String myIp, java.util.Collection<String> named, java.util.Collection<String> nets) {
        final List<Info> out = Collections.synchronizedList(new ArrayList<Info>()); ExecutorService ex = Executors.newFixedThreadPool(96);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<String>(named); for (String n : nets) for (int i = 1; i < 255; i++) all.add(n + i); all.remove(myIp);
        for (final String ip : all) ex.execute(new Runnable() { public void run() { Info f = look(ip); if (f != null) out.add(f); } });
        ex.shutdown(); try { ex.awaitTermination(60, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } ex.shutdownNow();
        List<Info> l; synchronized (out) { l = new ArrayList<Info>(out); }
        Collections.sort(l, new Comparator<Info>() { public int compare(Info a, Info b) { return a.answers != b.answers ? (a.answers ? -1 : 1) : a.epson() != b.epson() ? (a.epson() ? -1 : 1) : a.ip.compareTo(b.ip); } });
        return l;
    }
    /** 1 = open, 0 = the device is there but this port is closed, -1 = silence. */
    private static int knock(String ip, int port, int wait) {
        try { Socket s = Tsc.socket(); try { s.connect(new InetSocketAddress(ip, port), wait); return 1; } finally { s.close(); } } catch (java.net.ConnectException e) { return ("" + e.getMessage()).contains("refused") ? 0 : -1; } catch (IOException e) { return -1; }
    }
    private static Info look(String ip) {
        int a = knock(ip, PORT, 2500);
        if (a == 1) for (int k = 0; k < 2; k++) try { Info f = ask(ip); if (f != null) return f; break; } catch (IOException e) { pause(800); }      // it may be waking up
        int b = knock(ip, Tsc.PORT, 1000); if (a < 0 && b < 0) return null;
        String t = Tsc.page(ip).toLowerCase(java.util.Locale.US); boolean epson = t.contains("epson"); if (!epson && (a != 1 && b != 1 || t.contains("tsc"))) return null;
        Info f = new Info(ip); f.name = epson ? "EPSON printer" : "Other printer"; f.answers = false; return f;
    }

    // ── printing ──
    public static final String PDF = "application/pdf", JPEG = "image/jpeg", PWG = "image/pwg-raster";
    /** Makes one document in the asked format, only when it is needed. */
    public interface Source { int pages(); byte[] pdf() throws Exception; byte[] jpeg(int page) throws Exception; byte[] pwg(int page) throws Exception; }

    /** Prints on A4. True = the printer said every page is done, false = it took the job but did not confirm. */
    public static synchronized boolean print(String ip, Source d, int copies, String name) throws Exception {
        Info i = null;
        for (int k = 0; ; k++) try { i = ask(ip); break; } catch (IOException e) { if (k == 2) throw new Tsc.Trouble("The Epson does not answer. Is it on, and on the same network as this phone? If yes, press Change office printer and choose it again."); pause(1500); }      // it may be waking up
        if (i == null) throw new Tsc.Trouble("No office printer answers at " + ip);
        if (i.state.equals("5") || !i.accepting) throw new Tsc.Trouble(i.trouble() + ". Nothing was printed.");
        for (String f : new String[] { PDF, JPEG, PWG }) {
            if (!i.formats.isEmpty() && !i.formats.contains(f)) continue;
            try { return all(i, d, f, copies, name); } catch (Unknown e) { }      // it does not take this format after all: try the next
        }
        throw new Tsc.Trouble("This printer cannot print straight from the phone. It only knows: " + i.formats);
    }
    private static final class Unknown extends Exception { }
    private static boolean all(Info i, Source d, String f, int copies, String name) throws Exception {
        int n = f.equals(PDF) ? 1 : d.pages(); boolean sure = true, started = false;
        int each = n == 1 ? Math.min(copies, i.most) : 1;      // several pages: whole sets, page 1 2 3, 1 2 3
        for (int left = copies; left > 0; left -= each) for (int p = 0; p < n; p++) {
            byte[] b = f.equals(PDF) ? d.pdf() : f.equals(JPEG) ? d.jpeg(p) : d.pwg(p);
            try { sure &= one(i, b, f, Math.min(each, left), name, 60 + 30 * Math.min(each, left) * (f.equals(PDF) ? d.pages() : 1)); started = true; }
            catch (Unknown e) { if (started) throw new Tsc.Trouble("The Epson refused the next page. Check what came out.", false); throw e; }
            catch (Tsc.Trouble e) { throw new Tsc.Trouble((n > 1 ? "Page " + (p + 1) + " of " + n + ": " : "") + e.getMessage(), e.nothing && !started); }
        }
        return sure;
    }
    private static boolean one(Info i, byte[] doc, String f, int copies, String name, int seconds) throws Exception {
        byte[] a = null; boolean plain = false;
        for (int k = 0; ; k++) {
            try { a = post(i.ip, i.path, join(job(i, f, copies, name, plain), doc), 60000); }
            catch (Away e) { if (k < 3) { pause(2000); continue; } throw new Tsc.Trouble("The Epson does not answer. Nothing was printed."); }
            catch (IOException e) { throw new Tsc.Trouble("The connection was lost. Check if the page came out before printing again.", false); }
            if (a == null || a.length < 8) throw new Tsc.Trouble("The Epson refused the page. Nothing was printed.");
            int c = (a[2] & 255) << 8 | a[3] & 255;
            if (c < 0x100) break;
            if (c == 0x040A) throw new Unknown();
            if (c == 0x040B && !plain) { plain = true; continue; }
            if ((c == 0x0506 || c == 0x0507 || c == 0x0503) && k < 10) { pause(3000); continue; }      // busy with another job
            if (c >= 0x0401 && c <= 0x0403) throw new Tsc.Trouble("The Epson wants a password for printing. Nothing was printed.");
            throw new Tsc.Trouble("The Epson refused the page (" + Integer.toHexString(c) + "). Nothing was printed.");
        }
        Integer id = number(a, "job-id"); if (id == null) return false;
        long end = System.nanoTime() + seconds * 1000000000L;
        while (System.nanoTime() < end) {
            Integer st = number(a, "job-state");
            if (st != null && st == 9) return true;
            if (st != null && (st == 7 || st == 8)) throw new Tsc.Trouble("The Epson stopped this page. Look at its screen.", false);
            pause(1000);
            try {
                Info now = st != null && st == 6 || System.nanoTime() > end - seconds * 500000000L ? ask(i.ip) : null;
                if (now != null && now.state.equals("5")) throw new Tsc.Trouble(now.trouble() + ". Fix it, then see if the page comes out by itself before printing again.", false);
                a = post(i.ip, i.path, state(i, id)); if (a == null || a.length < 8 || a[2] != 0) return false;      // it already forgot the job
            } catch (IOException e) { a = new byte[0]; }      // ask again
        }
        return false;
    }
    private static void begin(DataOutputStream o, Info i, int what) throws IOException {
        o.writeShort(ver(i.ip)); o.writeShort(what); o.writeInt(1); o.writeByte(1);
        put(o, 0x47, "attributes-charset", "utf-8"); put(o, 0x48, "attributes-natural-language", "en"); put(o, 0x45, "printer-uri", uri(i.ip, i.path));
    }
    private static void whole(DataOutputStream o, String name, int v) throws IOException { o.writeByte(0x21); o.writeShort(name.length()); o.writeBytes(name); o.writeShort(4); o.writeInt(v); }
    private static byte[] job(Info i, String f, int copies, String name, boolean plain) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b); begin(o, i, 0x0002);      // Print-Job
        put(o, 0x42, "requesting-user-name", "Tomahawk Field"); put(o, 0x42, "job-name", name.length() > 60 ? name.substring(0, 60) : name); put(o, 0x49, "document-format", f);
        o.writeByte(2); if (copies > 1) whole(o, "copies", copies);
        if (!plain) { put(o, 0x44, "media", "iso_a4_210x297mm"); put(o, 0x44, "sides", "one-sided"); put(o, 0x44, "print-scaling", "fit"); }
        o.writeByte(3); return b.toByteArray();
    }
    private static byte[] state(Info i, int id) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b); begin(o, i, 0x0009);      // Get-Job-Attributes
        whole(o, "job-id", id); put(o, 0x42, "requesting-user-name", "Tomahawk Field"); put(o, 0x44, "requested-attributes", "job-state"); o.writeByte(3); return b.toByteArray();
    }
    private static byte[] join(byte[] a, byte[] b) { byte[] c = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, c, a.length, b.length); return c; }
    private static Integer number(byte[] a, String want) {
        int p = 8; try { while (p < a.length) {
            int tag = a[p++] & 255; if (tag == 3) break; if (tag < 0x10) continue;
            int n = (a[p] & 255) << 8 | a[p + 1] & 255; String s = new String(a, p + 2, n, "US-ASCII"); p += 2 + n; int v = (a[p] & 255) << 8 | a[p + 1] & 255; p += 2;
            if (s.equals(want) && v == 4) return (a[p] & 255) << 24 | (a[p + 1] & 255) << 16 | (a[p + 2] & 255) << 8 | a[p + 3] & 255; p += v;
        } } catch (Exception e) { } return null;
    }
    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    /** Gives the picture row by row, colours as 0xRRGGBB. */
    public interface Rows { void row(int y, int[] to); }
    /** One A4 colour page as PWG raster (PWG 5102.4): a fixed header, then packed rows. */
    public static byte[] pwg(int w, int h, int dpi, Rows r) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20); o.write("RaS2".getBytes("US-ASCII"));
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(1796); b.put("PwgRaster".getBytes("US-ASCII"));
        b.putInt(276, dpi).putInt(280, dpi).putInt(340, 1).putInt(352, Math.round(w * 72f / dpi)).putInt(356, Math.round(h * 72f / dpi)).putInt(372, w).putInt(376, h).putInt(384, 8).putInt(388, 24).putInt(392, w * 3).putInt(400, 19).putInt(420, 3).putInt(452, 1).putInt(456, 1).putInt(460, 1);
        b.position(1732); b.put("iso_a4_210x297mm".getBytes("US-ASCII")); o.write(b.array());
        int[] now = new int[w], next = new int[w]; r.row(0, now);
        for (int y = 0; y < h; ) {
            int same = 1; while (y + same < h && same < 256) { r.row(y + same, next); if (!java.util.Arrays.equals(now, next)) break; same++; }
            o.write(same - 1);
            for (int x = 0; x < w; ) {
                int n = 1; while (x + n < w && n < 128 && now[x + n] == now[x]) n++;
                if (n > 1 || x + 1 == w) { o.write(n - 1); dot(o, now[x]); x += n; continue; }
                n = 1; while (x + n < w && n < 128 && (x + n + 1 >= w || now[x + n] != now[x + n + 1])) n++;
                o.write(n == 1 ? 0 : 257 - n); for (int k = 0; k < n; k++) dot(o, now[x + k]); x += n;
            }
            y += same; if (y < h) { if (same == 256) r.row(y, next); int[] t = now; now = next; next = t; }
        }
        return o.toByteArray();
    }
    private static void dot(ByteArrayOutputStream o, int c) { o.write(c >> 16); o.write(c >> 8); o.write(c); }
    private Office() { }
}
