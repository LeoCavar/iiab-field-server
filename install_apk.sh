#!/data/data/com.termux/files/usr/bin/bash
set -u
mkdir -p /sdcard/Download
cp /sdcard/iiab-offline.apk /sdcard/Download/iiab-offline.apk
echo "=== APK ==="
ls -lh /sdcard/Download/iiab-offline.apk
echo
echo "=== PM INSTALL ATTEMPT ==="
pm install -r /sdcard/Download/iiab-offline.apk 2>&1 | head -8 || true
echo
echo "=== OPEN INSTALLER ==="
am start -a android.intent.action.VIEW \
  -d file:///sdcard/Download/iiab-offline.apk \
  -t application/vnd.android.package-archive 2>&1 | head -8 || true
echo
echo "=== INSTALLED? ==="
pm list packages 2>/dev/null | grep -i iiab || echo "not installed yet"
