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
# Touche l'élément portant ce texte ou cette description.
tap() {
  on_screen "\"$1\""
  local at
  at=$(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
node = next(n for n in re.findall(r"<node[^>]*>", sys.stdin.read()) if f"\"{sys.argv[1]}\"" in n)
l, t, r, b = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node).groups())
print((l + r) // 2, (t + b) // 2)' "$1")
  adb shell input tap $at
}
media_id() {
  adb shell content query --uri content://media/external/file --projection _id:_display_name |
    sed -n "s/.*_id=\([0-9]*\), _display_name=$1\r*\$/\1/p" | tail -1
}
open_file() {
  adb shell am start -W -a android.intent.action.VIEW -d "content://media/external/file/$1" -t "$2" \
    --grant-read-uri-permission -n $app/.MainActivity
}
shot() { adb exec-out screencap -p > "smoke/$1.png"; }

# Le lanceur de l'émulateur se bloque parfois au démarrage et son message couvrirait l'application.
adb shell settings put global hide_error_dialogs 1
adb logcat -c
if [ -n "$old" ]; then
  echo "Installation de l'ancienne version : $old"
  adb install "$old"
else
  adb install "$new"
fi

adb push "$psd" /sdcard/Download/exemple.psd
adb shell content insert --uri content://media/external/file --bind _data:s:/storage/emulated/0/Download/exemple.psd
open_file "$(media_id exemple.psd)" image/vnd.adobe.photoshop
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

echo "Enregistrement en PSD puis en PNG"
tap "exemple"
tap "Exporter"
tap "PSD"
shot 3-export
tap "Enregistrer"
on_screen "Enregistré dans Téléchargements"
adb shell ls -l /sdcard/Download/Calques/exemple.psd
sleep 5
tap "Exporter"
tap "Enregistrer"
on_screen "Enregistré dans la galerie"
adb shell ls -l /sdcard/Pictures/Calques/exemple.png

echo "Ouverture du PNG comme photo"
open_file "$(media_id exemple.png)" image/png
on_screen "Photo 1"
shot 4-photo-importee

# Tant que l'APK porte la clé de développement, on vérifie avec une clé jetable que le passage à une
# clé privée (docs/PUBLICATION.md) se fera sans désinstaller ni perdre les projets.
tools=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
dev=$(cat signing/certificate.sha256)
if "${tools}apksigner" verify --min-sdk-version 29 --print-certs "$new" | grep -qF "$dev"; then
  echo "Mise à jour avec changement de clé"
  tmp=$(mktemp -d)
  keytool -genkeypair -storetype PKCS12 -keystore "$tmp/new.p12" -storepass calques-release -alias calques \
    -keyalg RSA -keysize 2048 -validity 100 -dname "CN=Essai"
  "${tools}apksigner" rotate --out "$tmp/lineage" \
    --old-signer --ks signing/calques.p12 --ks-pass pass:calques-shared --set-installed-data true --set-rollback false \
    --new-signer --ks "$tmp/new.p12" --ks-pass pass:calques-release
  "${tools}apksigner" sign --ks "$tmp/new.p12" --ks-pass pass:calques-release --lineage "$tmp/lineage" \
    --rotation-min-sdk-version 28 --min-sdk-version 29 --v1-signing-enabled false --v2-signing-enabled false \
    --v4-signing-enabled false --out "$tmp/rotated.apk" "$new"
  adb install -r "$tmp/rotated.apk"
  # L'ancienne clé, publique, ne doit plus pouvoir remplacer l'application.
  if adb install -r "$new"; then
    echo "::error::L'ancienne clé est encore acceptée après le changement"; exit 1
  fi
  adb shell am start -W -n $app/.MainActivity
  on_screen "2 projets"
  shot 5-nouvelle-cle
fi

adb logcat -d > smoke/logcat.txt
if grep -A20 -E "FATAL EXCEPTION|ANR in $app" smoke/logcat.txt; then
  echo "::error::L'application a planté ou s'est bloquée"
  exit 1
fi
