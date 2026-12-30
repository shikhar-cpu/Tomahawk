// Tomahawk PC Tracker (30-Dec-2026). Small visible Windows program for the Team Day page.
// Records which program / website is in front and for how long, idle time and lock time.
// Never records typed text, screen pictures or message contents. Mail, chat, bank and search
// pages are saved by name only. Works only inside the hours set on the Team Day page.
// Build (see build.sh): mcs, .NET Framework 4.x, no other files needed on the PC.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("Tomahawk PC Tracker")]
[assembly: AssemblyProduct("Tomahawk PC Tracker")]
[assembly: AssemblyCompany("Tomahawk Tools")]
[assembly: AssemblyVersion("1.2.0.0")]
[assembly: AssemblyFileVersion("1.2.0.0")]

namespace TomahawkPcTracker
{
    // ── Which program or website is this? Pure text work, tested in Tests.cs ──
    public static class Names
    {
        static readonly RegexOptions I = RegexOptions.IgnoreCase | RegexOptions.CultureInvariant;
        static readonly Regex BrowserEnd = new Regex("\\s[-\u2013\u2014]\\s(Google Chrome|Microsoft\u200b? ?Edge|Mozilla Firefox|Firefox|Brave|Opera|Vivaldi)(\\s[-\u2013\u2014]\\s.*)?$", I);
        static readonly HashSet<string> Browsers = new HashSet<string> { "chrome", "msedge", "firefox", "brave", "opera", "vivaldi" };
        // Saved by name only, never with a title (the Worker checks this again)
        public static readonly HashSet<string> NameOnly = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            "Gmail", "Outlook", "WhatsApp", "Telegram", "Teams", "Google Chat", "Slack", "Bank site", "Google Search", "Private window", "Password manager" };
        static readonly string[,] Sites = {
            { "InPrivate|\\(Incognito\\)|Private Browsing", "Private window" },
            { "net ?banking|internet banking|\\bhdfc|\\bicici|axis bank|kotak|onlinesbi|\\bsbi\\b|yes bank|idfc|canara bank|bank of (baroda|india)|union bank|paytm|phonepe", "Bank site" },
            { "\\S+@\\S+\\.\\S+ [-\u2013] .*Mail$|\\bGmail\\b", "Gmail" },
            { "\\bOutlook\\b", "Outlook" },
            { "\\bWhatsApp( Web| Business)?$", "WhatsApp" },
            { "\\bTelegram\\b", "Telegram" }, { "Microsoft Teams", "Teams" }, { "Google Chat", "Google Chat" }, { "[|-] Slack$", "Slack" },
            { "(^|[-\u2013\u2014|\u00b7] ?)Claude( Code)?$", "Claude" }, { "ChatGPT", "ChatGPT" }, { "Google Gemini|(^|[-\u2013\u2014] )Gemini$", "Gemini" },
            { "Google Search$", "Google Search" },
            { "YouTube( Music)?$", "YouTube" }, { "\\bFacebook$", "Facebook" }, { "\\bInstagram\\b", "Instagram" }, { "\\bNetflix\\b", "Netflix" },
            { "Hotstar", "Hotstar" }, { "Prime Video", "Prime Video" }, { "Cricbuzz", "Cricbuzz" }, { "Spotify", "Spotify" },
            { "Tomahawk Team", "Tomahawk team site" },
            { "[\u2014\u00b7] Tomahawk( ?Operations|Tools)?$|^Tomahawk Operations$", "Tomahawk portal" },
            { "Tomahawk Tools", "Tomahawk website" },
            { "Uniware|Unicommerce", "Unicommerce" }, { "Seller Central|sellercentral", "Seller Central" }, { "Flipkart Seller|seller\\.flipkart", "Flipkart seller" },
            { "Partnersbiz|Blinkit Seller", "Blinkit seller" }, { "Blinkit", "Blinkit" }, { "Instamart|Swiggy", "Swiggy" }, { "\u00b7 Shopify$", "Shopify" }, { "\\bZoho\\b", "Zoho" },
            { "Delhivery", "Delhivery" }, { "Ekart", "Ekart" }, { "Google Sheets$", "Google Sheets" }, { "Google Docs$", "Google Docs" }, { "Google Drive$", "Google Drive" },
            { "Google Meet|^Meet [-\u2013]", "Google Meet" }, { "Amazon\\.in", "Amazon.in" }, { "Flipkart\\.com", "Flipkart.com" },
            { "^(New Tab|New tab|Untitled|about:blank)$|^$", "Empty browser tab" } };
        static readonly Dictionary<string, string> Programs = new Dictionary<string, string> {
            { "excel", "Excel" }, { "winword", "Word" }, { "powerpnt", "PowerPoint" }, { "outlook", "Outlook" }, { "olk", "Outlook" }, { "hxoutlook", "Outlook" },
            { "tally", "Tally" }, { "tallyprime", "Tally" }, { "tally.erp9", "Tally" }, { "acrobat", "PDF reader" }, { "acrord32", "PDF reader" }, { "foxitpdfreader", "PDF reader" },
            { "explorer", "Windows folders" }, { "notepad", "Notepad" }, { "notepad++", "Notepad" }, { "whatsapp", "WhatsApp" }, { "whatsapp.root", "WhatsApp" }, { "telegram", "Telegram" },
            { "ms-teams", "Teams" }, { "teams", "Teams" }, { "slack", "Slack" }, { "zoom", "Zoom" }, { "anydesk", "AnyDesk" }, { "claude", "Claude" }, { "chatgpt", "ChatGPT" }, { "spotify", "Spotify" },
            { "vlc", "VLC player" }, { "mspaint", "Paint" }, { "photoshop", "Photoshop" }, { "coreldrw", "CorelDRAW" }, { "bartend", "BarTender" }, { "calculatorapp", "Calculator" },
            { "1password", "Password manager" }, { "bitwarden", "Password manager" }, { "keepass", "Password manager" }, { "keepassxc", "Password manager" } };

