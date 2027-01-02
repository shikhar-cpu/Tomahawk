package tools.tomahawk.print;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Talks to the TSC DA220 over the network (port 9100, TSPL language). No Android in here, so it is tested on a PC. */
public final class Tsc {
    public static int PORT = 9100, WEB = 80;
    public static final int DOTS = 8;                    // 203 dpi = 8 dots per mm
    public static final int NO_ANSWER = -1, READY = 0, BUSY = 0x20;

    /** Lets the app keep printer traffic on the Wi-Fi, even when Android prefers mobile data. */
    public interface Bind { void to(Socket s) throws IOException; }
    public static volatile Bind bind;
    static Socket socket() throws IOException { Socket s = new Socket(); Bind b = bind; if (b != null) try { b.to(s); } catch (IOException e) { s.close(); throw e; } return s; }

    /** One label as dots: 1 bit each, 1 = white, 0 = black, rows filled up to whole bytes with white. */
    public static final class Page {
        public final int w, h; public final byte[] bits;
        public Page(int w, int h) { this.w = w; this.h = h; bits = new byte[(w + 7) / 8 * h]; java.util.Arrays.fill(bits, (byte) 0xFF); }
        public void black(int x, int y) { bits[y * ((w + 7) / 8) + (x >> 3)] &= ~(0x80 >> (x & 7)); }
    }

