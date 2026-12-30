#!/bin/sh
# Builds ../TomahawkPcTracker.exe (needs mono-mcs). "build.sh test" runs the checks.
cd "$(dirname "$0")" || exit 1
R="-r:System.Windows.Forms -r:System.Drawing -r:System.Web.Extensions -r:System.Security"
if [ "$1" = test ]; then mcs -nologo -main:Tests $R -out:/tmp/pct-tests.exe TomahawkPcTracker.cs Tests.cs && mono /tmp/pct-tests.exe; exit; fi
mcs -nologo -optimize+ -target:winexe -platform:anycpu -win32icon:tracker.ico $R ${2:+-d:TEST} -out:"${1:-../TomahawkPcTracker.exe}" TomahawkPcTracker.cs
