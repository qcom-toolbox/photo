# Publier Calques

## Clé de signature

Les APK sont signés par la CI avec le secret de dépôt `SIGNING_KEY` : un fichier PKCS12 en base64, alias
`calques`, mot de passe `calques-release`. Sans ce secret, rien n'est publié.

- Conservez une copie de la clé en lieu sûr. Perdue, plus aucune mise à jour ne sera possible.
- Ne la mettez jamais dans le dépôt.
- `signing/calques.lineage` ne contient que des certificats publics. Il permet aux toutes premières
  installations, signées avec une clé abandonnée, de se mettre à jour.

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
