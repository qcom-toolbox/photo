# Contribuer

Les tickets et pull requests sont bienvenus, en français ou en anglais.

1. Ouvrez un ticket avant un changement important.
2. Il faut un JDK 21 et le SDK Android 36.
3. Vérifiez avec `./gradlew testDebugUnitTest assembleDebug`. Les tests déposent des captures dans `app/build/screens`.
4. Ajoutez un test pour tout nouveau comportement, et une ligne dans `CHANGELOG.md`.

Tout ce qui s'affiche passe par `render/LayerRenderer.kt` : c'est ce qui garantit qu'un export est identique à l'écran.

Vos contributions sont publiées sous la licence MIT du projet.
