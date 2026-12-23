#!/usr/bin/env bash
# Prépare dist/ : APK nommés, signés par la clé publique du projet si le secret existe.
# Usage : sign.sh numero   (SIGNING_KEY : fichier PKCS12 en base64, facultatif)
set -euo pipefail
tools=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
mkdir -p dist
if [ -n "${SIGNING_KEY:-}" ]; then
  key=$(mktemp)
  trap 'rm -f "$key"' EXIT
  base64 -di <<<"$SIGNING_KEY" > "$key"
fi
for type in release debug; do
  in=app/build/outputs/apk/$type/app-$type.apk
  out=dist/Calques-$1-$type.apk
  if [ -n "${SIGNING_KEY:-}" ]; then
    # Le fichier « lineage » prouve le passage de l'ancienne clé à la nouvelle : les applications
    # déjà installées acceptent la mise à jour. Android 10 minimum, donc schéma v3 seul.
    "${tools}apksigner" sign --ks "$key" --ks-type PKCS12 --ks-pass pass:calques-release \
      --lineage signing/calques.lineage --rotation-min-sdk-version 28 --min-sdk-version 29 \
      --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false --out "$out" "$in"
    # Une autre signature empêcherait la mise à jour sans désinstallation.
    "${tools}apksigner" verify --min-sdk-version 29 --print-certs "$out" | grep "SHA-256" | grep -qF "$(cat signing/certificate-public.sha256)"
    echo "$out signé avec la clé publique du projet"
  else
    # Contribution externe : sans secret, l'APK garde une clé de débogage et n'est jamais publié.
    cp "$in" "$out"
  fi
done
