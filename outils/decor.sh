#!/bin/bash
# Fabrique la planche d'images du décor de l'hémicycle à partir de photos libres de Wikimedia Commons.
# Usage : outils/decor.sh DOSSIER, où DOSSIER contient :
#   o0.jpg  « Hemicycle palais bourbon.jpg », NonOmnisMoriar, CC BY-SA 3.0
#   o2.jpg  « Tribune hemicycle palais bourbon.jpg », NonOmnisMoriar, CC BY-SA 3.0
#   o9.jpg  « Hemicycle of the French National Assembly at the Palais Bourbon in Paris, July 2026 01.jpg », Dev Jadiya, CC BY-SA 4.0
# Les emplacements sont ceux de `Zone`, dans android/app/src/main/java/fr/siege578/ui/Decor.kt.
set -euo pipefail
sortie="$(cd "$(dirname "$0")/.." && pwd)/android/app/src/main/assets/decor.webp"
cd "$1"
entrees=() filtre="color=black:s=1024x688:d=1,format=rgb24[f0];color=white:s=16x16:d=1,format=rgb24[blanc];[f0][blanc]overlay=200:624[f1]" n=1
# photo, coins (haut gauche, haut droite, bas gauche, bas droite), taille et place dans la planche, réglage de lumière
morceau() {
  local w=${10} h=${11}
  entrees+=(-i "$1.jpg")
  filtre+=";[$((n - 1)):v]perspective=$2:$3:$4:$5:$6:$7:$8:$9:interpolation=cubic:sense=source,scale=$w:$h:flags=area,${14:-null},format=rgb24[m$n];[f$n][m$n]overlay=${12}:${13}[f$((n + 1))]"
  n=$((n + 1))
}
morceau o9 1150 560 2500 645 1185 935 2515 945    512 140 0 0                               # fronton et statues
morceau o9 1185 935 2515 945 1245 1435 2535 1370  512 200 0 144                             # niches et tapisserie
morceau o9 1245 1455 2535 1385 1250 1665 2530 1580 512 96 0 348                             # bas-relief
morceau o0 2720 1836 3132 1801 2780 2876 3300 2816 180 360 516 0 eq=gamma=1.35              # galerie du public
morceau o0 2140 1826 2575 1836 2115 2876 2620 2876 180 360 700 0 eq=gamma=1.35              # galerie à l'horloge
morceau o9 435 935 838 935 540 1495 910 1462      140 184 884 0 eq=gamma=1.3                # tenture
morceau o9 575 1515 1100 1480 600 1750 1110 1750  138 90 884 188                            # porte
morceau o0 2785 2901 3520 2848 2790 3086 3525 3026 320 80 0 448                             # balcon
morceau o0 2620 1406 3140 1336 2625 1761 3145 1691 256 176 324 448                          # corniche de la colonnade
morceau o9 430 780 1130 795 435 930 1180 935      256 64 584 448                            # corniche du fond
morceau o0 1768 1075 2980 1075 1768 1370 2980 1370 320 80 0 532                             # fresques
morceau o2 326 798 4353 827 272 2990 4372 2990    320 168 584 516                           # tribune de l'orateur
morceau o2 1531 254 3094 254 1531 780 3094 780    160 54 0 616 eq=gamma=1.3                 # bureau du président
ffmpeg -loglevel error -y "${entrees[@]}" -filter_complex "$filtre" -map "[f$n]" -frames:v 1 -c:v libwebp -quality 86 "$sortie"