    public static byte[] job(List<Page> pages, int copies, boolean turned) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (Page p : pages) {
            text(o, String.format(Locale.US, "SIZE %.1f mm,%.1f mm\r\nDIRECTION %d,0\r\nREFERENCE 0,0\r\nCLS\r\nBITMAP 0,0,%d,%d,0,", p.w / (double) DOTS, p.h / (double) DOTS, turned ? 1 : 0, (p.w + 7) / 8, p.h));
            o.write(p.bits); text(o, "\r\nPRINT 1," + copies + "\r\n");
        }
        return o.toByteArray();
    }
    /** Uses the printer's own fonts and barcode, so it also proves the printer understands us. */
    public static byte[] test(double wmm, double hmm, boolean turned) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); int w = (int) (wmm * DOTS), h = (int) (hmm * DOTS);
        text(o, "SIZE " + wmm + " mm," + hmm + " mm\r\nDIRECTION " + (turned ? 1 : 0) + ",0\r\nREFERENCE 0,0\r\nCLS\r\nBOX 12,12," + (w - 12) + "," + (h - 12) + ",3\r\n"
            + "TEXT 32,36,\"3\",0,1,1,\"TOMAHAWK test label\"\r\nTEXT 32,76,\"2\",0,1,1,\"" + wmm + " x " + hmm + " mm\"\r\nBARCODE 32,120,\"128\",100,1,0,2,2,\"TOMAHAWK-TEST\"\r\nPRINT 1,1\r\n");
        return o.toByteArray();
    }
    /** The printer feeds a few labels and learns the label length and the gap by itself. */
    public static byte[] learnRoll() throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); text(o, "GAPDETECT\r\n"); return o.toByteArray(); }
    private static void text(OutputStream o, String s) throws IOException { o.write(s.getBytes("US-ASCII")); }

    public static String words(int s) {
        if (s == NO_ANSWER) return "";
        if ((s & 0x01) != 0) return "The printer lid is open";
        if ((s & 0x04) != 0) return "The label roll is empty";
        if ((s & 0x02) != 0) return "Labels are jammed in the printer";
        if ((s & 0x10) != 0) return "The printer is paused. Press its button once";
        if ((s & 0x80) != 0) return "The printer has a problem. Switch it off and on";
        return "";
    }

    private static Socket open(String ip) throws IOException {
        IOException last = null;
        for (int i = 0; i < 4; i++) {                    // another phone may be printing just now
            Socket s = socket();
            try { s.connect(new InetSocketAddress(ip, PORT), 3000); s.setSoTimeout(1500); return s; }
            catch (IOException e) { last = e; try { s.close(); } catch (IOException x) { } if (e instanceof SocketTimeoutException) break; pause(700); }
        }
        throw last;
    }
    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
    private static int ask(Socket s) throws IOException {
        InputStream in = s.getInputStream(); while (in.available() > 0) in.read();
        OutputStream o = s.getOutputStream(); o.write(new byte[] { 0x1B, '!', '?' }); o.flush();
        try { int b = in.read(); return b < 0 ? NO_ANSWER : b; } catch (SocketTimeoutException e) { return NO_ANSWER; }
    }
    public static int status(String ip) throws IOException { Socket s = open(ip); try { return ask(s); } finally { s.close(); } }

    /** nothing = certain that no label came out, so trying again is safe. */
    public static final class Trouble extends Exception { public final boolean nothing; public Trouble(String m) { this(m, true); } public Trouble(String m, boolean n) { super(m); nothing = n; } }

    /** Returns true when the printer itself said it is finished, false when it took the label but gave no answer. */
    public static boolean send(String ip, byte[] job, int waitSeconds) throws Trouble {
        Socket s;
        try { s = open(ip); } catch (IOException e) { throw new Trouble("The printer does not answer. Is it on, and is this phone on the same Wi-Fi?"); }
        boolean sent = false;
        try {
            int st = ask(s); String bad = words(st); if (!bad.isEmpty()) throw new Trouble(bad + ". Nothing was printed.");
            s.setSoTimeout(1500); OutputStream o = s.getOutputStream(); o.write(job); o.flush(); sent = true;
            if (st == NO_ANSWER) { pause(500); return false; }
            long end = System.nanoTime() + waitSeconds * 1000000000L; int calm = 0;
            while (System.nanoTime() < end) {
                pause(400); st = ask(s); bad = words(st);
                if (!bad.isEmpty()) throw new Trouble(bad + ". Check how many labels came out.", false);
                calm = st == READY ? calm + 1 : 0; if (calm >= 2) return true;
            }
            return false;
        } catch (IOException e) { throw new Trouble(sent ? "The connection was lost. Check if the label came out before printing again." : "The connection was lost while sending. Check the printer, then try again.", false); }
        finally { try { s.close(); } catch (IOException e) { } }
    }

    public static final class Found { public final String ip, name; Found(String i, String n) { ip = i; name = n; } public boolean tsc() { return !name.isEmpty(); } }

    /** Every printer on this Wi-Fi. Only knocks and reads the printer's own web page: sends nothing that could print. */
    public static List<Found> find(String myIp) {
        final List<Found> out = Collections.synchronizedList(new ArrayList<Found>());
        final String net = myIp.substring(0, myIp.lastIndexOf('.') + 1);
        ExecutorService ex = Executors.newFixedThreadPool(48);
        for (int i = 1; i < 255; i++) {
            final String ip = net + i; if (ip.equals(myIp)) continue;
            ex.execute(new Runnable() { public void run() {
                Socket s = null;
                try { s = socket(); s.connect(new InetSocketAddress(ip, PORT), 1200); s.close(); out.add(new Found(ip, model(ip))); } catch (IOException e) { } finally { if (s != null) try { s.close(); } catch (IOException e) { } }
            } });
        }
        ex.shutdown(); try { ex.awaitTermination(25, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } ex.shutdownNow();
        List<Found> l; synchronized (out) { l = new ArrayList<Found>(out); }
        Collections.sort(l, new java.util.Comparator<Found>() { public int compare(Found a, Found b) { return a.tsc() != b.tsc() ? (a.tsc() ? -1 : 1) : last(a.ip) - last(b.ip); } });
        return l;
    }
    private static int last(String ip) { return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1)); }
    static String model(String ip) {
        String t = page(ip); java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\bDA\\d{3}\\b").matcher(t);
        if (m.find()) return "TSC " + m.group();
        return java.util.regex.Pattern.compile("\\bTSC\\b|tscprinters").matcher(t).find() ? "TSC" : "";
    }
    /** The device's own web page with its headers, or "". */
    static String page(String ip) {
        Socket s = null;
        try {
            s = socket(); s.connect(new InetSocketAddress(ip, WEB), 1200); s.setSoTimeout(1500);
            s.getOutputStream().write(("GET / HTTP/1.0\r\nHost: " + ip + "\r\n\r\n").getBytes("US-ASCII"));
            ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n; InputStream in = s.getInputStream();
            try { while (o.size() < 60000 && (n = in.read(b)) > 0) o.write(b, 0, n); } catch (SocketTimeoutException e) { }
            return o.toString("ISO-8859-1");
        } catch (IOException e) { return ""; } finally { if (s != null) try { s.close(); } catch (IOException e) { } }
    }
    private Tsc() { }
}
