#!/bin/sh
# Builds ../TomahawkLabelPrinter.exe (needs mono-mcs). PDFIUM=/path/pdfium.dll ./build.sh
# pdfium.dll: NuGet package bblanchon.PDFium.Win32 162.0.8244, runtimes/win-x64/native.
# "build.sh test" runs the checks: LP_SO = folder with libpdfium.so, LP_PDF = folder with sample PDFs, LP_URL = local test server.
# New version: raise AssemblyVersion, build, put version + sha256 in LP_APP_VERSION / LP_APP_SHA (worker.js), commit both together.
cd "$(dirname "$0")" || exit 1
R="-r:System.Windows.Forms -r:System.Drawing -r:System.Web.Extensions -r:System.Security"
if [ "$1" = test ]; then mcs -nologo -d:TEST -main:Tests $R -out:/tmp/lp-tests.exe TomahawkLabelPrinter.cs Tests.cs && LD_LIBRARY_PATH="$LP_SO" mono /tmp/lp-tests.exe; exit; fi
gzip -9nc "${PDFIUM:?set PDFIUM to pdfium.dll}" > /tmp/pdfium.gz || exit 1
mcs -nologo -optimize+ -target:winexe -platform:x64 -win32icon:printer.ico $R -resource:/tmp/pdfium.gz,pdfium.gz -out:../TomahawkLabelPrinter.exe TomahawkLabelPrinter.cs
