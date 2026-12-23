<p align="center"><img src="fastlane/metadata/android/fr-FR/images/icon.png" width="96" alt=""></p>

# Calques

Éditeur de photos par calques pour Android 10 et plus : photos, texte, dessin, SVG et PSD.
Libre, sans publicité, sans connexion à Internet.

**[Télécharger l'APK](../../releases)** · [Nouveautés](CHANGELOG.md) · [Confidentialité](PRIVACY.md) · [Contribuer](CONTRIBUTING.md)

<p align="center">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/1.png" width="24%" alt="Galerie de projets">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/2.png" width="24%" alt="Éditeur">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/3.png" width="24%" alt="Réglages du texte">
  <img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/4.png" width="24%" alt="Dessin">
</p>

## Fonctions

- **Galerie de projets** : sauvegarde automatique, miniatures, renommer, dupliquer, supprimer.
- **Calques** : photos, textes, dessins, formes, SVG. Ordre, visibilité, verrouillage, opacité,
  17 modes de fusion, fusion vers le bas. Annuler / rétablir.
  Dans la barre de gauche, un appui long puis un glissement change la hauteur d'un calque.
- **Gestes** : déplacer, pincer, tourner, étirer, avec aimantation au centre, aux bords et à 45°.
- **Détourage** : gomme, baguette magique, lasso garder / enlever, et restauration même après coup.
- **Texte** : 12 polices incluses, import TTF/OTF, contour, fond, espacements, gras, italique.
- **Dessin** : pinceau, surligneur, néon, gomme, remplissage, lignes, flèches, formes, pipette.
- **SVG / SVGZ** : restent vectoriels, donc nets à toutes les tailles.
- **Effets** : couleurs, ombre portée, miroir, recadrage du calque ou de la toile.
- **Export** : PNG, JPEG, WebP, PSD. Enregistrement ou partage.

## PSD

À l'export, chaque calque devient un calque de pixels avec son nom, son opacité et son mode de fusion.
Le fichier contient aussi les données propres à Calques : en le rouvrant ici, les textes, formes et SVG
redeviennent modifiables, sauf ceux dont les pixels ont été retouchés dans un autre logiciel.

À l'import : PSD et PSB, RVB / gris / CMJN, 8 ou 16 bits. Groupes et masques sont aplatis dans chaque
calque. Les textes créés dans Photoshop arrivent en image. Calques de réglage et effets de calque
Photoshop sont ignorés.

## Versions

- **Stable** (`Calques-X.Y.Z.apk`) : à préférer, publiée dans les [releases](../../releases).
- **Pré-release** (`build-N`), à chaque push : `release` est la version normale, `debug` est « Calques bêta »,
  installable à côté.

Un nouvel APK s'installe par-dessus l'ancien du même type sans rien perdre. La CI le vérifie sur un
émulateur (`.github/smoke.sh`).

Publication et clé de signature : [docs/PUBLICATION.md](docs/PUBLICATION.md).
Vérifier un APK : [SECURITY.md](SECURITY.md).

## Développement

```sh
./gradlew testDebugUnitTest   # tests, captures d'écran dans app/build/screens
./gradlew assembleDebug
```

- `model/` : document immuable, base de l'annulation et de la sauvegarde
- `render/` : unique moteur de dessin, partagé par l'écran, les miniatures et les exports
- `psd/` : lecture et écriture PSD
- `image/` : pinceaux, lasso, baguette
- `editor/`, `home/`, `ui/` : interface Compose

Les polices incluses viennent de Google Fonts, sous licence SIL OFL (Apache 2.0 pour Permanent Marker) ;
détail dans `app/src/main/assets/licences-polices.txt`.

## Licence

[MIT](LICENSE). Les composants et polices tiers gardent leur propre licence, consultable dans l'application.

Projet indépendant, sans lien avec PhotoLayers ni Adobe.
