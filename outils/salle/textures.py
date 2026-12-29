"""Découpe et redresse les photos de la salle en textures.

Usage : python textures.py PHOTOS SORTIE
Demande Pillow et numpy. Les photos et leurs auteurs sont dans `photos.md`, avec le nom à donner à chaque fichier.
"""
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter, ImageOps

# nom : photo, coins (haut gauche, haut droite, bas gauche, bas droite), taille, puis réglages :
# `creux` haut et bas (flèche des bords courbes, en pixels), `gain` rouge, vert, bleu, `gamma`.
MORCEAUX = {
    "tapisserie": ("perchoir", (405, 520), (1480, 680), (245, 1145), (1525, 1285), (1600, 1120), dict(gamma=1.15)),
    "bas_relief": ("perchoir", (185, 1310), (1560, 1455), (75, 1660), (1620, 1790), (1500, 420), {}),
    "bas_relief_centre": ("o9", (1662, 1450), (2185, 1422), (1662, 1600), (2190, 1565), (1500, 420), {}),
    "tribune": ("o2", (480, 880), (3375, 895), (440, 2385), (3400, 2375), (2000, 1030), dict(gain=(0.95, 1.02, 1.12))),
    "bureau": ("o2", (1270, 210), (2555, 220), (1265, 640), (2560, 650), (1280, 430), dict(gamma=1.25)),
    "couronne": ("decor1", (0, 0), (1919, 0), (0, 1439), (1919, 1439), (800, 600), dict(gain=(0.95, 1.05, 1.2))),
    "fresque_large": ("o0", (1775, 1020), (2930, 1020), (1730, 1345), (2985, 1345), (1200, 380),
                      dict(creux=(55, 65), gain=(0.86, 1.04, 1.02), gamma=0.85)),
    "fresque_etroite": ("o0", (3125, 1010), (3380, 925), (3190, 1310), (3480, 1235), (400, 400),
                        dict(gain=(0.86, 1.04, 1.02), gamma=0.85)),
    "balcon_long": ("o0", (2815, 2900), (3325, 2865), (2830, 3065), (3345, 3025), (900, 280), dict(gain=(0.95, 1.02, 1.2))),
    "balcon_court": ("o0", (3355, 2870), (3480, 2850), (3375, 3010), (3505, 2990), (260, 280), dict(gain=(0.95, 1.02, 1.2))),
    "loge": ("o0", (2715, 2185), (3190, 2135), (2735, 2375), (3215, 2320), (900, 330), dict(creux=(8, 8), gamma=1.35)),
    "loge_horloge": ("o0", (2140, 2190), (2590, 2190), (2130, 2370), (2600, 2370), (900, 330), dict(gamma=1.35)),
    "sous_loge": ("o0", (2130, 2380), (2600, 2380), (2135, 2570), (2610, 2570), (900, 330), dict(gamma=1.6)),
    "plafond_loge": ("o0", (2205, 1830), (2520, 1830), (2190, 1930), (2530, 1930), (700, 240), dict(gamma=1.2)),
    "voussure": ("plaf3", (330, 440), (1590, 455), (375, 880), (1545, 890), (1400, 560), dict(gamma=1.6)),
    "voussure_rinceaux": ("h3", (890, 60), (1190, 60), (935, 520), (1235, 480), (420, 640), dict(gamma=1.5)),
    "attique": ("plaf3", (385, 960), (1550, 965), (370, 1080), (1560, 1080), (1300, 190), dict(gamma=1.4)),
    "attique_cote": ("o9", (1240, 607), (1505, 627), (1240, 745), (1505, 768), (460, 240), dict(gamma=1.1)),
    "tenture": ("h3", (885, 905), (1480, 800), (858, 1590), (1610, 1490), (900, 1100), dict(gamma=1.35, gain=(0.95, 1.05, 1.0))),
    "niche_gauche": ("o9", (1278, 940), (1545, 962), (1290, 1415), (1548, 1400), (560, 960), {}),
    "niche_droite": ("o9", (2250, 955), (2430, 960), (2252, 1385), (2430, 1360), (560, 960), {}),
    "marbre_rouge": ("h3", (900, 1680), (1660, 1650), (900, 2000), (1700, 1960), (900, 400), dict(gain=(0.82, 0.95, 1.05))),
    "marbre_jaune": ("micro", (1110, 190), (1500, 190), (1110, 385), (1500, 385), (800, 400), dict(gamma=1.1)),
    "marbre_blanc": ("o2", (3410, 960), (3555, 960), (3410, 2340), (3565, 2340), (240, 1700), dict(gain=(0.93, 1.03, 1.15))),
}


