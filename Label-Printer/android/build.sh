#!/bin/sh
# Builds /tmp/tomahawk-print.apk. Ubuntu packages: aapt apksigner zipalign libandroid-23-java dalvik-exchange, JDK.
# KEY = the signing file (kept in the project files, never in this public repo), KEYPASS = its password. Updates need the same key.
cd "$(dirname "$0")" || exit 1; set -e
J=/usr/lib/android-sdk/platforms/android-23/android.jar; O=/tmp/lp-apk; rm -rf $O; mkdir -p $O/c
javac -nowarn -source 8 -target 8 -bootclasspath $J -d $O/c src/tools/tomahawk/print/*.java 2>&1 | grep -v "warning\|^Note\|Picked up" || true
dalvik-exchange --dex --min-sdk-version=24 --output=$O/classes.dex $O/c
aapt package -f -M AndroidManifest.xml -S res -I $J -0 arsc -F $O/a.apk
(cd $O && aapt add a.apk classes.dex >/dev/null && zipalign -f -p 4 a.apk b.apk)
apksigner sign --ks "${KEY:?}" --ks-pass env:KEYPASS --out /tmp/tomahawk-print.apk $O/b.apk
apksigner verify -v /tmp/tomahawk-print.apk | head -4
