"""Monte la vidéo en boucle des personnes à partir des images d'`animer.py`.

Usage : python monter.py IMAGES SORTIE        (Pillow et ffmpeg nécessaires)
SORTIE reçoit `personnes.mp4` et `personnes.json` : pour chaque vignette, sa direction dans le repère de l'application
(y en haut, -z vers l'estrade), ses demi-tangentes et sa place dans la vidéo, de 0 à 1.
"""
import json
import math
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

DUREE, CADENCE = 10, 24


def main(images, sortie):
    images, sortie = Path(images), Path(sortie)
    plan = json.loads((images / "cadres.json").read_text(encoding="utf-8"))
    suite = sorted(images.glob("[0-9]*.png"))
    n = len(suite)
    assert [int(p.stem) for p in suite] == list(range(n)) and n % DUREE == 0, "images manquantes"
    (l, h), (ox, oy, _) = plan["taille"], plan["oeil"]
    cap = math.atan2(ox, 1.0 - oy)
    vignettes = []
    for c in plan["cadres"]:
        x, y, z = c["direction"]
        # L'inverse de `camera_de_face` : la face avant vise la tribune.
        direction = [math.cos(cap) * x + math.sin(cap) * y, z, math.sin(cap) * x - math.cos(cap) * y]
        (px, py), (pl, ph) = c["place"], c["taille"]
        vignettes.append(dict(gens=c["gens"], direction=[round(v, 6) for v in direction], demi=[round(v, 6) for v in c["demi"]],
                              place=[round(v, 6) for v in (px / l, py / h, (px + pl) / l, (py + ph) / h)]))
    sortie.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as d:
        # Quelques images de la boucle avant et après : le mouvement calculé entre deux images passe aussi par la reprise.
        marge = n // DUREE
        for k in range(n + 4 * marge):
            shutil.copy(suite[(k - marge) % n], Path(d) / f"{k:04d}.png")
        filtre = (f"minterpolate=fps={CADENCE}:mi_mode=mci:mc_mode=aobmc:me_mode=bidir:vsbmc=1:scd=none,trim=start_frame={CADENCE}:end_frame={CADENCE * (1 + DUREE)},"
                  "setpts=PTS-STARTPTS,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(marge), "-i", str(Path(d) / "%04d.png"), "-vf", filtre, "-c:v", "libx264", "-preset", "slow", "-crf", "20",
                        "-bf", "0", "-g", "48", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv", "-movflags", "+faststart", "-an", str(sortie / "personnes.mp4")], check=True)
    compte = subprocess.run(["ffprobe", "-v", "error", "-count_frames", "-show_entries", "stream=nb_read_frames", "-of", "csv=p=0", str(sortie / "personnes.mp4")], check=True, capture_output=True, text=True)
    assert int(compte.stdout.strip().strip(",")) == DUREE * CADENCE, "la boucle n'est pas complète"
    (sortie / "personnes.json").write_text(json.dumps(dict(vignettes=vignettes)), encoding="utf-8")
    print(len(vignettes), "vignettes,", n, "images,", round((sortie / "personnes.mp4").stat().st_size / 1e6, 2), "Mo")


if __name__ == "__main__":
    main(*sys.argv[1:])