def passage(coins, l, h):
    """Homographie de l'image de sortie vers la photo."""
    a, b = [], []
    for (u, v), (x, y) in zip(((0, 0), (l, 0), (0, h), (l, h)), coins):
        a += [[u, v, 1, 0, 0, 0, -u * x, -v * x], [0, 0, 0, u, v, 1, -u * y, -v * y]]
        b += [x, y]
    return np.append(np.linalg.solve(np.array(a, float), np.array(b, float)), 1).reshape(3, 3)


def redresser(photo, coins, taille, creux=(0, 0), gain=(1, 1, 1), gamma=1.0):
    l, h = taille
    v, u = np.mgrid[0:h, 0:l] + 0.5
    x, y, w = np.tensordot(passage(coins, l, h), np.stack([u, v, np.ones_like(u)]), 1)
    x, y = x / w, y / w + 4 * (u / l) * (1 - u / l) * (creux[0] * (1 - v / h) + creux[1] * v / h)
    x, y = np.clip(x - 0.5, 0, photo.shape[1] - 1.001), np.clip(y - 0.5, 0, photo.shape[0] - 1.001)
    i, j = x.astype(int), y.astype(int)
    fx, fy = (x - i)[..., None], (y - j)[..., None]
    c = (photo[j, i] * (1 - fx) + photo[j, i + 1] * fx) * (1 - fy) + (photo[j + 1, i] * (1 - fx) + photo[j + 1, i + 1] * fx) * fy
    c = np.clip(c / 255 * np.array(gain), 0, 1) ** (1 / gamma)
    return Image.fromarray((c * 255 + 0.5).astype(np.uint8))


def main(photos, sortie):
    sortie.mkdir(parents=True, exist_ok=True)
    lues = {}
    taches = []
    for nom, (photo, *coins, taille, reglages) in MORCEAUX.items():
        if photo not in lues:
            image = ImageOps.exif_transpose(Image.open(photos / f"{photo}.jpg")).convert("RGB")
            # Les coins sont relevés sur ces largeurs.
            largeur = {"o0": 4718, "o2": 3840, "o9": 4000}.get(photo, 1920)
            if image.width != largeur:
                image = image.resize((largeur, round(image.height * largeur / image.width)), Image.LANCZOS)
            lues[photo] = np.asarray(image, float)
        taches.append((nom, lues[photo], coins, taille, reglages))
    with ThreadPoolExecutor(6) as equipe:
        list(equipe.map(lambda t: redresser(*t[1:4], **t[4]).save(sortie / f"{t[0]}.png"), taches))
    # Sur la photo la plus fine, le bureau du président cache le bas du relief : l'autre photo le complète.
    fin, large = Image.open(sortie / "bas_relief.png"), Image.open(sortie / "bas_relief_centre.png")
    a, b = np.asarray(fin, float), np.asarray(large, float)
    b = np.clip((b - b.mean((0, 1))) * (a[:, :400].std() / b.std()) + a[:, :400].mean((0, 1)), 0, 255)
    masque = Image.new("L", fin.size)
    masque.paste(255, (int(fin.width * 0.36), int(fin.height * 0.2), int(fin.width * 0.8), fin.height))
    Image.composite(Image.fromarray(b.astype(np.uint8)), fin, masque.filter(ImageFilter.GaussianBlur(14))).save(sortie / "bas_relief.png")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
