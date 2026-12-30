// Checks for the name rules and the time blocks. Run with build.sh test
using System; using TomahawkPcTracker;
static class Tests {
  static int bad;
  static void Is(string what, object got, object want) { if (!Equals(got, want)) { bad++; Console.WriteLine("FAIL " + what + ": got [" + got + "] want [" + want + "]"); } }
  static void N(string p, string t, string app, string detail) { string a, d; Names.Classify(p, t, out a, out d); Is(p + " | " + t, a + " / " + d, app + " / " + detail); }
  static string Show(Recorder r) { string o = ""; foreach (Seg s in r.Done) o += s.k + ":" + s.a + ":" + s.s + "-" + s.e + " "; if (r.Now != null) o += "now " + r.Now.k + ":" + r.Now.a + ":" + r.Now.s + "-" + r.Now.e; return o.Trim(); }
  static int Main() {
    N("chrome", "Customer Care Dashboard \u2014 Tomahawk - Google Chrome", "Tomahawk portal", "Customer Care Dashboard \u2014 Tomahawk");
    N("chrome", "Manage Users \u00b7 Tomahawk Operations - Google Chrome", "Tomahawk portal", "Manage Users \u00b7 Tomahawk Operations");
    N("chrome", "Tomahawk Tools | Power, Hand & Garden Tools - Google Chrome", "Tomahawk website", "Tomahawk Tools | Power, Hand & Garden Tools");
    N("chrome", "Salary letter - someone@bullet.co.in - Bullet Mail - Google Chrome", "Gmail", "");
    N("msedge", "(3) WhatsApp and 4 more pages - Personal - Microsoft\u200b Edge", "WhatsApp", "");
    N("chrome", "fever medicine - Google Search - Google Chrome", "Google Search", "");
    N("chrome", "NetBanking | HDFC Bank - Google Chrome", "Bank site", "");
    N("chrome", "New Tab - Google Chrome (Incognito)", "Private window", "");
    N("chrome", "Stock report fix - Claude - Google Chrome", "Claude", "Stock report fix - Claude");
    N("chrome", "(12) How to fix a drill - YouTube - Google Chrome - Work", "YouTube", "How to fix a drill - YouTube");
    N("chrome", "Order 9876543210 | Unicommerce - Google Chrome", "Unicommerce", "Order \u2026 | Unicommerce");
    N("chrome", "Trains today - IndiaRail Info - Google Chrome", "IndiaRail Info", "Trains today - IndiaRail Info");
    N("chrome", "Hello - Google Chrome", "Other websites", "Hello");
    N("EXCEL", "Stock list December.xlsx - Excel", "Excel", "Stock list December.xlsx");
    N("claude", "Claude", "Claude", ""); N("WindowsTerminal", "\u2733 claude", "Claude", "");
    N("explorer", "Program Manager", "Desktop", ""); N("WhatsApp.Root", "WhatsApp", "WhatsApp", ""); N("ApplicationFrameHost", "Calculator", "Calculator", "");
    N("", "", "Windows", ""); N("sometool", "x", "Sometool", "x");
    var r = new Recorder(); for (int i = 0; i <= 60; i += 5) r.Look(1000 + i, false, 0, i == 20 ? "B" : i >= 40 ? "C" : "A", "");
    Is("short look away ignored, change dated from first look", Show(r), "a:A:1000-1040 now a:C:1040-1060");
    r = new Recorder(); for (int i = 0; i <= 600; i += 5) r.Look(1000 + i, false, i > 100 ? i - 100 : 0, "Claude", "x");
    Is("idle starts at the last key press and keeps the program", Show(r), "a:Claude:1000-1100 now i:Claude:1100-1600");
    r.Look(1605, false, 0, "Claude", "x"); r.Look(1610, true, 0, "Claude", "x"); r.Look(1615, true, 0, "", "");
    Is("back, then locked", Show(r), "a:Claude:1000-1100 i:Claude:1100-1605 a:Claude:1605-1610 now l::1610-1615");
    r.Look(9000, false, 0, "A", ""); Is("sleep leaves a gap", Show(r).EndsWith("l::1610-1615 now a:A:9000-9000"), true);
    var s = new Settings(); Is("10 AM India Wednesday", s.InHours(new DateTime(2026, 12, 30, 4, 30, 0)), true); Is("Sunday", s.InHours(new DateTime(2026, 12, 27, 6, 0, 0)), false);
    Is("8 AM extra", s.InHours(new DateTime(2026, 12, 30, 2, 30, 0)), true); Is("7 PM extra", s.InHours(new DateTime(2026, 12, 30, 13, 30, 0)), true); Is("9:30 PM out", s.InHours(new DateTime(2026, 12, 30, 16, 0, 0)), false); Is("6:30 AM out", s.InHours(new DateTime(2026, 12, 30, 1, 0, 0)), false);
    Console.WriteLine(bad == 0 ? "all passed" : bad + " failed"); return bad;
  }
}
