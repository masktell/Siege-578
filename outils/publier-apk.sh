#!/bin/bash
# Publie l'APK de la version inscrite dans android/app/build.gradle.kts, une fois le code envoyé sur main.
# Le lien du README mène toujours au dernier APK publié. À lancer depuis Git Bash : outils/publier-apk.sh
set -euo pipefail
cd "$(dirname "$0")/.."
racine=$PWD
export PATH="$HOME/scoop/shims:$PATH"
export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot}"
depot=masktell/Siege-578

version=v$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' android/app/build.gradle.kts)
[ -z "$(git status --porcelain)" ] || { echo "Des changements ne sont pas enregistrés." >&2; exit 1; }
git fetch -q origin
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "Le code n'est pas celui de main sur GitHub." >&2; exit 1; }
if gh release view "$version" -R "$depot" >/dev/null 2>&1; then
  echo "$version est déjà publiée : augmentez versionCode et versionName." >&2; exit 1
fi

# Tout est recompilé : un reste d'une autre branche donnerait un APK qui plante.
(cd android && ./gradlew clean testDebugUnitTest assembleRelease --no-build-cache --console=plain -q)

travail=$(mktemp -d)
trap 'rm -rf "$travail"' EXIT
cp android/app/build/outputs/apk/release/app-release.apk "$travail/siege-578.apk"
unzip -q "$travail/siege-578.apk" -d "$travail/contenu"
# Lien de dépôt pCloud, dossier personnel du PC, adresse mail de Git, clé d'API : rien de cela ne doit y être.
# Le lien de lecture, lui, fait partie de l'application.
utilisateur=$(basename "$HOME")
{
  printf '%s\n' "Users/$utilisateur" "Users\\$utilisateur" "sk-ant-"
  git config user.email
} > "$travail/interdits"
if grep -raqF -f "$travail/interdits" "$travail/contenu" ||
  grep -raqE 'puplink[^"]{0,12}code=[A-Za-z0-9_-]{8,}' "$travail/contenu"; then
  echo "PUBLICATION BLOQUÉE : une donnée personnelle est dans l'APK." >&2
  exit 1
fi

notes=${1:-"Nouvelle version."}
gh release create "$version" "$travail/siege-578.apk" -R "$depot" --target "$(git rev-parse HEAD)" \
  --title "Version ${version#v}" --notes "$notes"
