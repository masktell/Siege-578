#!/usr/bin/env bash
# Envoie l'état du robot sur GitHub. Vital : sans lui, des pages déjà payées seraient demandées de nouveau.
# Lancé par le robot autour de chaque demande payante, puis à la fin de l'exécution. Attend la variable BRANCHE.
set -eo pipefail
cd "$(dirname "$0")/.."

rm -f donnees/etat.json.tmp
if [ ! -f donnees/etat.json ]; then
  echo "Aucun état à enregistrer."
  exit 0
fi
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git add -- donnees/etat.json
if [ -f donnees/dernier-passage.txt ]; then git add -- donnees/dernier-passage.txt; fi
if ! git diff --cached --quiet; then git commit -q -m "chore: état du préparateur [skip ci]"; fi
# Un envoi manqué plus tôt laisse un commit local : il part ici, même si l'état n'a pas changé depuis.
if [ "$(git rev-list --count "origin/$BRANCHE..HEAD")" = 0 ]; then
  echo "L'état n'a pas changé : rien à enregistrer."
  exit 0
fi
for essai in 1 2 3 4 5; do
  if git pull -q --rebase origin "$BRANCHE" && git push -q origin "HEAD:$BRANCHE"; then
    echo "État enregistré (essai $essai)."
    exit 0
  fi
  git rebase --abort 2>/dev/null || true
  if [ "$essai" -lt 5 ]; then
    echo "Essai $essai échoué, nouvelle tentative dans $((essai * 5)) s."
    sleep $((essai * 5))
  fi
done
echo "L'état n'a pas pu être envoyé sur GitHub."
exit 1
