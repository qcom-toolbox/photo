#!/usr/bin/env bash
# Usage : publish.sh pre|stable   (APK dans dist/)
set -euo pipefail
n=$GITHUB_RUN_NUMBER
if [ "$1" = stable ]; then
  version=$(sed -n 's/^appVersion=//p' gradle.properties)
  tag=v$version title="Calques $version"
  cp "dist/Calques-$n-release.apk" "Calques-$version.apk"
  files=("Calques-$version.apk") flags=(--latest)
  awk -v v="## $version" '$0 == v {on=1; next} /^## /{on=0} on' CHANGELOG.md > notes.md
  if ! grep -q '[^[:space:]]' notes.md; then
    echo "::error::CHANGELOG.md n'a pas de section « ## $version »"; exit 1
  fi
else
  tag=build-$n title="Calques, build $n"
  files=(dist/*.apk) flags=(--prerelease)
  {
    echo "$MESSAGE"
    echo
    echo "---"
    echo "- **release** : la version à installer au quotidien (rapide et légère)."
    echo "- **debug** : « Calques bêta », s'installe à côté de l'autre, pour diagnostiquer un problème."
    echo
    echo "Chaque APK s'installe par-dessus le précédent du même type, sans perdre les projets."
    echo
    echo "Branche \`$GITHUB_REF_NAME\`, commit $GITHUB_SHA"
  } > notes.md
fi
publish() {
  gh release create "$tag" "${files[@]}" --repo "$GITHUB_REPOSITORY" "${flags[@]}" --title "$title" --notes-file notes.md "$@"
}
# GitHub refuse de créer une étiquette sur un commit dont les workflows diffèrent de la branche
# par défaut. Une pré-release sort alors quand même, le commit restant cité dans ses notes.
publish --target "$GITHUB_SHA" || { [ "$1" = pre ] && publish; }
