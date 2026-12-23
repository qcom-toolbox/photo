# Calques

Éditeur de photos par calques pour Android (10 et plus), dans l'esprit de PhotoLayers, avec en plus
le texte, le dessin, les images vectorielles, le format PSD et une galerie de projets.

## Fonctions

- **Galerie de projets** : sauvegarde automatique, miniatures, renommer, dupliquer, supprimer.
- **Calques** : photos, textes, dessins, formes, SVG. Ordre, visibilité, verrouillage, opacité,
  17 modes de fusion, fusion vers le bas. Annuler / rétablir.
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

Chaque push produit une [pré-release](../../releases) avec deux APK :

| APK | Usage |
| --- | --- |
| `Calques-N-release.apk` | version normale |
| `Calques-N-debug.apk` | « Calques bêta », installable à côté |

Un nouvel APK s'installe par-dessus l'ancien du même type sans rien perdre : la signature est fixe et le
numéro de version suit celui de la CI.

La CI installe aussi chaque APK release sur un émulateur, par-dessus la version précédente, et vérifie
qu'un projet existant est toujours là (`.github/smoke.sh`).

### Signature

La clé `signing/calques.p12` et son mot de passe sont versionnés pour que tout fonctionne sans secret à
configurer. **Gardez ce dépôt privé** : quiconque possède la clé peut signer un APK accepté comme une mise
à jour. Pour une publication sur le Play Store, utilisez une autre clé. Ne supprimez pas ce fichier : sans
lui, il faudrait désinstaller l'application pour la mettre à jour.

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
