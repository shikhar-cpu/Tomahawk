// Checks that need no Windows: PDF to dots, size and place on the paper, status words, never printing twice, one full round with the portal.
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using TomahawkLabelPrinter;
static class Tests
{
    static int bad;
    static void Is(string what, bool ok) { Console.WriteLine((ok ? "ok    " : "FAIL  ") + what); if (!ok) bad++; }
    static string Fails(Action a) { try { a(); return ""; } catch (Exception e) { return e.Message; } }
    static int Main()
    {
        string dir = Environment.GetEnvironmentVariable("LP_PDF");
        foreach (string f in Directory.GetFiles(dir, "*.pdf"))
            using (var p = new Pdf(File.ReadAllBytes(f)))
            {
                SizeF s = p.Inches(0); int w = (int)Math.Round(s.Width * 203), h = (int)Math.Round(s.Height * 203);
                using (Bitmap b = p.Dots(0, w, h, 203, 203)) b.Save(Path.ChangeExtension(f, ".png"));
                Console.WriteLine("      " + Path.GetFileName(f) + "  " + p.Pages + " pages  " + Math.Round(s.Width * 25.4, 1) + " x " + Math.Round(s.Height * 25.4, 1) + " mm");
            }
        Is("not a PDF", Fails(() => new Pdf(new byte[] { 1, 2, 3 })) == "This file is not a proper PDF");
        RectangleF r = Printing.Place(new SizeF(3, 2), new SizeF(3, 2), 203, 203); Is("same size stays exact", r.X == 0 && r.Y == 0 && r.Width == 609 && r.Height == 406);
        r = Printing.Place(new SizeF(3, 2), new SizeF(4, 6), 203, 203); Is("small label is not blown up", r.Width == 609 && r.X > 0);
        r = Printing.Place(new SizeF(8.27f, 11.69f), new SizeF(4, 6), 203, 203); Is("A4 shrinks to fit", r.Width <= 812.5 && r.Height <= 1218.5 && r.X >= 0);
        Is("label uses its own size, A4 the printer's", Printing.OwnSize(new SizeF(4, 6), false) && !Printing.OwnSize(new SizeF(8.27f, 11.69f), false) && !Printing.OwnSize(new SizeF(4, 6), true));
        Is("printer words", Printing.Words(0, 0) == "" && Printing.Words(0x10, 0).Contains("empty") && Printing.Words(0, 0x400).Contains("off") && Printing.Words(0x400, 0) == "");
        string t = Path.GetTempFileName(); File.Delete(t);
        var bk = new Book(t); bk.Start(7, 1); bk = new Book(t); Is("stopped in the middle = problem, not a second print", bk.Find(7, 1).state == "error" && !bk.Find(7, 1).told);
        if (Environment.GetEnvironmentVariable("LP_URL") != null)
        {
            File.Delete(t); int printed = 0; string state = "";
            var pair = Api.Post("lpPair", new Dictionary<string, object> { { "code", Environment.GetEnvironmentVariable("LP_CODE") }, { "printer", "TSC DA220" } }, null);
            Is("code works once", Api.Yes(pair, "ok") && !Api.Yes(Api.Post("lpPair", new Dictionary<string, object> { { "code", Environment.GetEnvironmentVariable("LP_CODE") }, { "printer", "x" } }, null), "ok"));
            var set = new Settings { key = Api.Text(pair, "key"), printer = "TSC DA220" };
            Func<byte[], string, int> print = (b, n) => { using (var p = new Pdf(b)) { printed++; if (n == "breaks.pdf") throw new Exception("Out of labels"); return p.Pages; } };
            var w = new Rounds(set, new Book(t), print, () => state);
            state = "The printer is off or not connected"; w.Go(); Is("printer off: nothing printed", printed == 0 && w.Trouble == state);
            state = ""; w.Go(); Is("prints only the 3 good ones, saw " + printed, printed == 3);
            w.Go(); Is("nothing twice", printed == 3);
            Api.Post("testLost", new Dictionary<string, object>(), set.key);       // server: pretends the "printed" answer was lost
            new Rounds(set, new Book(t), print, () => "").Go(); Is("answer lost + program restarted: still nothing twice", printed == 3);
            Api.Post("testAgain", new Dictionary<string, object>(), set.key);
            w = new Rounds(set, new Book(t), print, () => ""); w.Go(); Is("Print again prints once more", printed == 4);
            Api.Post("testOff", new Dictionary<string, object>(), set.key); w.Go(); Is("switched off on the page", w.Off && printed == 4);
        }
        Console.WriteLine(bad == 0 ? "ALL OK" : bad + " FAILED"); return bad;
    }
}
