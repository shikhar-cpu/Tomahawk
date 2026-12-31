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
 * For now it only finds the printer and asks how it is: nothing in here can print (user, 31-Dec-2026: "Don't print anything. Just add it").
 * No Android in here, so it is tested on a PC.
 */
public final class Office {
    public static int PORT = 631;
    public static final class Info {
        public final String ip; public String name = "", state = ""; public boolean accepting = true;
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
        for (String path : new String[] { "/ipp/print", "/ipp" }) {
            byte[] a = post(ip, path, question(ip, path)); Info i = a == null ? null : read(ip, a); if (i != null) return i;
        }
        return null;
    }
    static byte[] question(String ip, String path) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b);
        o.writeShort(0x0200); o.writeShort(0x000B); o.writeInt(1); o.writeByte(1);      // IPP 2.0, Get-Printer-Attributes
        put(o, 0x47, "attributes-charset", "utf-8"); put(o, 0x48, "attributes-natural-language", "en"); put(o, 0x45, "printer-uri", "ipp://" + ip + ":" + PORT + path);
        String[] want = { "printer-make-and-model", "printer-state", "printer-state-reasons", "printer-is-accepting-jobs", "document-format-supported", "media-ready" };
        for (int i = 0; i < want.length; i++) put(o, 0x44, i == 0 ? "requested-attributes" : "", want[i]);
        o.writeByte(3); return b.toByteArray();
    }
    private static void put(DataOutputStream o, int tag, String name, String v) throws IOException { byte[] n = name.getBytes("US-ASCII"), x = v.getBytes("UTF-8"); o.writeByte(tag); o.writeShort(n.length); o.write(n); o.writeShort(x.length); o.write(x); }

    static byte[] post(String ip, String path, byte[] body) throws IOException {
        Socket s = Tsc.socket();
        try {
            s.connect(new InetSocketAddress(ip, PORT), 2500); s.setSoTimeout(5000);
            ByteArrayOutputStream q = new ByteArrayOutputStream(); q.write(("POST " + path + " HTTP/1.1\r\nHost: " + ip + ":" + PORT + "\r\nContent-Type: application/ipp\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII")); q.write(body);
            s.getOutputStream().write(q.toByteArray()); s.getOutputStream().flush();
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
                else if (tag == 0x22 && v == 1) s = a[p] == 0 ? "false" : "true";
                else if ((tag == 0x35 || tag == 0x36) && v >= 4) { int k = (a[p] & 255) << 8 | a[p + 1] & 255; s = new String(a, p + 4 + k, v - 4 - k, "UTF-8"); }
                else s = new String(a, p, v, "UTF-8");
                p += v; List<String> l = all.get(name); if (l == null) all.put(name, l = new ArrayList<String>()); l.add(s);
            }
        } catch (IndexOutOfBoundsException e) { return null; } catch (java.io.UnsupportedEncodingException e) { return null; }
        if (!all.containsKey("printer-state")) return null;
        Info i = new Info(ip); i.name = one(all, "printer-make-and-model"); i.state = one(all, "printer-state"); i.accepting = !one(all, "printer-is-accepting-jobs").equals("false");
        if (all.containsKey("printer-state-reasons")) i.reasons.addAll(all.get("printer-state-reasons")); if (all.containsKey("document-format-supported")) i.formats.addAll(all.get("document-format-supported")); if (all.containsKey("media-ready")) i.paper.addAll(all.get("media-ready"));
        if (i.name.isEmpty()) i.name = "Office printer"; return i;
    }
    private static String one(Map<String, List<String>> m, String k) { List<String> l = m.get(k); return l == null ? "" : l.get(0).trim(); }

    /** Every office printer on this Wi-Fi, Epson first. Only asks for the name: nothing is printed. */
    public static List<Info> find(final String myIp) {
        final List<Info> out = Collections.synchronizedList(new ArrayList<Info>()); String net = myIp.substring(0, myIp.lastIndexOf('.') + 1); ExecutorService ex = Executors.newFixedThreadPool(48);
        for (int i = 1; i < 255; i++) {
            final String ip = net + i; if (ip.equals(myIp)) continue;
            ex.execute(new Runnable() { public void run() {
                try { Socket s = Tsc.socket(); try { s.connect(new InetSocketAddress(ip, PORT), 1200); } finally { s.close(); } Info f = ask(ip); if (f != null) out.add(f); } catch (IOException e) { }
            } });
        }
        ex.shutdown(); try { ex.awaitTermination(25, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } ex.shutdownNow();
        List<Info> l; synchronized (out) { l = new ArrayList<Info>(out); }
        Collections.sort(l, new Comparator<Info>() { public int compare(Info a, Info b) { return a.epson() != b.epson() ? (a.epson() ? -1 : 1) : a.ip.compareTo(b.ip); } });
        return l;
    }
    private Office() { }
}
