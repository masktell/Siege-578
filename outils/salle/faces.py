"""Contrôle les six faces calculées par `salle.py`, puis les convertit pour l'application.

Usage : python faces.py RENDUS SORTIE [CONTROLE.jpg]
CONTROLE.jpg : les six vues telles que le téléphone les montrera, reconstituées depuis les fichiers convertis.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageOps

# Convention des textures cube : direction d'un point de la face, s vers la droite et t vers le bas, de -1 à 1.
DIRECTIONS = {
    "px": lambda s, t: (1, -t, -s), "nx": lambda s, t: (-1, -t, s), "py": lambda s, t: (s, 1, t),
    "ny": lambda s, t: (s, -1, -t), "pz": lambda s, t: (s, -t, 1), "nz": lambda s, t: (-s, -t, -1),
}


def lire(faces, d):
    """Couleur de la salle dans des directions, comme le fait OpenGL."""
    d = np.asarray(d, float)
    x, y, z = np.moveaxis(d, -1, 0)
    ax, ay, az = abs(x), abs(y), abs(z)
    resultat = np.zeros(d.shape)
    for nom, choix, m, s, t in (
        ("px", (ax >= ay) & (ax >= az) & (x > 0), ax, -z, -y), ("nx", (ax >= ay) & (ax >= az) & (x <= 0), ax, z, -y),
        ("py", (ay > ax) & (ay >= az) & (y > 0), ay, x, z), ("ny", (ay > ax) & (ay >= az) & (y <= 0), ay, x, -z),
        ("pz", (az > ax) & (az > ay) & (z > 0), az, x, -y), ("nz", (az > ax) & (az > ay) & (z <= 0), az, -x, -y),
    ):
        n = faces[nom].shape[0]
        i = np.clip(((t[choix] / m[choix] + 1) / 2 * n).astype(int), 0, n - 1)
        j = np.clip(((s[choix] / m[choix] + 1) / 2 * n).astype(int), 0, n - 1)
        resultat[choix] = faces[nom][i, j]
    return resultat


def raccords(faces):
    """Pour chaque bord de face : écart moyen, sur 255, avec les pixels voisins de l'autre face, et contraste normal à cet endroit."""
    n = faces["px"].shape[0]
    k = (np.arange(n) + 0.5) / n * 2 - 1
    dedans, bord, dehors = 1 - 3 / n, 1 - 1 / n, 1 + 1 / n
    ecarts = []
    for nom, f in DIRECTIONS.items():
        for cote in (lambda v, u: (v, u), lambda v, u: (-v, u), lambda v, u: (u, v), lambda v, u: (u, -v)):
            def ligne(v):
                return np.stack(np.broadcast_arrays(*(np.asarray(c, float) for c in f(*np.broadcast_arrays(*cote(np.float64(v), k))))), -1)
            a, b, c = (lire(faces, ligne(v)) for v in (dedans, bord, dehors))
            ecarts.append((abs(b - c).mean(), abs(a - b).mean()))
    return ecarts


def vue(faces, regard, haut, angle=75, taille=(500, 800)):
    regard, haut = np.array(regard, float), np.array(haut, float)
    droite = np.cross(regard, haut)
    l, h = taille
    f = np.tan(np.radians(angle / 2)) / (h / 2)
    y, x = np.mgrid[0:h, 0:l] + 0.5
    d = regard + ((x - l / 2) * f)[..., None] * droite - ((y - h / 2) * f)[..., None] * haut
    return Image.fromarray(lire(faces, d).astype(np.uint8))


def main(rendus, sortie, controle=None):
    sortie.mkdir(parents=True, exist_ok=True)
    for nom in DIRECTIONS:
        # OpenGL range les faces vues du dehors : l'image vue du siège y est en miroir.
        image = ImageOps.mirror(Image.open(rendus / f"{nom}.png").convert("RGB"))
        image.save(sortie / f"{nom}.webp", quality=85, method=4)
    faces = {nom: np.asarray(Image.open(sortie / f"{nom}.webp").convert("RGB"), float) for nom in DIRECTIONS}
    ecarts = raccords(faces)
    print(f"Raccords : écart moyen de {max(e for e, _ in ecarts):.1f} au plus ; {sum(f.stat().st_size for f in sortie.glob('*.webp')) / 1e6:.1f} Mo")
    if controle:
        planche = Image.new("RGB", (1500, 1600))
        for i, (nom, regard, haut) in enumerate((
            ("face", (0, 0, -1), (0, 1, 0)), ("gauche", (-1, 0, 0), (0, 1, 0)), ("droite", (1, 0, 0), (0, 1, 0)),
            ("arrière", (0, 0, 1), (0, 1, 0)), ("haut", (0, 1, 0), (0, 0, 1)), ("bas", (0, -1, 0), (0, 0, -1)),
        )):
            planche.paste(vue(faces, regard, haut), (i % 3 * 500, i // 3 * 800))
            ImageDraw.Draw(planche).text((i % 3 * 500 + 8, i // 3 * 800 + 8), nom, fill="yellow")
        planche.save(controle, quality=90)
    # Deux faces calculées à part ne sont jamais identiques au pixel près : on compare au contraste de l'image.
    assert all(ecart < 3 * contraste + 3 for ecart, contraste in ecarts), "les faces ne se raccordent pas"


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]), *sys.argv[3:4])
