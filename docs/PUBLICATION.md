# Publier Calques

## Avant de rendre le dépôt public (une seule fois)

La clé `signing/calques.p12` est dans l'historique Git : une fois le dépôt public, tout le monde l'aura.
La CI sait passer à une clé privée **sans désinstaller l'application**, grâce à la rotation de clé d'Android.

1. *Settings → Secrets and variables → Actions → Repository secrets → New repository secret*
   (pas un secret d'environnement : le workflow ne le verrait pas)
2. Nom : `SIGNING_KEY`. Valeur : le contenu du fichier `SIGNING_KEY.txt`.
3. Conservez une copie de ce fichier en lieu sûr. Perdu, plus aucune mise à jour ne sera possible.
4. Lancez un build, installez son APK sur vos appareils, puis rendez le dépôt public.

Une fois un APK signé avec cette clé installé, ne supprimez plus le secret : Android refuserait les APK suivants.
Par sécurité, la CI refuse de publier depuis un dépôt public sans ce secret.

## Publier une version stable

1. Augmentez `appVersion` dans `gradle.properties` et ajoutez la section correspondante dans `CHANGELOG.md`.
2. *Actions → Build → Run workflow*, sur la branche `main`.

La CI teste, signe et crée la release `vX.Y.Z`. Chaque push continue de produire une pré-release `build-N`.

## Boutiques

Textes, icône et captures sont dans `fastlane/metadata/android`, format lu par F-Droid, IzzyOnDroid et fastlane.
Politique de confidentialité : `PRIVACY.md`. Le Play Store demande en plus un compte développeur et un fichier AAB
(`./gradlew bundleRelease`).

## Réglages GitHub conseillés une fois public

- *Settings → Security* : activer **Private vulnerability reporting**, utilisé par `SECURITY.md`.
- *Settings → Rules* : protéger `main` contre la suppression et la réécriture d'historique.
