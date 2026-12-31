// Tomahawk Label Printer (31-Dec-2026). Small Windows program for the PC the TSC DA220 is connected to.
// Every 30 seconds it asks the portal for new label PDFs (mailed to the printer's address) and prints them.
// It never sees the mailbox itself. The mail text is never printed.
// Build (see build.sh): mcs, .NET Framework 4.x, 64-bit Windows. pdfium.dll (PDF reader, BSD licence) is packed inside.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Printing;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("Tomahawk Label Printer")]
[assembly: AssemblyProduct("Tomahawk Label Printer")]
[assembly: AssemblyCompany("Tomahawk Tools")]
[assembly: AssemblyVersion("1.0.0.0")]
[assembly: AssemblyFileVersion("1.0.0.0")]

namespace TomahawkLabelPrinter
{
    // ── Opens a PDF and turns one page into pure black and white dots, so barcodes stay sharp ──
    public sealed class Pdf : IDisposable
    {
        [DllImport("pdfium")] static extern void FPDF_InitLibrary();
        [DllImport("pdfium")] static extern IntPtr FPDF_LoadMemDocument(IntPtr data, int size, [MarshalAs(UnmanagedType.LPStr)] string pass);
        [DllImport("pdfium")] static extern uint FPDF_GetLastError();
        [DllImport("pdfium")] static extern int FPDF_GetPageCount(IntPtr doc);
        [DllImport("pdfium")] static extern IntPtr FPDF_LoadPage(IntPtr doc, int i);
        [DllImport("pdfium")] static extern double FPDF_GetPageWidth(IntPtr page);
        [DllImport("pdfium")] static extern double FPDF_GetPageHeight(IntPtr page);
        [DllImport("pdfium")] static extern IntPtr FPDFBitmap_Create(int w, int h, int alpha);
        [DllImport("pdfium")] static extern int FPDFBitmap_FillRect(IntPtr b, int l, int t, int w, int h, uint c);
        [DllImport("pdfium")] static extern IntPtr FPDFBitmap_GetBuffer(IntPtr b);
        [DllImport("pdfium")] static extern int FPDFBitmap_GetStride(IntPtr b);
        [DllImport("pdfium")] static extern void FPDFBitmap_Destroy(IntPtr b);
        [DllImport("pdfium")] static extern void FPDF_RenderPageBitmap(IntPtr b, IntPtr page, int x, int y, int w, int h, int rotate, int flags);
        [DllImport("pdfium")] static extern void FPDF_ClosePage(IntPtr p);
        [DllImport("pdfium")] static extern void FPDF_CloseDocument(IntPtr d);
        [DllImport("kernel32", CharSet = CharSet.Unicode, SetLastError = true)] static extern IntPtr LoadLibrary(string f);
        static bool ready;
        static void Ready()
        {
            if (ready) return;
            if (Environment.OSVersion.Platform == PlatformID.Win32NT)
            {
                string f = Path.Combine(Settings.Dir, "pdfium.dll");
                Directory.CreateDirectory(Settings.Dir); string tmp = f + ".tmp";
                using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("pdfium.gz")) using (var g = new GZipStream(s, CompressionMode.Decompress)) using (var o = File.Create(tmp)) g.CopyTo(o);
                File.Delete(f); File.Move(tmp, f);
                if (LoadLibrary(f) == IntPtr.Zero) throw new Exception("Windows did not allow the PDF reader (" + Marshal.GetLastWin32Error() + ")");
            }
            FPDF_InitLibrary(); ready = true;
        }
        IntPtr mem, doc; public readonly int Pages;
        public Pdf(byte[] data)
        {
            Ready();
            mem = Marshal.AllocHGlobal(data.Length); Marshal.Copy(data, 0, mem, data.Length);
            doc = FPDF_LoadMemDocument(mem, data.Length, null);
            if (doc == IntPtr.Zero) { uint e = FPDF_GetLastError(); Dispose(); throw new Exception(e == 4 ? "The PDF has a password" : "This file is not a proper PDF"); }
            Pages = FPDF_GetPageCount(doc);
            if (Pages < 1) { Dispose(); throw new Exception("The PDF has no pages"); }
        }
        public SizeF Inches(int i)
        {
            IntPtr p = FPDF_LoadPage(doc, i); if (p == IntPtr.Zero) throw new Exception("Page " + (i + 1) + " could not be read");
            try { return new SizeF((float)(FPDF_GetPageWidth(p) / 72), (float)(FPDF_GetPageHeight(p) / 72)); } finally { FPDF_ClosePage(p); }
        }
        public Bitmap Dots(int i, int w, int h, float dpiX, float dpiY)
        {
            IntPtr p = FPDF_LoadPage(doc, i), b = IntPtr.Zero; if (p == IntPtr.Zero) throw new Exception("Page " + (i + 1) + " could not be read");
            try
            {
                b = FPDFBitmap_Create(w, h, 0); if (b == IntPtr.Zero) throw new Exception("Not enough memory for this page");
                FPDFBitmap_FillRect(b, 0, 0, w, h, 0xFFFFFFFF);
                FPDF_RenderPageBitmap(b, p, 0, 0, w, h, 0, 0x01 | 0x800 | 0x1000 | 0x4000);   // with stamps, for print, no soft edges on text and lines
                int st = FPDFBitmap_GetStride(b); IntPtr src = FPDFBitmap_GetBuffer(b); var row = new byte[st];
                var o = new Bitmap(w, h, PixelFormat.Format1bppIndexed); o.SetResolution(dpiX, dpiY);
                ColorPalette pal = o.Palette; pal.Entries[0] = Color.Black; pal.Entries[1] = Color.White; o.Palette = pal;
                BitmapData d = o.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format1bppIndexed);
                var line = new byte[Math.Abs(d.Stride)];
                for (int y = 0; y < h; y++)
                {
                    Marshal.Copy(new IntPtr(src.ToInt64() + (long)y * st), row, 0, st); Array.Clear(line, 0, line.Length);
                    for (int x = 0, q = 0; x < w; x++, q += 4) if (row[q] * 114 + row[q + 1] * 587 + row[q + 2] * 299 >= 160000) line[x >> 3] |= (byte)(0x80 >> (x & 7));
                    Marshal.Copy(line, 0, new IntPtr(d.Scan0.ToInt64() + (long)y * d.Stride), line.Length);
                }
                o.UnlockBits(d); return o;
            }
            finally { if (b != IntPtr.Zero) FPDFBitmap_Destroy(b); FPDF_ClosePage(p); }
        }
        public void Dispose() { if (doc != IntPtr.Zero) { FPDF_CloseDocument(doc); doc = IntPtr.Zero; } if (mem != IntPtr.Zero) { Marshal.FreeHGlobal(mem); mem = IntPtr.Zero; } }
    }

    public static class Printing
    {
        public const float MaxWidth = 4.35f;   // inches; wider pages (A4) are shrunk to the paper set in the printer
        // Where the page goes on the paper, in dots. Same size as the PDF when it fits, smaller when it does not, never bigger.
        public static RectangleF Place(SizeF page, SizeF paper, float dx, float dy)
        {
            float k = Math.Min(1f, Math.Min(paper.Width / page.Width, paper.Height / page.Height));
            if (k > 0.97f) k = 1f;             // a hair of difference is not worth softer barcodes
            float w = page.Width * k, h = page.Height * k;
            return new RectangleF((paper.Width - w) / 2 * dx, (paper.Height - h) / 2 * dy, w * dx, h * dy);
        }
        public static bool OwnSize(SizeF page, bool driverPaper) { return !driverPaper && page.Width <= MaxWidth; }
        // Hands all pages to Windows for this printer. Returns the number of pages.
        public static int Print(byte[] data, string name, string printer, bool driverPaper)
        {
            using (var pdf = new Pdf(data)) using (var doc = new PrintDocument())
            {
                doc.PrinterSettings.PrinterName = printer;
                if (!doc.PrinterSettings.IsValid) throw new Exception("The printer " + printer + " was not found on this PC");
                doc.DocumentName = name; doc.PrintController = new StandardPrintController(); doc.OriginAtMargins = false;
                int i = 0; SizeF size = pdf.Inches(0); Exception bad = null;
                doc.QueryPageSettings += (o, e) =>
                {
                    size = pdf.Inches(i);
                    if (OwnSize(size, driverPaper)) { e.PageSettings.PaperSize = new PaperSize("Label", (int)Math.Round(size.Width * 100), (int)Math.Round(size.Height * 100)); e.PageSettings.Landscape = false; }
                };
                doc.PrintPage += (o, e) =>
                {
                    try
                    {
                        Graphics g = e.Graphics; float dx = g.DpiX, dy = g.DpiY;
                        var paper = new SizeF(e.PageBounds.Width / 100f, e.PageBounds.Height / 100f);
                        RectangleF r = Place(size, paper, dx, dy); int w = Math.Max(1, (int)Math.Round(r.Width)), h = Math.Max(1, (int)Math.Round(r.Height));
                        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.NearestNeighbor; g.PixelOffsetMode = System.Drawing.Drawing2D.PixelOffsetMode.Half;
                        int x = (int)Math.Round(r.X - e.PageSettings.HardMarginX / 100f * dx), y = (int)Math.Round(r.Y - e.PageSettings.HardMarginY / 100f * dy);   // whole printer dots
                        using (Bitmap b = pdf.Dots(i, w, h, dx, dy)) g.DrawImage(b, new RectangleF(x * 100f / dx, y * 100f / dy, w * 100f / dx, h * 100f / dy), new RectangleF(0, 0, w, h), GraphicsUnit.Pixel);   // a printer page counts in 1/100 inch
                        i++; e.HasMorePages = i < pdf.Pages;
                    }
                    catch (Exception x) { bad = x; e.Cancel = true; }
                };
                doc.Print();
                if (bad != null) throw bad;
                return i;
            }
        }
        // Frame, name and paper size, to see at once whether size and position are right
        public static void Test(string printer)
        {
            using (var doc = new PrintDocument())
            {
                doc.PrinterSettings.PrinterName = printer; doc.DocumentName = "Test label"; doc.PrintController = new StandardPrintController();
                doc.PrintPage += (o, e) =>
                {
                    float w = e.PageBounds.Width, h = e.PageBounds.Height; e.Graphics.TranslateTransform(-e.PageSettings.HardMarginX, -e.PageSettings.HardMarginY);
                    using (var p = new Pen(Color.Black, 2)) e.Graphics.DrawRectangle(p, 8, 8, w - 16, h - 16);
                    using (var f = new Font("Arial", 9f, FontStyle.Bold)) e.Graphics.DrawString("Tomahawk Label Printer\nPaper: " + Math.Round(w * 0.254) + " x " + Math.Round(h * 0.254) + " mm\n" + DateTime.Now.ToString("d MMM, h:mm tt"), f, Brushes.Black, 16, 16);
                };
                doc.Print();
            }
        }

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        struct INFO2 { public string server, name, share, port, driver, comment, location; public IntPtr devmode; public string sep, proc, dtype, prm; public IntPtr sec; public uint attributes, priority, defpriority, start, until, status, jobs, ppm; }
        [DllImport("winspool.drv", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool OpenPrinter(string n, out IntPtr h, IntPtr d);
        [DllImport("winspool.drv")] static extern bool ClosePrinter(IntPtr h);
        [DllImport("winspool.drv", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool GetPrinter(IntPtr h, int level, IntPtr b, int n, out int need);
        // Empty = ready. Otherwise what is wrong, in plain words.
        public static string Problem(string printer)
        {
            IntPtr h; if (!OpenPrinter(printer, out h, IntPtr.Zero)) return "The printer " + printer + " was not found on this PC";
            IntPtr b = IntPtr.Zero;
            try
            {
                int need; GetPrinter(h, 2, IntPtr.Zero, 0, out need); if (need <= 0) return "";
                b = Marshal.AllocHGlobal(need); if (!GetPrinter(h, 2, b, need, out need)) return "";
                var i = (INFO2)Marshal.PtrToStructure(b, typeof(INFO2)); return Words(i.status, i.attributes);
            }
            catch { return ""; }
            finally { if (b != IntPtr.Zero) Marshal.FreeHGlobal(b); ClosePrinter(h); }
        }
        public static string Words(uint status, uint attributes)
        {
            if ((attributes & 0x400) != 0 || (status & 0x80) != 0 || (status & 0x1000) != 0) return "The printer is off or not connected";
            if ((status & 0x1) != 0) return "The printer is paused in Windows";
            if ((status & 0x10) != 0) return "The label roll is empty";
            if ((status & 0x8) != 0) return "Labels are jammed in the printer";
            if ((status & 0x400000) != 0) return "The printer lid is open";
            return "";
        }
    }

    // ── Remembers what was printed, so a label never comes out twice after a restart or a lost connection ──
    public class Book
    {
        public class Row { public long id; public int run, pages; public string state, note; public bool told; }   // state: start, done, error
        readonly string file; public List<Row> Rows = new List<Row>();
        public Book(string f)
        {
            file = f; try { Rows = new JavaScriptSerializer().Deserialize<List<Row>>(File.ReadAllText(f)) ?? Rows; } catch { }
            foreach (Row r in Rows) if (r.state == "start") { r.state = "error"; r.note = "The PC stopped while printing. Check the label, then press Print again"; r.told = false; }
        }
        public Row Find(long id, int run) { return Rows.Find(r => r.id == id && r.run == run); }
        public Row Start(long id, int run) { var r = new Row { id = id, run = run, state = "start" }; Rows.Add(r); if (Rows.Count > 500) Rows.RemoveRange(0, Rows.Count - 500); Save(); return r; }
        public void Save() { string t = file + ".tmp"; File.WriteAllText(t, new JavaScriptSerializer().Serialize(Rows)); if (File.Exists(file)) File.Replace(t, file, null); else File.Move(t, file); }
    }

    public class Settings
    {
        public string key, pc, printer, address = ""; public bool driverPaper, paused;
        public static string Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Tomahawk Label Printer");
        static string F { get { return Path.Combine(Dir, "settings.dat"); } }
        public static Settings Load()
        {
            try { return new JavaScriptSerializer().Deserialize<Settings>(Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(F), null, DataProtectionScope.CurrentUser))); }
            catch { return null; }
        }
        public void Save() { Directory.CreateDirectory(Dir); File.WriteAllBytes(F, ProtectedData.Protect(Encoding.UTF8.GetBytes(new JavaScriptSerializer().Serialize(this)), null, DataProtectionScope.CurrentUser)); }
        public static void Delete() { try { File.Delete(F); } catch { } }
    }

    public static class Api
    {
#if TEST
        static readonly string Url = Environment.GetEnvironmentVariable("LP_URL");
#else
        const string Url = "https://tomahawk-returns.naimuddin.workers.dev/";
#endif
        public const string Page = "https://team.tomahawk.tools/Tomahawk/Label-Printer/";
        public static readonly string Version = Assembly.GetExecutingAssembly().GetName().Version.ToString(3);
        static byte[] Send(string action, Dictionary<string, object> body, string key, out string type)
        {
            body["action"] = action; body["version"] = Version;
            byte[] data = Encoding.UTF8.GetBytes(new JavaScriptSerializer().Serialize(body));
            var q = (HttpWebRequest)WebRequest.Create(Url + "?action=" + action);
            q.Method = "POST"; q.ContentType = "application/json"; q.Timeout = 60000; q.ReadWriteTimeout = 60000;
            if (key != null) q.Headers["X-PC-Key"] = key;
            HttpWebResponse r;
            try { using (Stream s = q.GetRequestStream()) s.Write(data, 0, data.Length); r = (HttpWebResponse)q.GetResponse(); }
            catch (WebException e) { r = e.Response as HttpWebResponse; if (r == null) throw; }
            using (r) using (Stream s = r.GetResponseStream()) using (var m = new MemoryStream()) { s.CopyTo(m); type = r.ContentType ?? ""; return m.ToArray(); }
        }
        public static Dictionary<string, object> Post(string action, Dictionary<string, object> body, string key)
        {
            string t; return new JavaScriptSerializer { MaxJsonLength = 8000000 }.Deserialize<Dictionary<string, object>>(Encoding.UTF8.GetString(Send(action, body, key, out t)));
        }
        // The PDF, or null when it is gone from the mailbox. Any other trouble is an error, and it is tried again later.
        public static byte[] Pdf(long id, string key)
        {
            string t; byte[] b = Send("lpFile", new Dictionary<string, object> { { "id", id } }, key, out t);
            if (t.StartsWith("application/pdf")) return b;
            var r = new JavaScriptSerializer().Deserialize<Dictionary<string, object>>(Encoding.UTF8.GetString(b));
            if (Yes(r, "gone")) return null;
            throw new WebException(Text(r, "error"));
        }
        public static bool Yes(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) && v is bool && (bool)v; }
        public static string Text(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) && v != null ? v.ToString() : ""; }
        public static Dictionary<string, object> Map(Dictionary<string, object> d, string k) { object v; return d != null && d.TryGetValue(k, out v) ? v as Dictionary<string, object> : null; }
    }

    // ── One round: tell what is finished, ask for new labels, print them. No windows here, so it can be tested ──
    public class Rounds
    {
        readonly Settings set; readonly Book book; readonly Func<byte[], string, int> print; readonly Func<string> problem;
        public Dictionary<string, object> Update; public bool Off; public string Trouble = "";
        public Rounds(Settings s, Book b, Func<byte[], string, int> p, Func<string> pr) { set = s; book = b; print = p; problem = pr; }
        void Tell()
        {
            foreach (Book.Row r in book.Rows.FindAll(x => !x.told && x.state != "start"))
            {
                var a = Api.Post("lpDone", new Dictionary<string, object> { { "id", r.id }, { "run", r.run }, { "done", r.state == "done" }, { "pages", r.pages }, { "note", r.note } }, set.key);
                if (Api.Yes(a, "ok")) { r.told = true; book.Save(); }
            }
        }
        public void Go()
        {
            Tell();
            string bad = set.paused ? "Printing is paused on the PC" : problem();
            var r = Api.Post("lpPoll", new Dictionary<string, object> { { "problem", bad }, { "printer", set.printer } }, set.key);
            if (Api.Yes(r, "off")) { Off = true; return; }
            if (!Api.Yes(r, "ok")) throw new WebException("The portal did not answer properly");
            Trouble = bad != "" ? bad : Api.Text(r, "mail"); Update = Api.Map(r, "up");
            foreach (object o in (System.Collections.IEnumerable)r["jobs"])
            {
                var j = (Dictionary<string, object>)o; long id = Convert.ToInt64(j["id"]); int run = Convert.ToInt32(j["run"]); string name = Api.Text(j, "name");
                Book.Row had = book.Find(id, run);
                if (had != null) { had.told = false; continue; }      // printed already, only the answer got lost
                byte[] pdf = Api.Pdf(id, set.key);
                Book.Row row = book.Start(id, run);                    // written down before printing starts
                try { if (pdf == null) throw new Exception("The PDF is no longer in the mailbox"); row.pages = print(pdf, name); row.state = "done"; }
                catch (Exception e) { row.state = "error"; row.note = e.Message; Trouble = name + ": " + e.Message; }
                book.Save();
            }
            Tell();
        }
    }

    class Tray : ApplicationContext
    {
        readonly NotifyIcon icon = new NotifyIcon(); readonly System.Windows.Forms.Timer tick = new System.Windows.Forms.Timer(); readonly SynchronizationContext ui;
        readonly Settings set; readonly EventWaitHandle quit; readonly Rounds work; bool busy; DateTime next = DateTime.UtcNow, ok = DateTime.MinValue; string shown = "";
        readonly ToolStripMenuItem state = new ToolStripMenuItem { Enabled = false }, pause, own, driver;
        public Tray(Settings s, EventWaitHandle q)
        {
            set = s; quit = q; ui = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();
            work = new Rounds(s, new Book(Path.Combine(Settings.Dir, "printed.json")), (pdf, name) => Printing.Print(pdf, name, set.printer, set.driverPaper), () => Printing.Problem(set.printer));
            var m = new ContextMenuStrip();
            m.Items.Add(state); m.Items.Add(new ToolStripSeparator());
            m.Items.Add("Check for labels now", null, delegate { next = DateTime.UtcNow; Tick(); });
            m.Items.Add("Print a test label", null, delegate { try { Printing.Test(set.printer); } catch (Exception e) { MessageBox.Show(e.Message, Install.Name); } });
            m.Items.Add("Show printed labels", null, delegate { try { Process.Start(Api.Page); } catch { } });
            pause = new ToolStripMenuItem("Pause printing", null, delegate { set.paused = !set.paused; set.Save(); next = DateTime.UtcNow; Tick(); }); m.Items.Add(pause);
            var size = new ToolStripMenuItem("Label size");
            own = new ToolStripMenuItem("Same as the PDF", null, delegate { set.driverPaper = false; set.Save(); Tick(); }); driver = new ToolStripMenuItem("As set in the printer (shrink to fit)", null, delegate { set.driverPaper = true; set.Save(); Tick(); });
            size.DropDownItems.Add(own); size.DropDownItems.Add(driver); m.Items.Add(size);
            m.Items.Add("Change printer", null, delegate { string p = Pick.Ask(set.printer); if (p != null) { set.printer = p; set.Save(); next = DateTime.UtcNow; Tick(); } });
            m.Items.Add(new ToolStripSeparator());
            m.Items.Add("Remove from this PC", null, delegate {
                if (MessageBox.Show("Stop printing mailed labels and remove the program from this PC?", Install.Name, MessageBoxButtons.YesNo, MessageBoxIcon.Warning) != DialogResult.Yes) return;
                Install.Remove(); Settings.Delete(); Close();
            });
            try { icon.Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { } if (icon.Icon == null) icon.Icon = SystemIcons.Application;
            icon.ContextMenuStrip = m; icon.Visible = true;
            tick.Interval = 2000; tick.Tick += delegate { try { Tick(); } catch { } }; tick.Start(); Tick();
        }
        void Tick()
        {
            if (quit.WaitOne(0)) { Close(); return; }
            pause.Checked = set.paused; own.Checked = !set.driverPaper; driver.Checked = set.driverPaper;
            string l = ok != DateTime.MinValue && DateTime.UtcNow - ok > TimeSpan.FromMinutes(3) ? "No internet, or the portal does not answer" : work.Trouble != "" ? work.Trouble : ok == DateTime.MinValue ? "Connecting..." : "Ready. " + set.printer;
            state.Text = l; string tip = Install.Name + "\n" + l; icon.Text = tip.Length > 63 ? tip.Substring(0, 63) : tip;
            if (l != shown && work.Trouble != "") icon.ShowBalloonTip(8000, Install.Name, l, ToolTipIcon.Warning);
            shown = l;
            if (busy || DateTime.UtcNow < next) return;
            busy = true; next = DateTime.UtcNow.AddSeconds(30);
            var t = new Thread(delegate ()
            {
                bool good = false; try { work.Go(); good = true; } catch { }
                bool upd = false; if (good && !work.Off) try { upd = Updater.Newer(work.Update) && Updater.Run(Api.Text(work.Update, "url"), Api.Text(work.Update, "sha")); } catch { }
                ui.Post(delegate
                {
                    busy = false; if (good) ok = DateTime.UtcNow;
                    if (upd) { tick.Stop(); try { Process.Start(Install.Target); } catch { } icon.Visible = false; icon.Dispose(); Environment.Exit(0); }
                    if (work.Off) { tick.Stop(); Install.Remove(); Settings.Delete(); icon.Visible = false; MessageBox.Show("This PC was switched off on the Label Printer page. The program is closed.", Install.Name); Close(); }
                }, null);
            }) { IsBackground = true };
            t.SetApartmentState(ApartmentState.STA); t.Start();
        }
        void Close() { tick.Stop(); icon.Visible = false; icon.Dispose(); ExitThread(); }
    }

    static class Install
    {
        const string RunKey = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"; public const string Name = "Tomahawk Label Printer";
        public static string Target { get { return Path.Combine(Settings.Dir, "TomahawkLabelPrinter.exe"); } }
        public static void Copy()
        {
            Directory.CreateDirectory(Settings.Dir); string me = Application.ExecutablePath;
            try { File.Delete(Target + ".old"); } catch { }
            if (!string.Equals(me, Target, StringComparison.OrdinalIgnoreCase))
                for (int i = 0; ; i++) { try { File.Copy(me, Target, true); break; } catch (IOException) { if (i >= 20) throw; Thread.Sleep(500); } }
            using (RegistryKey k = Registry.CurrentUser.CreateSubKey(RunKey)) k.SetValue(Name, "\"" + Target + "\"");
            Schtasks("/Create /F /SC MINUTE /MO 5 /TN \"" + Name + "\" /TR \"\\\"" + Target + "\\\"\" /RL LIMITED");   // starts it again if it ever stops
        }
        static void Schtasks(string args) { try { using (Process x = Process.Start(new ProcessStartInfo("schtasks.exe", args) { CreateNoWindow = true, UseShellExecute = false })) x.WaitForExit(8000); } catch { } }
        public static void Remove()
        {
            try { using (RegistryKey k = Registry.CurrentUser.OpenSubKey(RunKey, true)) if (k != null) k.DeleteValue(Name, false); } catch { }
            Schtasks("/Delete /F /TN \"" + Name + "\"");
        }
    }

    // Downloads a newer build, uses it only if its sha256 is the one the portal gave, then swaps the file
    static class Updater
    {
        public static bool Newer(Dictionary<string, object> up) { try { return up != null && Api.Text(up, "sha").Length == 64 && new Version(Api.Text(up, "v")) > new Version(Api.Version); } catch { return false; } }
        public static bool Run(string url, string sha)
        {
            string tmp = Path.Combine(Settings.Dir, "update.tmp"), target = Install.Target, old = target + ".old";
            try
            {
                using (var c = new WebClient()) c.DownloadFile(url, tmp);
                var sb = new StringBuilder(); using (var h = SHA256.Create()) using (var f = File.OpenRead(tmp)) foreach (byte x in h.ComputeHash(f)) sb.Append(x.ToString("x2"));
                if (!string.Equals(sb.ToString(), sha, StringComparison.OrdinalIgnoreCase)) return false;
                try { File.Delete(old); } catch { }
                if (File.Exists(target)) File.Move(target, old);
                try { File.Move(tmp, target); } catch { if (!File.Exists(target) && File.Exists(old)) File.Move(old, target); throw; }
                return true;
            }
            finally { try { File.Delete(tmp); } catch { } }
        }
    }

    static class Pick
    {
        public static void Fill(ComboBox c, string now)
        {
            c.DropDownStyle = ComboBoxStyle.DropDownList; foreach (string p in PrinterSettings.InstalledPrinters) c.Items.Add(p);
            int at = now == null ? -1 : c.Items.IndexOf(now);
            foreach (string w in new[] { "DA220", "TSC" }) for (int i = 0; at < 0 && i < c.Items.Count; i++) if (c.Items[i].ToString().IndexOf(w, StringComparison.OrdinalIgnoreCase) >= 0) at = i;
            c.SelectedIndex = at;
        }
        public static string Ask(string now)
        {
            using (var f = new Form { Text = Install.Name, Font = new Font("Segoe UI", 10f), BackColor = Color.White, FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false, StartPosition = FormStartPosition.CenterScreen, ClientSize = new Size(400, 130) })
            {
                var c = new ComboBox { Location = new Point(20, 24), Size = new Size(360, 30) }; Fill(c, now);
                var b = new Button { Text = "Use this printer", Location = new Point(230, 76), Size = new Size(150, 36), DialogResult = DialogResult.OK };
                f.Controls.Add(c); f.Controls.Add(b); f.AcceptButton = b;
                return f.ShowDialog() == DialogResult.OK && c.SelectedItem != null ? c.SelectedItem.ToString() : null;
            }
        }
    }

    class Setup : Form
    {
        readonly TextBox code = new TextBox(); readonly ComboBox list = new ComboBox(); readonly Button go = new Button(); readonly Label msg = new Label(); public Settings Result;
        public Setup()
        {
            Text = Install.Name; Font = new Font("Segoe UI", 10f); BackColor = Color.White; FormBorderStyle = FormBorderStyle.FixedDialog; MaximizeBox = false; StartPosition = FormStartPosition.CenterScreen; ClientSize = new Size(460, 330);
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
            var bold = new Font("Segoe UI", 10f, FontStyle.Bold);
            Controls.Add(new Label { Text = "Prints label PDFs that are mailed to the label printer.\nInstall it on the PC the printer is connected to.", Location = new Point(24, 18), Size = new Size(412, 46) });
            Controls.Add(new Label { Text = "Printer", Location = new Point(24, 76), Size = new Size(412, 22), Font = bold });
            list.Location = new Point(24, 100); list.Size = new Size(412, 30); Pick.Fill(list, null); Controls.Add(list);
            Controls.Add(new Label { Text = "Code from the Label Printer page", Location = new Point(24, 146), Size = new Size(412, 22), Font = bold });
            code.Location = new Point(24, 170); code.Size = new Size(230, 34); code.Font = new Font("Segoe UI", 14f); code.CharacterCasing = CharacterCasing.Upper; code.MaxLength = 12; Controls.Add(code);
            go.Text = "Connect"; go.Location = new Point(270, 168); go.Size = new Size(166, 38); go.BackColor = Color.FromArgb(247, 166, 0); go.FlatStyle = FlatStyle.Flat; go.FlatAppearance.BorderSize = 0; Controls.Add(go);
            msg.Location = new Point(24, 222); msg.Size = new Size(412, 90); msg.ForeColor = Color.FromArgb(194, 51, 26); Controls.Add(msg);
            AcceptButton = go; go.Click += delegate { Pair(); };
        }
        void Pair()
        {
            if (list.SelectedItem == null) { msg.Text = "Choose the printer first."; return; }
            go.Enabled = false; msg.Text = "Connecting..."; Refresh(); string p = list.SelectedItem.ToString();
            try
            {
                var r = Api.Post("lpPair", new Dictionary<string, object> { { "code", code.Text }, { "printer", p } }, null);
                if (Api.Yes(r, "ok")) { var s = new Settings { key = Api.Text(r, "key"), pc = Api.Text(r, "pc"), address = Api.Text(r, "address"), printer = p }; s.Save(); Result = s; DialogResult = DialogResult.OK; Close(); return; }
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
            using (var quit = new EventWaitHandle(false, EventResetMode.AutoReset, "Local\\TomahawkLabelPrinterQuit"))
            {
                Settings s = Settings.Load();
                if (!string.Equals(Application.ExecutablePath, Install.Target, StringComparison.OrdinalIgnoreCase))   // opened from Downloads: connect, copy, start the installed one
                {
                    bool fresh = s == null;
                    if (fresh) { var f = new Setup(); if (f.ShowDialog() != DialogResult.OK) return; s = f.Result; }
                    try { quit.Set(); Thread.Sleep(3500); quit.Reset(); Install.Copy(); Process.Start(Install.Target); }
                    catch (Exception e) { MessageBox.Show("Could not install: " + e.Message, Install.Name); return; }
                    MessageBox.Show((fresh ? "Connected." : "Updated.") + "\n\nMail a label PDF to:\n" + s.address + "\n\nIt prints on " + s.printer + " within a minute. The icon is near the clock and starts by itself with Windows.", Install.Name);
                    return;
                }
                var mx = new Mutex(false, "Local\\TomahawkLabelPrinter"); bool got;
                try { got = mx.WaitOne(TimeSpan.FromSeconds(15)); } catch (AbandonedMutexException) { got = true; }
                if (!got) return;                          // another copy is already running
                try { if (s == null) return; Install.Copy(); Application.Run(new Tray(s, quit)); }
                finally { try { mx.ReleaseMutex(); } catch { } mx.Close(); }
            }
        }
    }
}