        static string Cut(string s, int n) { s = s.Trim(); return s.Length <= n ? s : s.Substring(0, n).Trim(); }
        public static string Clean(string t)
        {
            t = Regex.Replace(t ?? "", "[\\u0000-\\u001f\\u200b-\\u200f\\u202a-\\u202e]", " ");
            t = Regex.Replace(t, "^\\s*(\\(\\d+\\+?\\)|[^\\p{L}\\p{N}(\\[\"'#]+)\\s*", "");      // "(3) ", spinners and dots in front
            t = Regex.Replace(t, "\\S+@\\S+\\.\\S+", "");                                      // mail addresses
            t = Regex.Replace(t, "\\+?\\d[\\d ]{8,}\\d", "\u2026");                             // phone and card numbers
            return Regex.Replace(t, "\\s{2,}", " ").Trim();
        }
        public static void Classify(string process, string title, out string app, out string detail)
        {
            string p = (process ?? "").ToLowerInvariant(), raw = title ?? "";
            detail = "";
            if (Browsers.Contains(p))
            {
                string t = BrowserEnd.Replace(raw, "");
                t = Regex.Replace(t, " and \\d+ more pages?( [-\u2013] .*)?$", "", I).Trim();
                string probe = Regex.Replace(t, "^\\s*\\(\\d+\\+?\\)\\s*", "");
                if (Regex.IsMatch(raw, Sites[0, 0], I)) { app = "Private window"; return; }
                for (int i = 1; i < Sites.GetLength(0); i++)
                    if (Regex.IsMatch(probe, Sites[i, 0], I)) { app = Sites[i, 1]; detail = NameOnly.Contains(app) || app == "Empty browser tab" ? "" : Cut(Clean(t), 90); return; }
                string c = Clean(t);
                string[] parts = Regex.Split(c, "\\s[-\u2013\u2014|\u00b7:]\\s");
                string last = parts[parts.Length - 1].Trim();
                app = parts.Length > 1 && last.Length >= 2 && last.Length <= 40 ? last : "Other websites";
                detail = Cut(c, 90);
                return;
            }
            if (p == "applicationframehost") { app = Regex.IsMatch(raw, "WhatsApp", I) ? "WhatsApp" : Cut(Clean(raw), 40); if (app == "") app = "Windows"; return; }
            if (p == "windowsterminal" || p == "cmd" || p == "powershell") { app = Regex.IsMatch(raw, "claude", I) ? "Claude" : "Command window"; return; }
            if (!Programs.TryGetValue(p, out app)) app = p == "" ? "Windows" : Cut(char.ToUpper(process[0]) + process.Substring(1), 40);
            if (p == "explorer" && (raw == "" || raw == "Program Manager")) { app = "Desktop"; return; }
            if (NameOnly.Contains(app) || app == "Claude" || app == "ChatGPT") return;
            detail = Cut(Regex.Replace(Clean(raw), "\\s[-\u2013\u2014]\\s(Excel|Word|PowerPoint|Notepad|Adobe Acrobat.*|Paint)$", "", I), 90);
        }
    }

    public class Seg { public long s, e; public string k, a, t; public bool Same(string k2, string a2, string t2) { return k == k2 && a == a2 && (k != "a" || t == t2); } }

    // ── Turns one look every few seconds into blocks of time. No Windows calls here, so it can be tested ──
    public class Recorder
    {
        public const int IdleAfter = 300, Settle = 2, Gap = 60;
        public readonly List<Seg> Done = new List<Seg>();
        public Seg Now;
        string nk, na, nt; int seen; long since, last;
        public void Stop() { if (Now != null) { if (Now.e > Now.s) Done.Add(Now); Now = null; } seen = 0; last = 0; }
        public void Look(long now, bool locked, long idleSec, string app, string detail)
        {
            if (last > 0 && (now - last > Gap || now < last)) Stop();      // PC was asleep, or the clock jumped
            last = now;
            string k = locked ? "l" : idleSec >= IdleAfter ? "i" : "a", a = k == "l" ? "" : app, t = k == "a" ? detail : "";
            if (Now != null && Now.Same(k, a, t)) { seen = 0; Now.e = k == "a" ? Math.Max(Now.s, now) : now; return; }
            if (Now == null) { Now = new Seg { s = now, e = now, k = k, a = a, t = t }; return; }
            if (Now.k == k && k != "l")                                     // another program: must stay in front for 2 looks
            {
                if (seen > 0 && nk == k && na == a && nt == t) seen++; else { nk = k; na = a; nt = t; seen = 1; since = now; }
                if (seen < Settle) { Now.e = now; return; }
                Next(since, k, a, t, now); return;
            }
            Next(k == "i" ? Math.Max(Now.s, now - idleSec) : now, k, a, t, now);   // idle began at the last key or mouse move
        }
        void Next(long at, string k, string a, string t, long now)
        {
            Now.e = at;
            if (Now.e > Now.s) Done.Add(Now); else if (Now.s == at) at = Now.s;
            Now = new Seg { s = at, e = now, k = k, a = a, t = t }; seen = 0;
        }
    }

    public class Settings
    {
        public string key, name, pc, quit = ""; public int from = 570, to = 1050; public int[] days = { 1, 2, 3, 4, 5, 6 };
        public int outFrom = 420, outTo = 1260;   // the wider window the PC records (so work before/after main hours is caught)
        public static string Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Tomahawk PC Tracker");
        static string F { get { return Path.Combine(Dir, "settings.dat"); } }
        public static Settings Load()
        {
            try { return new JavaScriptSerializer().Deserialize<Settings>(Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(F), null, DataProtectionScope.CurrentUser))); }
            catch { return null; }
        }
        public void Save() { Directory.CreateDirectory(Dir); File.WriteAllBytes(F, ProtectedData.Protect(Encoding.UTF8.GetBytes(new JavaScriptSerializer().Serialize(this)), null, DataProtectionScope.CurrentUser)); }
        public static void Delete() { try { File.Delete(F); } catch { } try { File.Delete(Path.Combine(Dir, "waiting.json")); } catch { } }
        public static string Sha(string v)
        {
            using (var h = SHA256.Create()) { byte[] b = h.ComputeHash(Encoding.UTF8.GetBytes(v)); var sb = new StringBuilder(); foreach (byte x in b) sb.Append(x.ToString("x2")); return sb.ToString(); }
        }
        // The page sends the current quit-password hash on pair and on every send; keep the newest.
        public bool TakeQuit(Dictionary<string, object> r) { if (r == null || !r.ContainsKey("quit")) return false; string q = r["quit"] == null ? "" : r["quit"].ToString(); if (q == quit) return false; quit = q; return true; }
        public bool QuitOk(string pass) { return quit == "" || Settings.Sha("quit:" + pass) == quit; }
        public void Hours(Dictionary<string, object> h)
        {
            if (h == null) return;
            from = Convert.ToInt32(h["from"]); to = Convert.ToInt32(h["to"]);
            if (h.ContainsKey("out_from") && h["out_from"] != null) outFrom = Convert.ToInt32(h["out_from"]);
            if (h.ContainsKey("out_to") && h["out_to"] != null) outTo = Convert.ToInt32(h["out_to"]);
            var l = new List<int>(); foreach (object o in (System.Collections.IEnumerable)h["days"]) l.Add(Convert.ToInt32(o)); days = l.ToArray();
        }
        public bool InHours(DateTime utc)
        {
            DateTime d = utc.AddMinutes(330); int m = d.Hour * 60 + d.Minute;      // always India time
            return m >= outFrom && m < outTo && Array.IndexOf(days, (int)d.DayOfWeek) >= 0;   // record the wider window; the page splits main vs extra
        }
        public string HoursText { get { return new DateTime(2000, 1, 1).AddMinutes(from).ToString("h:mm tt") + " to " + new DateTime(2000, 1, 1).AddMinutes(to).ToString("h:mm tt"); } }
    }

    public static class Api
    {
#if TEST
        static readonly string Url = Environment.GetEnvironmentVariable("PCT_URL");
#else
        const string Url = "https://tomahawk-returns.naimuddin.workers.dev/";
#endif
        public const string Page = "https://team.tomahawk.tools/Tomahawk/Team-Day/";
        public static readonly string Version = Assembly.GetExecutingAssembly().GetName().Version.ToString(3);
        public static Dictionary<string, object> Post(string action, Dictionary<string, object> body, string key)
        {
            var js = new JavaScriptSerializer { MaxJsonLength = 8000000 };
            body["action"] = action; body["version"] = Version;
            byte[] data = Encoding.UTF8.GetBytes(js.Serialize(body));
            var q = (HttpWebRequest)WebRequest.Create(Url + "?action=" + action);
            q.Method = "POST"; q.ContentType = "application/json"; q.Timeout = 30000; q.UserAgent = "TomahawkPcTracker/" + Version;
            if (key != null) q.Headers["X-PC-Key"] = key;
            HttpWebResponse r;
            try { using (Stream s = q.GetRequestStream()) s.Write(data, 0, data.Length); r = (HttpWebResponse)q.GetResponse(); }
            catch (WebException e) { r = e.Response as HttpWebResponse; if (r == null) throw; }
            using (r) using (var rd = new StreamReader(r.GetResponseStream(), Encoding.UTF8)) return js.Deserialize<Dictionary<string, object>>(rd.ReadToEnd());
        }
        public static bool Yes(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) && v is bool && (bool)v; }
        public static string Text(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) && v != null ? v.ToString() : ""; }
        public static Dictionary<string, object> Map(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) ? v as Dictionary<string, object> : null; }
    }

    static class Win
    {
        [StructLayout(LayoutKind.Sequential)] struct LASTINPUTINFO { public uint cbSize, dwTime; }
        [DllImport("user32.dll")] static extern bool GetLastInputInfo(ref LASTINPUTINFO i);
        [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
        [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
        [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
#if TEST   // build.sh <file> test: runs without Windows, reads "idle|program|title" from a file
        static string[] Fake() { return File.ReadAllText(Environment.GetEnvironmentVariable("PCT_FAKE")).Trim().Split(new[] { '|' }, 3); }
        public static long IdleSeconds() { return long.Parse(Fake()[0]); }
        public static bool Front(out string process, out string title) { var f = Fake(); process = f[1]; title = f[2]; return true; }
#else
        public static long IdleSeconds()
        {
            var i = new LASTINPUTINFO(); i.cbSize = (uint)Marshal.SizeOf(i);
            return GetLastInputInfo(ref i) ? unchecked((uint)Environment.TickCount - i.dwTime) / 1000 : 0;
        }
        public static bool Front(out string process, out string title)
        {
            process = title = ""; IntPtr h = GetForegroundWindow(); if (h == IntPtr.Zero) return false;
            var sb = new StringBuilder(512); GetWindowText(h, sb, 512); title = sb.ToString();
            uint pid; GetWindowThreadProcessId(h, out pid);
            try { using (Process p = Process.GetProcessById((int)pid)) process = p.ProcessName; } catch { return false; }
            return true;
        }
#endif
    }

    class Tray : ApplicationContext
    {
        readonly NotifyIcon icon = new NotifyIcon(); readonly System.Windows.Forms.Timer tick = new System.Windows.Forms.Timer();
        readonly Recorder rec = new Recorder(); readonly Settings set; readonly EventWaitHandle quit; readonly SynchronizationContext ui;
        readonly ToolStripMenuItem state = new ToolStripMenuItem { Enabled = false };
        readonly object gate = new object();
        static string Waiting { get { return Path.Combine(Settings.Dir, "waiting.json"); } }
        List<Seg> queue = new List<Seg>(); bool locked, sending, updating; DateTime nextSend = DateTime.UtcNow.AddSeconds(60); string app = "Windows", detail = "";

        public Tray(Settings s, EventWaitHandle q)
        {
            set = s; quit = q; ui = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();
            try { queue = new JavaScriptSerializer().Deserialize<List<Seg>>(File.ReadAllText(Waiting)) ?? queue; } catch { }
            var m = new ContextMenuStrip();
            m.Items.Add(state); m.Items.Add(new ToolStripSeparator());
            m.Items.Add("See my day", null, delegate { try { Process.Start(Api.Page); } catch { } });
            m.Items.Add("What is recorded", null, delegate { MessageBox.Show(Notice.Text + "\n\nHours: " + set.HoursText, "Tomahawk PC Tracker"); });
            m.Items.Add("Send now", null, delegate { Send(); });
            m.Items.Add(new ToolStripSeparator());
            m.Items.Add("Quit (needs password)", null, delegate { if (AskQuit()) { rec.Stop(); Keep(); Send(); icon.Visible = false; Close(); } });
            m.Items.Add("Remove from this PC (needs password)", null, delegate {
                if (!AskQuit()) return;
                if (MessageBox.Show("Stop recording and remove the Tomahawk PC Tracker from this PC?", "Tomahawk PC Tracker", MessageBoxButtons.YesNo, MessageBoxIcon.Warning) != DialogResult.Yes) return;
                rec.Stop(); Keep(); Send(); Install.Remove(); Settings.Delete(); icon.Visible = false; Close();
            });
            icon.Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath) ?? SystemIcons.Application;
            icon.ContextMenuStrip = m; icon.Visible = true;
            SystemEvents.SessionSwitch += (o, e) => { if (e.Reason == SessionSwitchReason.SessionLock) locked = true; else if (e.Reason == SessionSwitchReason.SessionUnlock || e.Reason == SessionSwitchReason.ConsoleConnect) locked = false; Tick(); if (locked) Send(); };
            SystemEvents.SessionEnding += (o, e) => { rec.Stop(); Keep(); };
            tick.Interval = 5000; tick.Tick += (o, e) => { try { Tick(); } catch { } }; tick.Start(); Tick();
        }
        static long Unix() { return (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalSeconds; }
        void Tick()
        {
            if (quit.WaitOne(0)) { rec.Stop(); Keep(); Close(); return; }
            bool on = set.InHours(DateTime.UtcNow);
            string label = on ? "Recording for " + set.name : "Off now. Hours: " + set.HoursText;
            state.Text = label; string tip = "Tomahawk PC Tracker\n" + label; icon.Text = tip.Length > 63 ? tip.Substring(0, 63) : tip;
            if (on)
            {
                string p, t; bool lockScreen = false;
                if (Win.Front(out p, out t)) { lockScreen = p.Equals("LockApp", StringComparison.OrdinalIgnoreCase) || p.Equals("LogonUI", StringComparison.OrdinalIgnoreCase); if (!lockScreen) Names.Classify(p, t, out app, out detail); }
                rec.Look(Unix(), locked || lockScreen, Win.IdleSeconds(), app, detail);
            }
            else if (rec.Now != null) { rec.Stop(); nextSend = DateTime.UtcNow; }
            if (DateTime.UtcNow >= nextSend) Send();
        }
        void Keep()   // finished blocks go to a small file, so nothing is lost without internet or at shutdown
        {
            lock (gate)
            {
                queue.AddRange(rec.Done); rec.Done.Clear();
                if (queue.Count > 5000) queue.RemoveRange(0, queue.Count - 5000);
                try { File.WriteAllText(Waiting, new JavaScriptSerializer { MaxJsonLength = 8000000 }.Serialize(queue)); } catch { }
            }
        }
        void Send()
        {
            if (sending) return;
            nextSend = DateTime.UtcNow.AddMinutes(5); Keep();
            List<Seg> part; lock (gate) part = queue.GetRange(0, Math.Min(400, queue.Count));
            int n = part.Count; var rows = new List<Seg>(part);
            if (rec.Now != null && rec.Now.e > rec.Now.s && n < 400) rows.Add(new Seg { s = rec.Now.s, e = rec.Now.e, k = rec.Now.k, a = rec.Now.a, t = rec.Now.t });   // the running block, so the page is fresh
            sending = true;
            ThreadPool.QueueUserWorkItem(delegate
            {
                Dictionary<string, object> r = null;
                try { r = Api.Post("pcPush", new Dictionary<string, object> { { "now", Unix() }, { "rows", rows } }, set.key); } catch { }
                ui.Post(delegate { sending = false; Sent(r, n); }, null);
            });
        }
        void Sent(Dictionary<string, object> r, int n)
        {
            if (Api.Yes(r, "ok"))
            {
                lock (gate) queue.RemoveRange(0, Math.Min(n, queue.Count)); Keep();
                try { string old = set.HoursText + string.Join(",", set.days); set.Hours(Api.Map(r, "hours")); bool q = set.TakeQuit(r); if (q || old != set.HoursText + string.Join(",", set.days)) set.Save(); } catch { }
                if (queue.Count > 0) nextSend = DateTime.UtcNow.AddSeconds(5);
                MaybeUpdate(r);
            }
            else if (Api.Yes(r, "off"))   // switched off on the Team Day page: remove itself from this PC
            {
                Install.Remove(); Settings.Delete(); tick.Stop();
                icon.ShowBalloonTip(5000, "Tomahawk PC Tracker", "This PC is no longer tracked. The program is closed.", ToolTipIcon.Info);
                var t = new System.Windows.Forms.Timer { Interval = 5000 }; t.Tick += delegate { t.Stop(); Close(); }; t.Start();
            }
        }
        // Server says what the latest build is. If it is newer than this one and its file matches the
        // checksum, download it, swap this program's file and restart. Nobody touches the PC.
        void MaybeUpdate(Dictionary<string, object> r)
        {
            if (updating) return;
            var up = Api.Map(r, "up"); if (up == null) return;
            string lv = Api.Text(up, "v"), sha = Api.Text(up, "sha"), url = Api.Text(up, "url");
            if (lv == "" || sha.Length != 64 || url == "") return;
            Version latest, mine;
            try { latest = new Version(lv); mine = new Version(Api.Version); } catch { return; }
            if (latest <= mine) return;
            updating = true;
            ThreadPool.QueueUserWorkItem(delegate
            {
                bool ok = false; try { ok = Updater.Run(url, sha); } catch { }
                ui.Post(delegate
                {
                    updating = false;
                    if (!ok) return;                    // try again next send
                    rec.Stop(); Keep(); tick.Stop();    // the new file is in place; hand over to it
                    try { Process.Start(Install.Target); } catch { }
                    icon.Visible = false; icon.Dispose();
                    Environment.Exit(0);
                }, null);
            });
        }
        bool AskQuit()
        {
            if (set.quit == "") { return MessageBox.Show("No password is set yet.\nAsk the office admin to set one on the Team Day page.\n\nClose the program anyway?", "Tomahawk PC Tracker", MessageBoxButtons.YesNo) == DialogResult.Yes; }
            for (int tries = 0; tries < 3; tries++)
            {
                string pass = Ask.Show(tries == 0 ? "Enter the admin password to stop the tracker:" : "Wrong password. Try again:");
                if (pass == null) return false;
                if (set.QuitOk(pass)) return true;
            }
            return false;
        }
        void Close() { tick.Stop(); icon.Visible = false; icon.Dispose(); ExitThread(); }
    }

    static class Ask
    {
        public static string Show(string prompt)
        {
            using (var f = new Form())
            {
                f.Text = "Tomahawk PC Tracker"; f.Font = new Font("Segoe UI", 10f); f.BackColor = Color.White;
                f.FormBorderStyle = FormBorderStyle.FixedDialog; f.MaximizeBox = false; f.MinimizeBox = false; f.StartPosition = FormStartPosition.CenterScreen;
                f.ClientSize = new Size(380, 150); f.TopMost = true;
                try { f.Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
                var lbl = new Label { Text = prompt, Location = new Point(18, 18), Size = new Size(344, 44) };
                var box = new TextBox { Location = new Point(18, 66), Size = new Size(344, 30), UseSystemPasswordChar = true, Font = new Font("Segoe UI", 11f) };
                var ok = new Button { Text = "OK", Location = new Point(186, 106), Size = new Size(85, 32), DialogResult = DialogResult.OK };
                var no = new Button { Text = "Cancel", Location = new Point(277, 106), Size = new Size(85, 32), DialogResult = DialogResult.Cancel };
                f.Controls.Add(lbl); f.Controls.Add(box); f.Controls.Add(ok); f.Controls.Add(no); f.AcceptButton = ok; f.CancelButton = no;
                return f.ShowDialog() == DialogResult.OK && box.Text.Length > 0 ? box.Text : null;
            }
        }
    }

    static class Notice
    {
        public const string Text = "This company PC records work time.\n\n" +
            "Recorded: which program or website is in front, for how long, time without mouse or keyboard, and when the PC is locked.\n\n" +
            "Not recorded: what you type, passwords, pictures of the screen, or messages. Mail, chat, bank and search pages are saved by name only.\n\n" +
            "You can see your own day from the icon near the clock.";
    }

    static class Install
    {
        const string Run = "Software\\Microsoft\\Windows\\CurrentVersion\\Run", Name = "Tomahawk PC Tracker";
        public static string Target { get { return Path.Combine(Settings.Dir, "TomahawkPcTracker.exe"); } }
        public static void Copy()
        {
            Directory.CreateDirectory(Settings.Dir); string me = Application.ExecutablePath;
            try { File.Delete(Target + ".old"); } catch { }   // left by a self-update once the old copy has exited
            if (!string.Equals(me, Target, StringComparison.OrdinalIgnoreCase))
                for (int i = 0; ; i++) { try { File.Copy(me, Target, true); break; } catch (IOException) { if (i >= 20) throw; Thread.Sleep(500); } }
            using (RegistryKey k = Registry.CurrentUser.CreateSubKey(Run)) k.SetValue(Name, "\"" + Target + "\"");
            Watchdog();
        }
        static void Schtasks(string args) { try { var p = new ProcessStartInfo("schtasks.exe", args) { CreateNoWindow = true, UseShellExecute = false, WindowStyle = ProcessWindowStyle.Hidden }; using (Process x = Process.Start(p)) x.WaitForExit(8000); } catch { } }
        // Brings the program back a few minutes after it is closed from Task Manager. Runs as the
        // logged-in user only, so it needs no admin rights; the Mutex keeps a single copy running.
        static void Watchdog()
        {
            Schtasks("/Create /F /SC MINUTE /MO 5 /TN \"" + Name + "\" /TR \"\\\"" + Target + "\\\"\" /RL LIMITED");
        }
        public static void Remove()
        {
            try { using (RegistryKey k = Registry.CurrentUser.OpenSubKey(Run, true)) if (k != null) k.DeleteValue(Name, false); } catch { }
            Schtasks("/Delete /F /TN \"" + Name + "\"");
        }
    }

    // Downloads the new build, checks its sha256 against what the server said, then swaps it in.
    // Only a file whose checksum matches is used, so a wrong or tampered download is thrown away.
    static class Updater
    {
        public static bool Run(string url, string sha)
        {
            string tmp = Path.Combine(Settings.Dir, "update.tmp");
            try
            {
                Directory.CreateDirectory(Settings.Dir);
                try { File.Delete(tmp); } catch { }
                var q = (HttpWebRequest)WebRequest.Create(url);
                q.Method = "GET"; q.Timeout = 120000; q.UserAgent = "TomahawkPcTracker/" + Api.Version;
                using (var resp = (HttpWebResponse)q.GetResponse())
                using (Stream rs = resp.GetResponseStream())
                using (var fs = new FileStream(tmp, FileMode.Create, FileAccess.Write))
                {
                    byte[] buf = new byte[65536]; int k;
                    while ((k = rs.Read(buf, 0, buf.Length)) > 0) fs.Write(buf, 0, k);
                }
                string got;
                using (var h = SHA256.Create())
                using (var fs = File.OpenRead(tmp))
                { byte[] b = h.ComputeHash(fs); var sb = new StringBuilder(); foreach (byte x in b) sb.Append(x.ToString("x2")); got = sb.ToString(); }
                if (!string.Equals(got, sha, StringComparison.OrdinalIgnoreCase)) { try { File.Delete(tmp); } catch { } return false; }
                // sanity: a Windows program begins with "MZ"
                using (var fs = File.OpenRead(tmp)) { if (fs.Length < 2048 || fs.ReadByte() != 0x4D || fs.ReadByte() != 0x5A) { try { File.Delete(tmp); } catch { } return false; } }
                string target = Install.Target, old = target + ".old";
                try { File.Delete(old); } catch { }
                if (File.Exists(target)) File.Move(target, old);   // a running .exe can be renamed, just not overwritten
                try { File.Move(tmp, target); }
                catch { if (!File.Exists(target) && File.Exists(old)) { try { File.Move(old, target); } catch { } } throw; }
                return true;
            }
            catch { try { File.Delete(tmp); } catch { } return false; }
        }
    }

    class Setup : Form
    {
        readonly TextBox code = new TextBox(); readonly Button go = new Button(); readonly Label msg = new Label();
        public Settings Result;
        public Setup()
        {
            Text = "Tomahawk PC Tracker"; Font = new Font("Segoe UI", 10f); BackColor = Color.White; FormBorderStyle = FormBorderStyle.FixedDialog; MaximizeBox = false;
            StartPosition = FormStartPosition.CenterScreen; AutoScaleMode = AutoScaleMode.Font; ClientSize = new Size(500, 430);
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
            Controls.Add(new Label { Text = Notice.Text, Location = new Point(24, 20), Size = new Size(452, 250) });
            Controls.Add(new Label { Text = "Code from the Team Day page", Location = new Point(24, 280), Size = new Size(452, 22), Font = new Font("Segoe UI", 10f, FontStyle.Bold) });
            code.Location = new Point(24, 306); code.Size = new Size(220, 34); code.Font = new Font("Segoe UI", 14f); code.CharacterCasing = CharacterCasing.Upper; code.MaxLength = 12; Controls.Add(code);
            go.Text = "Connect"; go.Location = new Point(260, 304); go.Size = new Size(150, 38); go.BackColor = Color.FromArgb(247, 166, 0); go.FlatStyle = FlatStyle.Flat; go.FlatAppearance.BorderSize = 0; Controls.Add(go);
            msg.Location = new Point(24, 356); msg.Size = new Size(452, 60); msg.ForeColor = Color.FromArgb(194, 51, 26); Controls.Add(msg);
            AcceptButton = go; go.Click += delegate { Pair(); };
        }
        void Pair()
        {
            go.Enabled = false; msg.Text = "Connecting..."; Refresh();
            try
            {
                var r = Api.Post("pcPair", new Dictionary<string, object> { { "code", code.Text } }, null);
                if (Api.Yes(r, "ok"))
                {
                    var s = new Settings { key = Api.Text(r, "key"), name = Api.Text(r, "name"), pc = Api.Text(r, "pc") }; s.Hours(Api.Map(r, "hours")); s.TakeQuit(r); s.Save();
                    Result = s; DialogResult = DialogResult.OK; Close(); return;
                }
                msg.Text = Api.Text(r, "error") == "" ? "Could not connect. Try again." : Api.Text(r, "error");
            }
            catch (WebException) { msg.Text = "No internet, or the portal did not answer. Try again."; }
            catch (Exception e) { msg.Text = "Could not save on this PC: " + e.Message; }
            go.Enabled = true;
        }
    }

    static class Program
    {
        [STAThread]
        static void Main()
        {
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072;   // TLS 1.2
            Application.EnableVisualStyles(); Application.SetCompatibleTextRenderingDefault(false);
            bool installed = string.Equals(Application.ExecutablePath, Install.Target, StringComparison.OrdinalIgnoreCase);
            using (var quit = new EventWaitHandle(false, EventResetMode.AutoReset, "Local\\TomahawkPcTrackerQuit"))
            {
                Settings s = Settings.Load();
                if (!installed)   // opened from Downloads or a pen drive: connect if needed, copy, start the installed one
                {
                    bool fresh = s == null;
                    if (fresh) { var f = new Setup(); if (f.ShowDialog() != DialogResult.OK) return; s = f.Result; }
                    try { quit.Set(); Thread.Sleep(6000); quit.Reset(); Install.Copy(); Process.Start(Install.Target); }
                    catch (Exception e) { MessageBox.Show("Could not install: " + e.Message, "Tomahawk PC Tracker"); return; }
                    MessageBox.Show((fresh ? "Connected. " : "Updated. ") + "Recording for " + s.name + ", " + s.pc + ".\nHours: " + s.HoursText + ".\n\nThe icon is near the clock. It starts by itself with Windows.", "Tomahawk PC Tracker");
                    return;
                }
                // Wait briefly for the single-instance lock: a self-update relaunch starts the new copy
                // while the old one is still exiting, so give the old one a moment to let go.
                var mx = new Mutex(false, "Local\\TomahawkPcTracker");
                bool got; try { got = mx.WaitOne(TimeSpan.FromSeconds(15)); } catch (AbandonedMutexException) { got = true; }
                if (!got) return;                         // another copy is already running
                try { if (s == null) return; Install.Copy(); Application.Run(new Tray(s, quit)); }
                finally { try { mx.ReleaseMutex(); } catch { } mx.Close(); }
            }
        }
    }
}
