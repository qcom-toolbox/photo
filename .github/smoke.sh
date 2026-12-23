#!/usr/bin/env bash
# Vérifie sur un émulateur que l'APK release démarre, ouvre un PSD, et se met à jour
# par-dessus la version publiée précédente sans perdre les projets.
# Usage : smoke.sh nouveau.apk exemple.psd [ancien.apk]
set -euo pipefail
new=$1 psd=$2 old=${3:-}
app=com.qcomtoolbox.calques
mkdir -p smoke

on_screen() {
  for _ in $(seq 20); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    if adb shell cat /sdcard/ui.xml 2>/dev/null | grep -qF "$1"; then return 0; fi
    sleep 1
  done
  echo "::error::« $1 » absent de l'écran"
  adb exec-out screencap -p > smoke/echec.png
  adb logcat -d -t 500 > smoke/logcat.txt
  return 1
}
shot() { adb exec-out screencap -p > "smoke/$1.png"; }

adb logcat -c
if [ -n "$old" ]; then
  echo "Installation de l'ancienne version : $old"
  adb install "$old"
else
  adb install "$new"
fi

adb push "$psd" /sdcard/Download/exemple.psd
adb shell content insert --uri content://media/external/file --bind _data:s:/storage/emulated/0/Download/exemple.psd
id=$(adb shell content query --uri content://media/external/file --projection _id:_display_name | sed -n 's/.*_id=\([0-9]*\), _display_name=exemple.psd.*/\1/p' | head -1)
adb shell am start -W -a android.intent.action.VIEW -d "content://media/external/file/$id" -t image/vnd.adobe.photoshop \
  --grant-read-uri-permission -n $app/.MainActivity
on_screen "Exporter"
sleep 2
shot 1-psd-ouvert

echo "Mise à jour sans désinstallation"
adb install -r "$new"
adb shell am start -W -n $app/.MainActivity
on_screen "1 projet"
on_screen "exemple"
sleep 1
shot 2-projet-conserve

adb logcat -d > smoke/logcat.txt
if grep -A20 "FATAL EXCEPTION" smoke/logcat.txt; then
  echo "::error::L'application a planté"
  exit 1
fi
