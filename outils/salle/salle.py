"""Construit la salle des séances de l'Assemblée nationale dans Blender et en calcule des vues.

Usage : blender -b -P outils/salle/salle.py -- TEXTURES SORTIE VUE... [--taille N] [--echantillons N] [--personnes DOSSIER]
`--personnes DOSSIER` : ajoute les personnes préparées par `personnes.py`.
TEXTURES : dossier rempli par `textures.py`. VUE : px, nx, py, ny, pz ou nz (les faces du cube), ou une vue de contrôle.

En mètres ; x à droite, y vers l'estrade, z vers le haut, pour un député assis.
"""
import json
import math
import random
import sys
from math import cos, hypot, pi, sin
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Vector

ICI = Path(__file__).resolve().parent
sys.path.insert(0, str(ICI))
import matieres  # noqa: E402
import personnes  # noqa: E402
from matieres import matiere  # noqa: E402

# Le plan des sièges de l'application : 1 unité = 0,038 m autour de ce centre.
UNITE, CENTRE_X, CENTRE_Y = 0.038, 422, 420
RANGEE_1, ECART = 125 * UNITE, 24.6 * UNITE
MARCHE = 0.32

SALLE = 15.6      # rayon du mur en arc
MUR = 3.5         # le mur du fond
CORPS, SAILLIE = 6.84, 3.0  # demi-largeur et place du corps central
BAS_BALCON, HAUT_BALCON, HAUT_COLONNES, HAUT_CORNICHE = 4.95, 5.9, 11.2, 13.05
TRAVEES = 19
R_DOME, H_DOME, H_VOUTE, R_VERRIERE = 15.4, 7.6, 5.2, 8.0
PHI_FIN = math.acos(R_VERRIERE / R_DOME)
Z_VERRIERE = HAUT_CORNICHE + H_DOME * sin(PHI_FIN)
POLICE = "C:/Windows/Fonts/timesbd.ttf"

hasard = random.Random(578)


# --- Outils de géométrie -----------------------------------------------------------------------------------------------

class Maille:
    """Faces ajoutées une à une, avec leur matière et leur place dans l'image (en mètres, ou de 0 à 1 pour une photo)."""

    def __init__(self):
        self.points, self.faces, self.uv, self.mats, self.noms = [], [], [], [], []

    def face(self, points, mat, uv=None):
        n = len(self.points)
        self.points += [tuple(p) for p in points]
        self.faces.append(tuple(range(n, n + len(points))))
        if mat not in self.noms:
            self.noms.append(mat)
        self.mats.append(self.noms.index(mat))
        self.uv += uv or [(0, 0), (1, 0), (1, 1), (0, 1)][:len(points)]

    def boite(self, x0, x1, y0, y1, z0, z1, mat, dessus=None, repere=None):
        p = [Vector((x, y, z)) for z in (z0, z1) for y in (y0, y1) for x in (x0, x1)]
        if repere:
            p = [repere @ v for v in p]
        l, d, h = x1 - x0, y1 - y0, z1 - z0
        for coins, a, b, m in (((0, 1, 5, 4), l, h, mat), ((1, 3, 7, 5), d, h, mat), ((3, 2, 6, 7), l, h, mat), ((2, 0, 4, 6), d, h, mat),
                               ((4, 5, 7, 6), l, d, dessus or mat), ((2, 3, 1, 0), l, d, mat)):
            self.face([p[i] for i in coins], m, [(0, 0), (a, 0), (a, b), (0, b)])

    def objet(self, nom, lisse=None, biseau=0.0, matrice=None):
        me = bpy.data.meshes.new(nom)
        me.from_pydata(self.points, [], self.faces)
        for m in self.noms:
            me.materials.append(matiere(m))
        me.polygons.foreach_set("material_index", self.mats)
        couche = me.uv_layers.new()
        couche.data.foreach_set("uv", [c for uv in self.uv for c in uv])
        bm = bmesh.new()
        bm.from_mesh(me)
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        bm.to_mesh(me)
        bm.free()
        if lisse is not None:
            me.polygons.foreach_set("use_smooth", [True] * len(me.polygons))
            me.set_sharp_from_angle(angle=math.radians(lisse))
        o = poser(me, nom, matrice)
        if biseau:
            b = o.modifiers.new("biseau", "BEVEL")
            b.width, b.segments, b.limit_method = biseau, 3, "ANGLE"
            b.harden_normals = False
        return o


def poser(donnees, nom, matrice=None):
    o = bpy.data.objects.new(nom, donnees)
    if matrice:
        o.matrix_world = matrice
    bpy.context.scene.collection.objects.link(o)
    return o


def pol(r, a, z=0.0):
    return Vector((r * cos(a), r * sin(a), z))


def tourner(m, profil, a0, a1, n, fermer=False):
    """Fait tourner autour du centre de la salle un profil [(rayon, z, matière du segment suivant)]."""
    v = 0
    segments = list(zip(profil, profil[1:] + (profil[:1] if fermer else [])))
    for (r0, z0, mat), (r1, z1, *_) in segments:
        h = hypot(r1 - r0, z1 - z0)
        if mat and h > 1e-6:
            for i in range(n):
                a, b = a0 + (a1 - a0) * i / n, a0 + (a1 - a0) * (i + 1) / n
                r = max(r0, r1)
                m.face([pol(r0, a, z0), pol(r0, b, z0), pol(r1, b, z1), pol(r1, a, z1)], mat,
                       [(a * r, v), (b * r, v), (b * r, v + h), (a * r, v + h)])
        v += h


def bouts(m, profil, a, mat):
    m.face([pol(r, a, z) for r, z, *_ in profil], mat, [(r, z) for r, z, *_ in profil])


def suivre(m, chemin, profil):
    """Fait glisser un profil [(saillie, z, matière)] le long d'un chemin (x, y), la salle étant à droite."""
    pts = [Vector(p) for p in chemin]
    decales, long = [], [0.0]
    for i, p in enumerate(pts):
        av = (pts[i] - pts[i - 1]).normalized() if i else None
        ap = (pts[i + 1] - pts[i]).normalized() if i < len(pts) - 1 else None
        n1 = Vector((av.y, -av.x)) if av else None
        n2 = Vector((ap.y, -ap.x)) if ap else None
        n = (n1 + n2) / (1 + n1.dot(n2)) if n1 and n2 else (n1 or n2)
        decales.append(n)
        if i:
            long.append(long[-1] + (pts[i] - pts[i - 1]).length)
    v = 0
    for (d0, z0, mat), (d1, z1, *_) in zip(profil, profil[1:]):
        h = hypot(d1 - d0, z1 - z0)
        if mat:
            for i in range(len(pts) - 1):
                c = [pts[i] + decales[i] * d0, pts[i + 1] + decales[i + 1] * d0, pts[i + 1] + decales[i + 1] * d1, pts[i] + decales[i] * d1]
                m.face([(*c[0], z0), (*c[1], z0), (*c[2], z1), (*c[3], z1)], mat,
                       [(long[i], v), (long[i + 1], v), (long[i + 1], v + h), (long[i], v + h)])
        v += h


def tour(m, profil, n, matrice=Matrix(), galbe=None):
    """Objet tourné autour de son axe : profil [(rayon, z, matière)] ; `galbe(angle)` creuse des cannelures."""
    g = galbe or (lambda a: 1.0)
    v = 0
    for (r0, z0, mat), (r1, z1, *_) in zip(profil, profil[1:]):
        h = hypot(r1 - r0, z1 - z0)
        if mat:
            for i in range(n):
                a, b = 2 * pi * i / n, 2 * pi * (i + 1) / n
                c = [(r0, a, z0), (r0, b, z0), (r1, b, z1), (r1, a, z1)]
                m.face([matrice @ Vector((r * g(t) * cos(t), r * g(t) * sin(t), z)) for r, t, z in c], mat,
                       [(a * r0, v), (b * r0, v), (b * r0, v + h), (a * r0, v + h)])
        v += h


def fil(nom, lignes, rayon, mat, resolution=2):
    """Tubes le long de lignes de points."""
    c = bpy.data.curves.new(nom, "CURVE")
    c.dimensions, c.bevel_depth, c.bevel_resolution = "3D", rayon, resolution
    for ligne in lignes:
        s = c.splines.new("POLY")
        s.points.add(len(ligne) - 1)
        for p, q in zip(s.points, ligne):
            p.co = (*q, 1)
    c.materials.append(matiere(mat))
    return poser(c, nom)


def texte(nom, contenu, taille, mat, matrice, relief=0.002):
    c = bpy.data.curves.new(nom, "FONT")
    c.body, c.size, c.extrude, c.align_x, c.align_y = contenu, taille, relief, "CENTER", "CENTER"
    c.font = bpy.data.fonts.load(POLICE, check_existing=True)
    c.materials.append(matiere(mat))
    return poser(c, nom, matrice)


def cellule(m, S, long, haut, anneaux, fond, subdivision=4):
    """Panneau encadré sur la surface S(a, b, creux), a et b de 0 à 1. `anneaux` : [(distance au bord, creux, matière)]."""
    def lignes(taille):
        d = [0.0]
        for (e, _, _) in anneaux[1:]:
            d += [e / taille]
        dernier = d[-1]
        milieu = [dernier + (1 - 2 * dernier) * i / subdivision for i in range(1, subdivision)]
        return d + milieu + [1 - x for x in reversed(d)]

    A, B, k = lignes(long), lignes(haut), len(anneaux)
    creux = [c for _, c, _ in anneaux]

    def rang(i, n):
        return min(i, n - 1 - i, k - 1)

    a0, a1, b0, b1 = A[k - 1], A[-k], B[k - 1], B[-k]
    for i in range(len(A) - 1):
        for j in range(len(B) - 1):
            coins = [(i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1)]
            r = min(min(rang(x, len(A)), rang(y, len(B))) for x, y in coins)
            dedans = all(min(rang(x, len(A)), rang(y, len(B))) == k - 1 for x, y in coins)
            pts = [S(A[x], B[y], creux[min(rang(x, len(A)), rang(y, len(B)))]) for x, y in coins]
            if dedans:
                m.face(pts, fond, [((A[x] - a0) / (a1 - a0), (B[y] - b0) / (b1 - b0)) for x, y in coins])
            else:
                m.face(pts, anneaux[r][2], [(A[x] * long, B[y] * haut) for x, y in coins])


def panneau(m, xg, xd, y, zb, zh, mat, uv=((0, 0), (1, 1))):
    (u0, v0), (u1, v1) = uv
    m.face([(xg, y, zb), (xd, y, zb), (xd, y, zh), (xg, y, zh)], mat, [(u0, v0), (u1, v0), (u1, v1), (u0, v1)])


def cadre(m, xg, xd, y, zb, zh, l, e, mat):
    """Moulure en trois bandes autour d'un panneau du mur du fond."""
    for i, (d, f, s) in enumerate(((0, 0.35, 0.6), (0.35, 0.75, 1.0), (0.75, 1.0, 0.45))):
        a, b = l * d, l * f
        for x0, x1, z0, z1 in ((xg - b, xd + b, zh + a, zh + b), (xg - b, xd + b, zb - b, zb - a), (xg - b, xg - a, zb - a, zh + a), (xd + a, xd + b, zb - a, zh + a)):
            m.boite(x0, x1, y - e * s, y, z0, z1, mat)


# --- Les bancs ---------------------------------------------------------------------------------------------------------

def lire_sieges():
    places = json.loads((ICI.parents[1] / "android/app/src/main/assets/sieges.json").read_text(encoding="utf-8"))
    rangees = {}
    for numero, (px, py) in places.items():
        x, y = -(px - CENTRE_X) * UNITE, (py - CENTRE_Y) * UNITE
        a = math.atan2(y, x)
        if a > pi / 2:
            a -= 2 * pi
        r = hypot(x, y)
        rangees.setdefault(round((r - RANGEE_1) / ECART), []).append((a, int(numero)))
    groupes = []
    for i, sieges in sorted(rangees.items()):
        r = RANGEE_1 + i * ECART
        sieges.sort()
        suite = [sieges[0]]
        for s in sieges[1:]:
            if (s[0] - suite[-1][0]) * r < 0.8:
                suite.append(s)
            else:
                groupes.append((i, r, suite))
                suite = [s]
        groupes.append((i, r, suite))
    # Les bancs des ministres, au centre des deux premiers rangs, ne sont pas sur le plan des députés : numéros négatifs.
    k = 0
    for i, places in ((0, 3), (1, 4)):
        r = RANGEE_1 + i * ECART
        for milieu in (-102.5, -77.8, -53.3):
            suite = []
            for j in range(places):
                k += 1
                suite.append((math.radians(milieu) + (j - (places - 1) / 2) * 0.60 / r, -k))
            groupes.append((i, r, suite))
    return groupes


def limites(r, suite):
    """Bords de chaque place, d'un bout à l'autre du banc."""
    a = [s[0] for s in suite]
    demi = 0.29 / r
    return [a[0] - demi] + [(p + q) / 2 for p, q in zip(a, a[1:])] + [a[-1] + demi]


def face_au_centre(r, a, z):
    """Repère d'un siège : x vers la gauche du député, y vers le centre de la salle."""
    return Matrix.Translation(pol(r, a, z)) @ Matrix.Rotation(a + pi / 2, 4, "Z")


def modeles_de_siege():
    """Assise et dossier de velours, larges de 1 m et hauts à l'échelle ; chaque siège les met à sa largeur."""
    def coussin(nom, l, y0, y1, z0, z1, incl, bombe):
        bm = bmesh.new()
        bmesh.ops.create_cube(bm, size=1)
        o_me = bpy.data.meshes.new(nom)
        for v in bm.verts:
            v.co = Vector((v.co.x * l, y0 + (v.co.y + 0.5) * (y1 - y0), z0 + (v.co.z + 0.5) * (z1 - z0)))
            v.co.y -= incl * (v.co.z - z0)
        bmesh.ops.bevel(bm, geom=bm.edges[:], offset=0.022, segments=4, profile=0.6, affect="EDGES")
        bmesh.ops.subdivide_edges(bm, edges=[e for e in bm.edges if e.calc_length() > 0.2], cuts=5, use_grid_fill=True)
        for v in bm.verts:
            u = max(0, 1 - (2 * v.co.x / l) ** 2)
            if bombe == "z" and v.co.z > (z0 + z1) / 2:
                v.co.z += 0.018 * u
            if bombe == "y" and v.co.y > (y0 + y1) / 2 - incl * (v.co.z - z0):
                v.co.y += 0.015 * u * max(0, 1 - ((v.co.z - z0) / (z1 - z0) * 2 - 1) ** 2)
        bm.to_mesh(o_me)
        bm.free()
        o_me.materials.append(matiere("velours"))
        o_me.polygons.foreach_set("use_smooth", [True] * len(o_me.polygons))
        return o_me
    l = 0.56
    return (coussin("assise", l, -0.20, 0.24, 0.33, 0.47, 0, "z"), coussin("dossier", l + 0.012, -0.265, -0.205, 0.40, 1.03, 0.10, "y"),
            coussin("assise_relevee", l, -0.17, -0.05, 0.42, 0.85, 0.08, "y"))


def boitier(ouvert):
    """Le boîtier de vote ; y vers l'avant du pupitre."""
    m = Maille()
    m.boite(-0.085, 0.085, 0.0, 0.075, 0, 0.006, "noir")
    if ouvert:
        m.boite(-0.085, 0.085, -0.078, -0.003, 0, 0.004, "noir")
        m.boite(-0.085, 0.085, -0.004, 0.0, 0, 0.009, "acier")
        for x in (-0.045, 0, 0.045):
            m.boite(x - 0.015, x + 0.015, 0.018, 0.048, 0.006, 0.012, "encre")
            m.boite(x - 0.0105, x + 0.0105, 0.0225, 0.0435, 0.012, 0.016, "touche")
    else:
        m.boite(-0.085, 0.085, 0.0, 0.075, 0.006, 0.012, "noir")
    return m.objet("boitier", biseau=0.0015).data


def bancs(groupes, oeil, occupes=()):
    """Pose les bancs ; rend le nombre de sièges et le repère de chacun."""
    reperes = {}
    assise, dossier, relevee = modeles_de_siege()
    ferme, ouvert = boitier(False), boitier(True)
    for o in [o for o in bpy.data.objects if o.name.startswith("boitier")]:
        bpy.data.objects.remove(o)
    bois_m, micros, poses = Maille(), [], 0
    pied = Maille()
    for i, r, suite in groupes:
        h = i * MARCHE
        bords = limites(r, suite)
        a0, a1 = bords[0], bords[-1]
        n = max(2, round((a1 - a0) * r / 0.18))
        # Dossier : montant de bois, corniche moulurée, et la face arrière côté pupitre suivant.
        dos = [(r + 0.265, h, "bois_sombre"), (r + 0.265, h + 1.03, "bois"), (r + 0.225, h + 1.035, "bois"), (r + 0.222, h + 1.06, "bois"),
               (r + 0.235, h + 1.07, "bois"), (r + 0.235, h + 1.135, "bois"), (r + 0.215, h + 1.145, "bois"), (r + 0.205, h + 1.165, "bois"),
               (r + 0.205, h + 1.185, "bois"), (r + 0.36, h + 1.185, "bois"), (r + 0.37, h + 1.17, "bois"), (r + 0.37, h + 1.14, "bois"), (r + 0.345, h + 1.12, "bois"), (r + 0.345, h, "bois_sombre")]
        tourner(bois_m, dos, a0, a1, n, fermer=True)
        for a in (a0, a1):
            bouts(bois_m, dos, a, "bois")
        # Pupitre devant les députés : plateau légèrement incliné, bandeau et joue.
        z = h + 0.735
        plateau = [(r - 0.315, z - 0.035, "bois"), (r - 0.300, z - 0.004, "bois"), (r - 0.312, z + 0.004, "bois"), (r - 0.565, z + 0.035, "bois"), (r - 0.565, z - 0.03, "bois_sombre")]
        tourner(bois_m, plateau, a0, a1, n, fermer=True)
        bas = h - MARCHE if i else 0
        joue = [(r - 0.565, bas, "bois_sombre"), (r - 0.565, z + 0.03, "bois_sombre"), (r - 0.545, z + 0.03, "bois_sombre"), (r - 0.545, bas, None)]
        tourner(bois_m, joue, a0, a1, n)
        tourner(bois_m, [(r - 0.545, z - 0.13, "bois_sombre"), (r - 0.36, z - 0.13, "bois_sombre"), (r - 0.36, z - 0.03, "bois_sombre")], a0, a1, n)
        if i == 0:
            tourner(bois_m, [(r - 0.572, 0.08, "bois"), (r - 0.59, 0.1, "bois"), (r - 0.59, 0.14, "bois"), (r - 0.572, 0.16, "marbre_blanc"), (r - 0.572, 0.6, "bois"), (r - 0.59, 0.62, "bois"), (r - 0.59, z + 0.035, "bois"), (r - 0.55, z + 0.036, "bois")], a0, a1, n)
        for a in (a0, a1):
            bouts(bois_m, plateau, a, "bois")
            s = 1 if a == a1 else -1
            # Montant de bout de banc, avec son chapeau, et accoudoir de velours.
            rep = Matrix.Translation(pol(r, a, h)) @ Matrix.Rotation(a, 4, "Z")
            e0, e1 = (0, 0.05) if s > 0 else (-0.05, 0)
            bois_m.boite(0.19, 0.375, e0, e1, 0, 1.15, "bois", repere=rep)
            bois_m.boite(0.175, 0.39, e0 - 0.012, e1 + 0.012, 1.15, 1.205, "bois", repere=rep)
            bois_m.boite(0.18, 0.385, e0 - 0.007, e1 + 0.007, 1.05, 1.07, "bois", repere=rep)
            bois_m.boite(-0.565, -0.30, e0 * 0.6, e1 * 0.6, 0, 0.75, "bois_sombre", repere=rep)
            pied.boite(-0.2, 0.2, e0 * 1.6, e1 * 1.6, 0.05, 0.66, "velours", repere=rep)
        # Pieds sous l'assise.
        tourner(bois_m, [(r - 0.10, h, "bois_sombre"), (r - 0.10, h + 0.33, "bois_sombre"), (r + 0.24, h + 0.33, None)], a0, a1, n)
        milieu = (a0 + a1) / 2
        ministres = suite[0][1] < 0
        for (a, numero), b0, b1 in zip(suite, bords, bords[1:]):
            c, largeur = (b0 + b1) / 2, (b1 - b0) * r
            mien = numero == oeil
            rep = face_au_centre(r, c, h)
            ech = Matrix.Diagonal((largeur * 0.985 / 0.56, 1, 1, 1))
            leve = not mien and hasard.random() < 0.12 and numero not in occupes
            reperes[numero] = rep
            poser(relevee if leve else assise, f"assise_{numero}", rep @ ech)
            poser(dossier, f"dossier_{numero}", rep @ ech)
            poses += 1
            incl = Matrix.Rotation(math.atan2(0.031, 0.253), 4, "X")
            pose = rep @ Matrix.Translation((largeur * 0.16, 0.43, 0.735 + 0.0195)) @ incl
            poser(ouvert if mien or (3 <= i <= 6 and hasard.random() < 0.25) else ferme, f"boitier_{numero}", pose)
            if mien:
                for x, mot in ((-0.045, "POUR"), (0, "CONTRE"), (0.045, "ABST.")):
                    texte("touche", mot, 0.0052, "encre", pose @ Matrix.Translation((x, 0.033, 0.0162)), 0.0001)
            face = rep @ Matrix.Translation((0, -0.2345, 1.1025)) @ Matrix.Rotation(pi, 4, "Z") @ Matrix.Rotation(pi / 2, 4, "X")
            if not ministres:
                texte(f"numero_{numero}", str(numero), 0.034, "lettre", face)
                if hasard.random() < 0.08:
                    p = Maille()
                    p.boite(-0.05, 0.05, -0.017, 0.017, 0, 0.002, "laiton")
                    p.objet("plaque", matrice=face @ Matrix.Translation((0.13, 0, 0)))
            if hasard.random() < 0.10 and not mien:
                p = Maille()
                p.boite(-0.105, 0.105, -0.148, 0.148, 0, 0.002 + 0.006 * hasard.random(), "papier")
                p.objet("feuille", matrice=pose @ Matrix.Translation((-largeur * 0.4, 0.02, 0)) @ Matrix.Rotation(hasard.uniform(-0.3, 0.3), 4, "Z") @ Matrix.Scale(0.75, 4))
        if ministres:
            face = face_au_centre(r, milieu, h) @ Matrix.Translation((0, -0.214, 0.84)) @ Matrix.Rotation(0.10, 4, "X") @ Matrix.Rotation(pi, 4, "Z") @ Matrix.Rotation(pi / 2, 4, "X")
            texte("ministres", "BANC DES MINISTRES", 0.105, "lettre", face, 0.004)
        # Micro sur col de cygne au bout d'un banc sur deux.
        if len(suite) > 1 and (i % 2 == 0 or i == 5):
            base = pol(r - 0.47, a1 - 0.07 / r, z + 0.02)
            vers = pol(1, (a0 + a1) / 2 - pi / 2 if False else a1 - pi / 2)
            haut = 0.42
            ligne = [base + Vector((0, 0, haut * t)) for t in (0, 0.5, 1)] + [base + Vector((0, 0, haut + 0.10 * sin(t))) + vers * 0.11 * (1 - cos(t)) for t in (0.3, 0.6, 0.9, 1.2, 1.5, 1.8, 2.1)]
            micros.append(ligne)
    bois_m.objet("bancs_bois", lisse=32)
    pied.objet("accoudoirs", lisse=40, biseau=0.02)
    fil("cols", micros, 0.0055, "laiton")
    tetes, socles = Maille(), Maille()
    for ligne in micros:
        d = (ligne[-1] - ligne[-2]).normalized()
        rep = Matrix.Translation(ligne[-1]) @ d.to_track_quat("Z", "Y").to_matrix().to_4x4()
        tour(tetes, [(0.0075, 0, "laiton"), (0.012, 0.04, "encre"), (0.019, 0.045, "encre"), (0.021, 0.075, "encre"), (0.017, 0.10, "encre"), (0, 0.108, None)], 14, rep)
        tour(socles, [(0.025, 0, "laiton"), (0.023, 0.03, "laiton"), (0.012, 0.05, "laiton"), (0.007, 0.07, None)], 14, Matrix.Translation(ligne[0]))
    tetes.objet("micros", lisse=50)
    socles.objet("socles", lisse=50)
    return poses, reperes


def gradins(groupes):
    m = Maille()
    a0, a1 = -pi - 0.115, 0.115
    par_rangee = {}
    for i, r, suite in groupes:
        b = limites(r, suite)
        par_rangee.setdefault(i, []).append((b[0], b[-1]))
    for i in range(12):
        r, h = RANGEE_1 + i * ECART, i * MARCHE
        fin = SALLE + 0.3 if i == 11 else r - 0.545 + ECART
        tourner(m, [(r - 0.545, h - MARCHE if i else 0, "bois_sombre" if i else None), (r - 0.545, h, "tapis"), (fin, h, None)], a0, a1, 96)
        if i == 11:
            continue
        # Demi-marches des allées, là où ni ce rang ni le suivant n'ont de banc.
        occupes = sorted(par_rangee[i] + par_rangee[i + 1])
        libre = a0
        for d, f in occupes + [(a1, a1)]:
            if (d - libre) * r > 0.35:
                n = max(2, round((d - libre) * r / 0.2))
                x0, x1 = r + 0.05, fin
                tourner(m, [(x0, h, "tapis"), (x0, h + MARCHE / 2 - 0.02, "tapis"), (x0 - 0.02, h + MARCHE / 2 - 0.015, "tapis"), (x0 - 0.015, h + MARCHE / 2, "tapis"), (x1, h + MARCHE / 2, "tapis"), (x1, h + MARCHE, None)], libre + 0.02 / r, d - 0.02 / r, n)
                for a in (libre + 0.02 / r, d - 0.02 / r):
                    m.face([pol(x0, a, h), pol(x1, a, h), pol(x1, a, h + MARCHE / 2), pol(x0, a, h + MARCHE / 2)], "bois_sombre")
            libre = max(libre, f)
    # Cloisons de bois aux deux extrémités, en escalier.
    for a in (a0, a1):
        for i in range(12):
            r, h = RANGEE_1 + i * ECART - 0.545, i * MARCHE
            rep = Matrix.Rotation(a, 4, "Z")
            m.boite(r, r + ECART, -0.03, 0.03, 0, h + 0.85, "bois_sombre", repere=rep)
            m.boite(r - 0.02, r + ECART + 0.02, -0.055, 0.055, h + 0.85, h + 0.92, "bois", repere=rep)
            m.boite(r + 0.12, r + ECART - 0.12, -0.04, 0.04, h + 0.12, h + 0.72, "tapis", repere=rep)
    m.objet("gradins", lisse=30)


# --- Le mur en arc -----------------------------------------------------------------------------------------------------

def angle_travee(t):
    """0 à droite, vu de l'estrade ; l'image d'une photo se lit dans ce sens."""
    return -pi * t / TRAVEES


def sur_arc(m, r0, z0, r1, z1, t0, t1, mat, n=5, uv=((0, 0), (1, 1))):
    (u0, v0), (u1, v1) = uv
    for i in range(n):
        a, b = i / n, (i + 1) / n
        p, q = angle_travee(t0 + (t1 - t0) * a), angle_travee(t0 + (t1 - t0) * b)
        m.face([pol(r0, p, z0), pol(r0, q, z0), pol(r1, q, z1), pol(r1, p, z1)], mat,
               [(u0 + (u1 - u0) * a, v0), (u0 + (u1 - u0) * b, v0), (u0 + (u1 - u0) * b, v1), (u0 + (u1 - u0) * a, v1)])


def colonne(hauteur, rayon):
    """Base dorée, fût légèrement galbé, chapiteau ionique ; les volutes regardent vers -y."""
    m = Maille()
    R = rayon
    m.boite(-R * 1.35, R * 1.35, -R * 1.35, R * 1.35, 0, 0.07, "marbre_clair")
    base = [(R * 1.32, 0.07, "or"), (R * 1.38, 0.10, "or"), (R * 1.38, 0.13, "or"), (R * 1.30, 0.17, "or"), (R * 1.12, 0.19, "or"), (R * 1.10, 0.23, "or"),
            (R * 1.2, 0.25, "or"), (R * 1.2, 0.29, "or"), (R * 1.06, 0.32, "or"), (R * 1.0, 0.36, None)]
    tour(m, base, 40)
    h0, h1 = 0.36, hauteur - 0.52
    tour(m, [(R * (1 - 0.16 * (t / 12) ** 1.8), h0 + (h1 - h0) * t / 12, "colonne") for t in range(13)], 40)
    r = R * 0.84
    tour(m, [(r, h1, "or"), (r * 1.1, h1 + 0.02, "or"), (r * 1.1, h1 + 0.05, "or_mat"), (r * 1.02, h1 + 0.06, "or_mat"), (r * 1.02, h1 + 0.20, "or"), (r * 1.18, h1 + 0.24, "or"), (r * 1.3, h1 + 0.32, "or"), (r * 1.2, h1 + 0.38, None)], 32,
         galbe=lambda a: 1 + 0.02 * cos(24 * a))
    m.boite(-R * 1.3, R * 1.3, -R * 1.2, R * 1.2, h1 + 0.38, h1 + 0.45, "or")
    m.boite(-R * 1.42, R * 1.42, -R * 1.32, R * 1.32, h1 + 0.45, h1 + 0.52, "or")
    for s in (-1, 1):
        x, z = s * R * 1.28, h1 + 0.25
        rep = Matrix.Translation((x, 0, z)) @ Matrix.Rotation(pi / 2, 4, "X")
        v = 0.155
        tour(m, [(0, -R * 1.25, "or"), (v * 0.25, -R * 1.25, "or"), (v * 0.3, -R * 1.18, "or_mat"), (v * 0.55, -R * 1.16, "or"), (v * 0.62, -R * 1.22, "or"), (v * 0.72, -R * 1.18, "or_mat"), (v * 0.85, -R * 1.18, "or"), (v, -R * 1.22, "or"), (v, -R * 1.05, "or"), (v * 0.7, 0, "or"),
                 (v, R * 1.05, "or"), (v, R * 1.22, "or"), (v * 0.6, R * 1.16, "or"), (0, R * 1.22, None)], 24, rep)
    return m.objet("colonne", lisse=35).data


def entablement(m, chemin):
    suivre(m, chemin, [(-0.75, 11.2, "ivoire"), (0.0, 11.2, "ivoire"), (0.0, 11.40, "or"), (0.02, 11.42, "ivoire"), (0.02, 11.62, "or"), (0.045, 11.64, "ivoire"), (0.045, 11.84, "or"), (0.10, 11.88, "or"), (0.10, 11.93, "ivoire"),
                        (0.02, 11.95, "blanc"), (0.02, 12.30, "or"), (0.06, 12.33, "or_mat"), (0.10, 12.40, "or"), (0.10, 12.44, "bleu_gris"), (0.12, 12.62, "bleu_gris"), (0.50, 12.62, "ivoire"), (0.50, 12.74, "or"), (0.54, 12.76, "or"), (0.60, 12.86, "ivoire"), (0.60, 12.93, "or"), (0.64, 12.95, "or"), (0.64, 13.0, "ivoire"), (-0.3, 13.05, None)])


def le_long(chemin, pas):
    """Points réguliers d'un chemin, avec la direction de la salle."""
    for p, q in zip(chemin, chemin[1:]):
        p, q = Vector(p), Vector(q)
        d = q - p
        n = max(1, round(d.length / pas))
        if d.length < pas * 0.7:
            continue
        d.normalize()
        for i in range(n):
            yield p + (q - p) * (i + 0.5) / n, Vector((d.y, -d.x))


def modillon():
    m = Maille()
    m.boite(-0.075, 0.075, 0, 0.34, 0, 0.05, "ivoire")
    m.boite(-0.06, 0.06, 0, 0.30, -0.07, 0, "or")
    m.boite(-0.05, 0.05, 0, 0.14, -0.13, -0.07, "or")
    return m.objet("modillon", biseau=0.012).data


def ornement():
    """Palmette dorée de la crête."""
    m = Maille()
    n = 28

    def p(a, t):
        r = t * (0.24 + 0.035 * abs(cos(5 * a)))
        return Vector((r * cos(a), 0.05 * sin(pi * min(1, t * 1.1)) * (0.6 + 0.4 * abs(cos(5 * a))), 0.05 + r * sin(a) * 1.25))
    for i in range(n):
        for j in range(5):
            a, b, s, t = pi * i / n, pi * (i + 1) / n, j / 5, (j + 1) / 5
            m.face([p(a, s), p(b, s), p(b, t), p(a, t)], "or")
    m.boite(-0.25, 0.25, -0.02, 0.05, 0, 0.06, "or")
    return m.objet("ornement", lisse=60).data


def rosace():
    """Fleur dorée au fond d'un caisson, épanouie vers +z, de rayon 1."""
    m = Maille()
    n = 64

    def p(a, t):
        petale = abs(cos(4 * a)) ** 0.6 if t > 0.45 else abs(sin(4 * a)) ** 0.6
        r = t * (0.80 + 0.20 * petale)
        z = 0.34 * (1 - t) ** 0.7 * (0.75 + 0.25 * petale) + 0.13 * sin(pi * t) * petale + (0.10 if t < 0.18 else 0)
        return Vector((r * cos(a), r * sin(a), z))
    for i in range(n):
        for j in range(10):
            a, b, s, t = 2 * pi * i / n, 2 * pi * (i + 1) / n, j / 10, (j + 1) / 10
            m.face([p(a, s), p(a, t), p(b, t), p(b, s)], "or_mat")
    return m.objet("rosace", lisse=50).data


def mur_en_arc(col, disque):
    m = Maille()
    A = [angle_travee(0), angle_travee(TRAVEES)]
    N = TRAVEES * 5
    # Marbre jaune sous le balcon, plinthe et corniche.
    tourner(m, [(SALLE + 0.25, 3.4, "marbre_jaune"), (SALLE + 0.25, 4.83, "or_mat"), (SALLE - 0.05, 4.89, "or"), (SALLE - 0.12, BAS_BALCON, "or"), (SALLE - 0.06, 5.02, "ivoire"), (SALLE, 5.03, "ivoire"), (SALLE, 5.77, "or"), (SALLE - 0.05, 5.80, "ivoire"), (SALLE - 0.08, 5.86, "ivoire"), (SALLE - 0.08, 5.90, "tapis"),
                (SALLE + 0.12, 5.92, "marbre_clair"), (SALLE + 0.75, 5.90, "tapis"), (18.8, 5.90, "tenture_rouge"), (18.8, 11.3, None)], *A, N)
    for t in range(TRAVEES):
        sur_arc(m, SALLE - 0.012, 5.07, SALLE - 0.012, 5.74, t + 0.17, t + 0.83, "balcon_long", uv=((0, 0.02), (1, 0.9)))
        # Seconde galerie drapée, son dessous à caissons, et le plafond doré.
        sur_arc(m, 17.1, 8.35, 17.1, 9.25, t, t + 1, "loge_horloge" if t == TRAVEES // 2 else "loge")
        sur_arc(m, 18.8, 7.75, 17.1, 8.35, t, t + 1, "sous_loge")
        sur_arc(m, 18.8, 11.15, 16.3, 11.2, t, t + 1, "plafond_loge")
    for t in range(TRAVEES + 1):
        a, b = max(0, t - 0.12), min(TRAVEES, t + 0.12)
        sur_arc(m, SALLE - 0.012, 5.07, SALLE - 0.012, 5.74, a, b, "balcon_court", 2, uv=((0.02, 0.02), (0.98, 0.8)))
    tourner(m, [(17.1, 9.25, "tapis"), (17.3, 9.27, "tapis"), (17.3, 8.9, "tapis"), (18.8, 8.9, None)], *A, N)
    # Banquettes des deux galeries.
    for r, z in ((16.6, 5.9), (17.6, 6.15), (17.8, 8.9)):
        tourner(m, [(r, z, "bois_sombre"), (r, z + 0.38, "velours"), (r + 0.02, z + 0.46, "velours"), (r + 0.42, z + 0.46, "velours"), (r + 0.5, z + 0.95, "bois"), (r + 0.56, z + 0.95, "bois"), (r + 0.56, z, None)], *A, N)
    # Cloisons au bout des galeries.
    for a in A:
        m.face([pol(SALLE + 0.1, a, 5.9), pol(18.8, a, 5.9), pol(18.8, a, 11.3), pol(SALLE + 0.1, a, 11.3)], "tenture_rouge", [(0, 0), (3.1, 0), (3.1, 5.4), (0, 5.4)])
    # Consoles sous le balcon.
    for t in range(TRAVEES + 1):
        rep = Matrix.Translation(pol(SALLE + 0.1, angle_travee(t), 4.85)) @ Matrix.Rotation(angle_travee(t), 4, "Z")
        for d, l, e, b in ((-0.05, 0.42, 0.14, 0.0), (0.0, 0.34, 0.12, -0.12), (0.06, 0.24, 0.09, -0.22)):
            m.boite(d, d + 0.2, -l / 2, l / 2, b - e, b, "or", repere=rep)
    m.objet("mur_en_arc", lisse=30)
    spots = Maille()
    for t in range(TRAVEES):
        for r, z in ((17.9, 7.95), (17.4, 11.12)):
            tour(spots, [(0, 0, "spot"), (0.035, 0, "acier"), (0.05, 0.03, None)], 10, Matrix.Translation(pol(r, angle_travee(t + 0.5), z)))
    spots.objet("spots")
    for t in range(TRAVEES + 1):
        a = angle_travee(min(max(t, 0.12), TRAVEES - 0.12))
        rep = Matrix.Translation(pol(SALLE + 0.36, a, HAUT_BALCON)) @ Matrix.Rotation(a - pi / 2, 4, "Z")
        poser(col, f"colonne_{t}", rep)
        poser(disque, "disque", Matrix.Translation(pol(SALLE - 0.03, a, 12.12)) @ Matrix.Rotation(a - pi / 2, 4, "Z") @ Matrix.Rotation(pi / 2, 4, "X") @ Matrix.Scale(0.13, 4))


# --- Le mur du fond ----------------------------------------------------------------------------------------------------

COLONNES_FOND = (-6.35, -3.45, 3.45, 6.35)


def statue(graine):
    """Figure drapée, haute de 1,75 m."""
    g = random.Random(graine)
    m = Maille()
    phase, bras = g.uniform(0, 6), g.choice((-1, 1))
    profil = [(0.30, 0), (0.29, 0.1), (0.25, 0.4), (0.235, 0.7), (0.225, 0.9), (0.19, 1.05), (0.215, 1.22), (0.225, 1.36), (0.15, 1.45), (0.062, 1.49), (0.06, 1.54)]
    n = 56

    def p(k, a):
        r, z = profil[k]
        pli = 0.035 * (1 - z / 1.6) * cos(11 * a + phase + 1.2 * z) + 0.018 * cos(17 * a - 2 * z)
        return Vector(((r + pli) * cos(a) + 0.03 * sin(z * 2.2 + phase), (r + pli) * 0.72 * sin(a), z))
    for k in range(len(profil) - 1):
        for i in range(n):
            a, b = 2 * pi * i / n, 2 * pi * (i + 1) / n
            m.face([p(k, a), p(k, b), p(k + 1, b), p(k + 1, a)], "pierre")
    cx = 0.03 * sin(1.6 * 2.2 + phase)
    tete = [(0.0, 1.50), (0.07, 1.53), (0.092, 1.60), (0.10, 1.67), (0.088, 1.74), (0.05, 1.79), (0, 1.80)]
    tour(m, [(r, z, "pierre") for r, z in tete], 20, Matrix.Translation((cx, -0.02, 0)))
    for s in (-1, 1):
        leve = s == bras
        pts = [Vector((s * 0.20, 0, 1.36)), Vector((s * 0.30, -0.06, 1.12)), Vector((s * 0.12, -0.24, 1.15 if not leve else 1.32))]
        for q, t in zip(pts, pts[1:]):
            d = t - q
            tour(m, [(0.062, 0, "pierre"), (0.045, d.length, "pierre"), (0, d.length + 0.03, None)], 12, Matrix.Translation(q) @ d.to_track_quat("Z", "Y").to_matrix().to_4x4())
    m.boite(-0.33, 0.33, -0.26, 0.26, -0.12, 0, "pierre")
    return m.objet(f"statue_{graine}", lisse=60).data


def mur_du_fond(col, disque):
    m = Maille()
    # Marbre rouge des deux côtés, avec les tentures vertes au-dessus.
    for s in (-1, 1):
        x0, x1 = sorted((s * CORPS, s * SALLE))
        m.face([(x0, MUR, 0), (x1, MUR, 0), (x1, MUR, 5.8), (x0, MUR, 5.8)], "marbre_rouge", [(x0, 0), (x1, 0), (x1, 5.8), (x0, 5.8)])
        m.face([(s * SALLE, 0, 0), (s * SALLE, MUR, 0), (s * SALLE, MUR, 5.8), (s * SALLE, 0, 5.8)], "marbre_rouge", [(0, 0), (MUR, 0), (MUR, 5.8), (0, 5.8)])
        bords = [s * CORPS, s * (CORPS + SALLE) / 2, s * SALLE]
        for a, b in zip(bords, bords[1:]):
            a, b = sorted((a, b))
            panneau(m, a, b, MUR - 0.01, 6.02, 11.0, "tenture")
        u = [(0, 0), (1, 0), (1, 1), (0, 1)]
        y0, y1 = (0.25, MUR) if s < 0 else (MUR, 0.25)
        x = s * (SALLE - 0.01)
        m.face([(x, y0, 6.02), (x, y1, 6.02), (x, y1, 11.0), (x, y0, 11.0)], "tenture", u)
        colonnettes = [(b - 0.09 * s * (1 if i else -1), MUR - 0.10) for i, b in enumerate(bords)] + [(s * (SALLE - 0.09), 0.18)]
        for cx, cy in colonnettes:
            tour(m, [(0.10, 5.98, "or"), (0.10, 6.1, "or"), (0.07, 6.16, "or"), (0.10, 6.35, "or"), (0.105, 6.55, "or"), (0.07, 6.75, "or"), (0.075, 6.8, "or"), (0.06, 6.85, "or"), (0.05, 10.3, "or"), (0.075, 10.34, "or"), (0.065, 10.4, "or"), (0.10, 10.7, "or"), (0.15, 10.98, None)],
                 24, Matrix.Translation((cx, cy, 0)), galbe=lambda a: 1 + 0.07 * cos(8 * a))
        fond = [(s * SALLE, 0), (s * SALLE, MUR), (s * CORPS, MUR)]
        fond = fond if s < 0 else fond[::-1]
        suivre(m, fond, [(0, 5.72, "marbre_clair"), (0.05, 5.76, "marbre_clair"), (0.05, 5.84, "marbre_clair"), (0.12, 5.9, "marbre_clair"), (0.12, 5.97, "marbre_clair"), (0, 6.0, None)])
        suivre(m, fond, [(0, 10.85, "or"), (0.06, 10.87, "or_mat"), (0.06, 11.08, "or"), (0.10, 11.12, "or"), (0.10, 11.2, None)])
        # Porte : chambranle de marbre blanc, consoles, tambour de velours.
        c = s * 10.4
        bas = 1.95
        panneau(m, c - 0.95, c + 0.95, MUR - 0.02, bas, 4.75, "velours")
        for x in (c - 1.12, c + 1.12):
            m.boite(x - 0.17, x + 0.17, MUR - 0.10, MUR, bas, 4.75, "marbre_clair")
            m.boite(x - 0.11, x + 0.11, MUR - 0.26, MUR, 4.55, 5.05, "marbre_clair")
        m.boite(c - 1.29, c + 1.29, MUR - 0.10, MUR, 4.75, 5.05, "marbre_clair")
        m.boite(c - 1.42, c + 1.42, MUR - 0.34, MUR, 5.05, 5.14, "marbre_clair")
        m.boite(c - 1.5, c + 1.5, MUR - 0.42, MUR, 5.14, 5.22, "marbre_clair")
        m.boite(c - 0.85, c + 0.85, MUR - 0.9, MUR, bas, 4.15, "velours")
        m.boite(c - 0.92, c + 0.92, MUR - 0.97, MUR, 4.15, 4.27, "bois")
        for x in (c - 0.43, c + 0.43):
            for zb, zh in ((bas + 0.15, bas + 1.0), (bas + 1.12, 4.05)):
                for xa, xb, za, zz in ((x - 0.36, x + 0.36, zb, zb + 0.035), (x - 0.36, x + 0.36, zh - 0.035, zh), (x - 0.36, x - 0.325, zb, zh), (x + 0.325, x + 0.36, zb, zh)):
                    m.boite(xa, xb, MUR - 0.925, MUR - 0.9, za, zz, "bois")
        # Palier et sa barrière de bois croisé.
        x0, x1 = sorted((s * 7.6, s * SALLE))
        m.boite(x0, x1, 1.95, MUR, 0, bas, "bois_sombre", dessus="tapis")
        panneau(m, x0, x1, 1.98, bas, bas + 0.85, "velours")
        m.boite(x0, x1, 1.92, 2.0, bas + 0.85, bas + 0.93, "bois")
        m.boite(x0, x1, 1.93, 1.99, bas, bas + 0.08, "bois")
        pas = (x1 - x0) / 6
        for i in range(7):
            m.boite(x0 + i * pas - 0.035, x0 + i * pas + 0.035, 1.93, 1.99, bas, bas + 0.85, "bois")
        for i in range(6):
            for sens in (-1, 1):
                l = hypot(pas, 0.77)
                rep = Matrix.Translation((x0 + (i + 0.5) * pas, 1.955, bas + 0.465)) @ Matrix.Rotation(-sens * math.atan2(0.77, pas), 4, "Y")
                m.boite(-l / 2, l / 2, -0.015, 0.015, -0.025, 0.025, "bois", repere=rep)
        # Escaliers du palier vers l'hémicycle.
        for k in range(10):
            xe = s * (7.6 - 0.27 * k)
            m.boite(*sorted((xe, xe - s * 0.27)), 2.0, MUR, 0, bas - (k + 1) * bas / 10.5, "marbre_clair", dessus="tapis")
    # Corps central.
    y = SAILLIE
    for s in (-1, 1):
        m.face([(s * CORPS, y, 0), (s * CORPS, MUR, 0), (s * CORPS, MUR, 14.6), (s * CORPS, y, 14.6)], "ivoire")
    m.face([(-CORPS, y, 0), (CORPS, y, 0), (CORPS, y, 3.2), (-CORPS, y, 3.2)], "marbre_griotte", [(0, 0), (13.7, 0), (13.7, 3.2), (0, 3.2)])
    m.face([(-CORPS, y, 3.2), (CORPS, y, 3.2), (CORPS, y, 5.9), (-CORPS, y, 5.9)], "marbre_rouge", [(0, 0), (13.7, 0), (13.7, 2.7), (0, 2.7)])
    m.face([(-CORPS, y, 5.9), (CORPS, y, 5.9), (CORPS, y, 11.2), (-CORPS, y, 11.2)], "ivoire")
    socle = [(-CORPS, y)]
    for x in COLONNES_FOND:
        socle += [(x - 0.42, y), (x - 0.42, y - 0.72), (x + 0.42, y - 0.72), (x + 0.42, y)]
    socle += [(CORPS, y)]
    suivre(m, socle, [(0, 2.55, "marbre_rose"), (0.10, 2.6, "marbre_rose"), (0.10, 3.05, "marbre_clair"), (0.14, 3.1, "marbre_clair"), (0.14, 3.25, "marbre_clair"), (0.05, 3.4, "marbre_clair"), (0, 3.42, "marbre_jaune"), (0, 5.62, "marbre_clair"), (0.05, 5.68, "marbre_clair"), (0.12, 5.80, "marbre_clair"), (0.12, 5.88, "marbre_clair"), (-0.8, 5.9, None)])
    for x in COLONNES_FOND:
        poser(col, "colonne_fond", Matrix.Translation((x, y - 0.36, HAUT_BALCON)))
        m.boite(x - 0.36, x + 0.36, y - 0.04, y, 5.9, 11.2, "ivoire")
        poser(disque, "disque", Matrix.Translation((x, y - 0.79, 12.12)) @ Matrix.Rotation(pi / 2, 4, "X") @ Matrix.Scale(0.13, 4))
    # Bas-relief, tapisserie, niches.
    panneau(m, -2.85, 2.85, y - 0.03, 3.75, 5.42, "bas_relief", ((0.0, 0.10), (1, 0.97)))
    cadre(m, -2.85, 2.85, y, 3.75, 5.42, 0.17, 0.16, "marbre_clair")
    panneau(m, -2.72, 2.72, y - 0.04, 6.35, 10.25, "tapisserie", ((0.005, 0.005), (0.975, 0.995)))
    cadre(m, -2.72, 2.72, y, 6.35, 10.25, 0.24, 0.15, "or")
    for s, nom in ((-1, "niche_gauche"), (1, "niche_droite")):
        panneau(m, s * 4.9 - 1.08, s * 4.9 + 1.08, y - 0.02, 6.05, 10.6, nom)
        m.boite(s * 4.9 - 1.14, s * 4.9 - 1.08, y - 0.06, y, 5.9, 10.66, "or")
        m.boite(s * 4.9 + 1.08, s * 4.9 + 1.14, y - 0.06, y, 5.9, 10.66, "or")
        m.boite(s * 4.9 - 1.14, s * 4.9 + 1.14, y - 0.06, y, 10.6, 10.66, "or")
        # Écrans de séance, horloge et calendrier.
        for cx, cz, l, h, cy in ((s * 4.9, 4.45, 1.75, 1.75, y - 0.35), (s * 7.75, 4.55, 1.05, 1.1, MUR - 0.35)):
            m.boite(cx - l / 2 - 0.05, cx + l / 2 + 0.05, cy, cy + 0.09, cz - h / 2 - 0.05, cz + h / 2 + 0.05, "encre")
            panneau(m, cx - l / 2, cx + l / 2, cy - 0.003, cz - h / 2, cz + h * 0.32, "ecran")
            panneau(m, cx - l / 2, cx + l / 2, cy - 0.003, cz + h * 0.32, cz + h / 2, "ecran_bandeau")
            texte("seance", "SÉANCE PUBLIQUE", l * 0.075, "touche", Matrix.Translation((cx, cy - 0.006, cz + h * 0.41)) @ Matrix.Rotation(pi / 2, 4, "X"), 0.0005)
        rep = Matrix.Translation((s * 4.9, y - 0.02, 2.2)) @ Matrix.Rotation(pi / 2, 4, "X")
        tour(m, [(0, 0, "marbre_griotte"), (0.20, 0, "or"), (0.21, 0.05, "or"), (0.26, 0.05, "or"), (0.28, 0, None)], 36, rep)
        for k in range(12):
            a = pi * k / 6
            tour(m, [(0.028, 0.012, "touche"), (0, 0.013, None)], 12, rep @ Matrix.Translation((0.155 * sin(a), 0.155 * cos(a), 0)))
        for a, l, e in ((-0.9, 0.09, 0.010), (2.2, 0.14, 0.007)):
            m.boite(-e, e, -0.02, l, 0.016, 0.02, "laiton", repere=rep @ Matrix.Rotation(a, 4, "Z"))
        m.boite(s * 4.9 - 0.30, s * 4.9 + 0.30, y - 0.05, y, 1.35, 1.72, "or_mat")
        m.boite(s * 4.9 - 0.25, s * 4.9 + 0.25, y - 0.056, y, 1.40, 1.67, "papier")
        texte("date", "29", 0.2, "encre", Matrix.Translation((s * 4.9, y - 0.058, 1.53)) @ Matrix.Rotation(pi / 2, 4, "X"), 0.0005)
    # Attique et statues.
    m.boite(-CORPS + 0.1, CORPS - 0.1, y + 0.02, MUR, 13.0, 14.55, "ivoire")
    panneau(m, -2.95, 2.95, y, 13.35, 14.38, "attique", ((0.01, 0.06), (0.99, 0.97)))
    cadre(m, -2.95, 2.95, y + 0.02, 13.35, 14.38, 0.07, 0.06, "or")
    for s in (-1, 1):
        c = s * 4.9
        panneau(m, c - 0.98, c + 0.98, y, 13.35, 14.38, "attique_cote", ((0.02, 0.10), (0.98, 0.97)))
        cadre(m, c - 0.98, c + 0.98, y + 0.02, 13.35, 14.38, 0.07, 0.06, "or")
    suivre(m, [(-CORPS + 0.1, y), (CORPS - 0.1, y)], [(0, 14.48, "or"), (0.10, 14.52, "ivoire"), (0.10, 14.62, "or"), (0.16, 14.66, "or"), (0.16, 14.7, "ivoire"), (-0.6, 14.7, None)])
    for i, x in enumerate(COLONNES_FOND):
        m.boite(x - 0.38, x + 0.38, y - 0.75, y, 13.0, 13.18, "ivoire")
        poser(statue(i + 1), f"statue_attique_{i}", Matrix.Translation((x, y - 0.38, 13.30)) @ Matrix.Scale(1.05, 4))
    # Tympan de marbre sous la voûte.
    for i in range(48):
        a, b = pi * i / 48, pi * (i + 1) / 48
        p, q = [(R_DOME * cos(t), MUR + 0.02, HAUT_CORNICHE + H_VOUTE * sin(t)) for t in (a, b)]
        m.face([(p[0], p[1], 12.9), (q[0], q[1], 12.9), q, p], "marbre_rose")
    m.objet("mur_du_fond", lisse=30)


# --- La voûte, la coupole et la verrière -------------------------------------------------------------------------------

def dome(a, phi, creux=0.0):
    return Vector(((R_DOME + creux) * cos(phi) * cos(a), (R_DOME + creux) * cos(phi) * sin(a), HAUT_CORNICHE + (H_DOME + creux) * sin(phi)))


def voute(psi, y, creux=0.0):
    return Vector(((R_DOME + creux) * cos(psi), y, HAUT_CORNICHE + (H_VOUTE + creux) * sin(psi)))


def coupole(rose):
    m = Maille()
    cols = 21
    bande = [math.radians(v) for v in (1.5, 15.5, 26.5, 36.5, 45.0, 52.3)] + [PHI_FIN]
    caisson = [(0, 0, "nervure"), (0.16, 0.0, "or_mat"), (0.19, 0.03, "or"), (0.225, 0.03, "creme"), (0.235, 0.10, "creme"), (0.36, 0.10, "or_mat"), (0.39, 0.12, "ocre"), (0.40, 0.19, "ocre"), (0.50, 0.19, "or_mat"), (0.52, 0.20, "nuit"), (0.53, 0.30, "nuit")]
    fresque = [(0, 0, "nervure"), (0.16, 0.0, "or_mat"), (0.19, 0.03, "or"), (0.23, 0.03, "creme"), (0.24, 0.06, "creme"), (0.36, 0.06, "or"), (0.39, 0.075, "or")]

    def surface(a0, a1, p0, p1):
        return lambda a, b, d: dome(a0 + (a1 - a0) * a, p0 + (p1 - p0) * b, d)

    pas = pi / cols
    # Frise : cinq grandes peintures, séparées par des petites.
    k = 0
    for i in range(11):
        l = 1 if i % 2 == 0 else 3
        a0, a1 = -pas * k, -pas * (k + l)
        long = R_DOME * abs(a1 - a0)
        cellule(m, surface(a0, a1, bande[0], bande[1]), long, 1.95, fresque, "fresque_etroite" if l == 1 else "fresque_large", 6 if l == 1 else 14)
        k += l
    for j in range(1, 6):
        p0, p1 = bande[j], bande[j + 1]
        haut = (dome(0, p1) - dome(0, p0)).length
        for i in range(cols):
            a0, a1 = -pas * i, -pas * (i + 1)
            long = R_DOME * cos((p0 + p1) / 2) * pas
            e = min(long, haut) / 2.05
            cellule(m, surface(a0, a1, p0, p1), long, haut, [(d * e, c * e, n) for d, c, n in caisson], "nuit" if (i + j) % 2 else "ocre", 3)
            a, p = (a0 + a1) / 2, (p0 + p1) / 2
            c = dome(a, p, 0.29 * e)
            n = (dome(a, p, 0) - dome(a, p, 0.3)).normalized()
            poser(rose, "rosace", Matrix.Translation(c) @ n.to_track_quat("Z", "Y").to_matrix().to_4x4() @ Matrix.Scale(e * 0.42, 4))
    tourner(m, [(R_DOME, HAUT_CORNICHE - 0.1, "creme"), (dome(0, bande[0]).x, dome(0, bande[0]).z, None)], -pi, 0, 84)
    # Bord de la verrière.
    tourner(m, [(R_VERRIERE, Z_VERRIERE, "or"), (R_VERRIERE - 0.08, Z_VERRIERE - 0.03, "or"), (R_VERRIERE - 0.12, Z_VERRIERE + 0.03, "creme"), (R_VERRIERE - 0.12, Z_VERRIERE + 0.45, None)], -pi, 0, 84)
    # Voûte au-dessus de l'estrade, en neuf panneaux.
    poids = [1.0, 0.8, 1.0, 0.8, 2.2, 0.8, 1.0, 0.8, 1.0]
    total, debut = sum(poids), 0.0
    simple = [(0, 0, "nervure"), (0.14, 0.0, "or_mat"), (0.18, 0.05, "or"), (0.24, 0.05, "creme"), (0.30, 0.05, "or_mat"), (0.33, 0.07, "or")]
    hublots = Maille()
    for i, w in enumerate(poids):
        p0, p1 = pi - pi * debut / total, pi - pi * (debut + w) / total
        debut += w
        S = lambda a, b, d, p0=p0, p1=p1: voute(p0 + (p1 - p0) * a, MUR - MUR * b, d)
        long = (voute(p1, 0) - voute(p0, 0)).length
        lampe = i in (1, 3, 5, 7)
        cellule(m, S, long, MUR, simple, "voussure" if i == 4 else ("ocre" if lampe else "voussure_rinceaux"), 12 if i == 4 else 5)
        if lampe:
            p = (p0 + p1) / 2
            c, n = voute(p, MUR / 2, 0.04), (voute(p, 0, 0) - voute(p, 0, 0.3)).normalized()
            rep = Matrix.Translation(c) @ n.to_track_quat("Z", "Y").to_matrix().to_4x4()
            tour(hublots, [(0.11, 0.03, "hublot"), (0.42, 0.02, "or_mat"), (0.44, 0.07, "or"), (0.60, 0.10, "or_mat"), (0.70, 0.02, None)], 40, rep)
            tour(hublots, [(0, 0.08, "or"), (0.07, 0.07, "or_mat"), (0.12, 0.03, None)], 24, rep)
            for t in range(4):
                hublots.boite(0.1, 0.43, -0.01, 0.01, 0.02, 0.045, "acier", repere=rep @ Matrix.Rotation(t * pi / 2 + 0.4, 4, "Z"))
    hublots.objet("hublots", lisse=40)
    # Arc entre la voûte et la coupole.
    N = 96
    for i in range(N):
        x0, x1 = -R_DOME + 2 * R_DOME * i / N, -R_DOME + 2 * R_DOME * (i + 1) / N

        def haut(x):
            return Z_VERRIERE + 0.45 if abs(x) < R_VERRIERE else HAUT_CORNICHE + H_DOME * math.sqrt(max(0, 1 - (x / R_DOME) ** 2))

        def bas(x):
            return HAUT_CORNICHE + H_VOUTE * math.sqrt(max(0, 1 - (x / R_DOME) ** 2))
        m.face([(x0, 0, bas(x0)), (x1, 0, bas(x1)), (x1, 0, haut(x1)), (x0, 0, haut(x0))], "nervure", [(x0, 0), (x1, 0), (x1, 1), (x0, 1)])
    m.objet("coupole", lisse=25)
    fil("arc_dore", [[voute(pi * i / 120, -0.05, -0.05) for i in range(121)]], 0.09, "or", 3)
    fil("arc_dore_haut", [[Vector((0, -0.03, 0.55)) + voute(pi * i / 120, 0, 0) for i in range(121)]], 0.03, "or")
    # Grecque sur l'arc.
    grecque = []
    for i in range(110):
        x = -10.4 + 20.8 * i / 110
        z = HAUT_CORNICHE + H_VOUTE * math.sqrt(1 - (x / R_DOME) ** 2) + 0.14
        p = 0.16
        grecque.append([Vector((x + a * p, -0.02, z + b * 0.30)) for a, b in ((0, 0), (0, 1), (0.8, 1), (0.8, 0.3), (0.4, 0.3), (0.4, 0.65))])
    fil("grecque", grecque, 0.012, "creme", 1)
    # Tresses dorées sur les nervures de la coupole.
    tresses = []
    for i in range(cols + 1):
        a = -pas * i
        lignes = [[], []]
        haut_i = 90
        for t in range(haut_i + 1):
            p = bande[1] + (PHI_FIN - bande[1]) * t / haut_i
            for s, ligne in zip((-1, 1), lignes):
                ligne.append(dome(a + s * 0.055 * sin(t * 1.05) / (R_DOME * cos(p)), p, -0.012 + 0.014 * s * cos(t * 1.05)))
        tresses += lignes
    for p in bande[1:-1]:
        n = int(R_DOME * cos(p) * pi / 0.075)
        for s in (-1, 1):
            tresses.append([dome(-pi * t / n, p + s * 0.055 * sin(t * 1.05) / 14, -0.012 + 0.014 * s * cos(t * 1.05)) for t in range(n + 1)])
    fil("tresses", tresses, 0.02, "creme", 1)
    noeuds = Maille()
    for p in bande[1:-1]:
        for i in range(cols + 1):
            c = dome(-pas * i, p, 0)
            n = (c - dome(-pas * i, p, 0.3)).normalized()
            tour(noeuds, [(0, 0.07, "or"), (0.06, 0.06, "or"), (0.075, 0.03, "or_mat"), (0.11, 0.05, "or"), (0.135, 0.0, None)], 20, Matrix.Translation(c) @ n.to_track_quat("Z", "Y").to_matrix().to_4x4())
    noeuds.objet("noeuds", lisse=50)


def verriere():
    z, R = Z_VERRIERE + 0.42, R_VERRIERE - 0.12
    m = Maille()
    tourner(m, [(0, z + 0.05, "verriere"), (R * 0.66, z + 0.05, "verriere_chaude"), (R * 0.75, z + 0.05, "verriere"), (R, z + 0.05, None)], -pi, 0, 84)
    v = m.objet("verriere")
    arc = lambda r, n=96, z=z: [pol(r, -pi * i / n, z) for i in range(n + 1)]
    fil("fers_epais", [arc(R * f) for f in (0.655, 0.755, 0.99)], 0.055, "acier")
    fil("fers", [arc(R * f) for f in (0.80, 0.88, 0.955)] + [[pol(R * 0.755, -pi * i / 44, z), pol(R * 0.99, -pi * i / 44, z)] for i in range(45)], 0.022, "acier", 1)
    rayons = [[pol(0, 0, z), pol(R * 0.655, -pi * i / 22, z)] for i in range(23)]
    ecailles = [arc(R * 0.13)]
    for r, n in ((0.21, 22), (0.29, 22), (0.38, 22), (0.48, 22), (0.585, 22)):
        for i in range(n):
            a = -pi * (i + 0.5) / n
            demi = pi / n / 2
            ecailles.append([pol(R * r * 0.86 + R * r * demi * 1.25 * sin(t) * 1.0, a + demi * cos(t), z) for t in [pi * k / 10 for k in range(11)]])
    fil("fers_fins", rayons + ecailles, 0.02, "acier", 1)
    fil("fers_bord", [[Vector((-R, 0, z)), Vector((R, 0, z))]], 0.06, "acier")
    return v


# --- L'estrade ---------------------------------------------------------------------------------------------------------

def chaise(tissu, bras):
    """Chaise en bois, face à +y."""
    m = Maille()
    m.boite(-0.24, 0.24, -0.22, 0.24, 0.40, 0.48, tissu)
    m.boite(-0.25, 0.25, -0.23, 0.25, 0.36, 0.40, "bois_sombre")
    for x in (-0.22, 0.22):
        for y in (-0.2, 0.2):
            m.boite(x - 0.02, x + 0.02, y - 0.02, y + 0.02, 0, 0.38, "bois_sombre")
        m.boite(x - 0.02, x + 0.02, -0.25, -0.21, 0.4, 0.95, "bois_sombre")
        if bras:
            m.boite(x - 0.025, x + 0.025, -0.24, 0.18, 0.64, 0.68, "bois_sombre")
            m.boite(x - 0.02, x + 0.02, 0.12, 0.16, 0.4, 0.64, "bois_sombre")
    m.boite(-0.23, 0.23, -0.26, -0.21, 0.6, 0.95, tissu if bras else "bois_sombre")
    m.boite(-0.25, 0.25, -0.265, -0.205, 0.93, 0.99, "bois_sombre")
    return m.objet("chaise", biseau=0.01).data


def drapeau(m_nom, x, y, z, couleurs, sens):
    m = Maille()
    fil(m_nom + "_hampe", [[Vector((x, y, z)), Vector((x, y, z + 2.35))]], 0.018, "laiton")
    tour(m, [(0.03, 0, "or"), (0.045, 0.05, "or"), (0, 0.2, None)], 12, Matrix.Translation((x, y, z + 2.33)))

    def p(u, v):
        # Tissu tombant : il se resserre vers le bas et plisse.
        l = 0.34 - 0.10 * v
        return Vector((x + sens * (0.02 + u * l * (1 - 0.35 * v)), y - 0.06 * sin(u * 17 + 1.5 * v) * (0.5 + 0.5 * v), z + 2.25 - 1.45 * v - 0.42 * u * (1 - 0.35 * v)))
    n, k = 30, 14
    for i in range(n):
        for j in range(k):
            u0, u1, v0, v1 = i / n, (i + 1) / n, j / k, (j + 1) / k
            m.face([p(u0, v1), p(u1, v1), p(u1, v0), p(u0, v0)], couleurs[i * len(couleurs) // n])
    m.objet(m_nom, lisse=80)
    if len(couleurs) == 1:
        e = Maille()
        for t in range(12):
            a = pi * t / 6
            c = p(0.5 + 0.22 * cos(a), 0.42 + 0.17 * sin(a)) + Vector((0, -0.012, 0))
            tour(e, [(0.022, 0, "or"), (0, 0.004, None)], 5, Matrix.Translation(c) @ Matrix.Rotation(pi / 2, 4, "X"))
        e.objet("etoiles")


def estrade():
    m = Maille()
    # Sol de marbre : grandes couronnes et rayons.
    m.face([(-SALLE, -5.5, -0.005), (SALLE, -5.5, -0.005), (SALLE, MUR, -0.005), (-SALLE, MUR, -0.005)], "marbre_griotte", [(0, 0), (31, 0), (31, 9), (0, 9)])
    couronnes = [(0.0, 0.45, "marbre_vert", None, 24), (0.45, 0.55, "marbre_clair", None, 48), (0.55, 1.5, "marbre_clair", "marbre_vert", 16), (1.5, 1.65, "marbre_griotte", None, 48), (1.65, 2.9, "marbre_vert", "marbre_clair", 24), (2.9, 3.05, "marbre_griotte", None, 64), (3.05, 4.2, "marbre_clair", None, 64)]
    for r0, r1, c1, c2, n in couronnes:
        for i in range(n):
            a, b = 2 * pi * i / n, 2 * pi * (i + 1) / n
            if c2:
                milieu = (a + b) / 2
                m.face([pol(r0, a), pol(r1, milieu), pol(r0, b)], c1)
                m.face([pol(r0, a), pol(r1, a), pol(r1, milieu)], c2)
                m.face([pol(r0, b), pol(r1, milieu), pol(r1, b)], c2)
            else:
                m.face([pol(r0, a), pol(r1, a), pol(r1, b), pol(r0, b)], c1)
    # Tribune de l'orateur.
    y = 0.62
    m.boite(-2.0, 2.0, y - 0.16, 1.6, 0, 0.36, "marbre_vert")
    m.boite(-1.93, 1.93, y - 0.09, 1.5, 0.36, 0.46, "marbre_clair")
    m.boite(-1.75, 1.75, y + 0.04, 1.4, 0.46, 1.98, "marbre_griotte")
    panneau(m, -1.48, 1.48, y + 0.025, 0.46, 1.98, "tribune")
    for s in (-1, 1):
        m.boite(*sorted((s * 1.48, s * 1.80)), y - 0.01, 1.42, 0.46, 1.90, "marbre_blanc")
        m.boite(*sorted((s * 1.45, s * 1.83)), y - 0.035, 1.44, 1.86, 1.93, "marbre_clair")
    suivre(m, [(-1.8, 1.4), (-1.8, y), (1.8, y), (1.8, 1.4)], [(0, 1.93, "marbre_blanc"), (0.03, 1.95, "marbre_blanc"), (0.03, 2.08, "marbre_clair"), (0.09, 2.14, "marbre_clair"), (0.09, 2.19, "marbre_clair"), (-0.35, 2.2, None)])
    m.boite(-0.45, 0.45, y + 0.02, y + 0.40, 2.2, 2.23, "bois")
    # Bancs des secrétaires, de chaque côté.
    for s in (-1, 1):
        x0, x1 = sorted((s * 1.8, s * 4.1))
        yb = 1.05
        m.boite(x0, x1, yb - 0.05, 2.2, 0, 0.42, "marbre_clair")
        m.boite(x0, x1, yb, 1.5, 0.42, 1.72, "marbre_griotte")
        c = (x0 + x1) / 2
        panneau(m, c - 0.72, c + 0.72, yb - 0.012, 0.52, 1.60, "couronne")
        for x in (x0 + 0.08, x1 - 0.12):
            m.boite(x - 0.10, x + 0.10, yb - 0.04, 1.52, 0.42, 1.72, "marbre_blanc")
        suivre(m, [(x0, yb), (x1, yb)], [(0, 1.70, "marbre_clair"), (0.05, 1.74, "marbre_clair"), (0.05, 1.82, "marbre_clair"), (-0.5, 1.83, None)])
        m.boite(x0 + 0.05, x1 - 0.05, yb + 0.04, yb + 0.50, 1.83, 1.87, "cuir")
        for x in (x0 + 0.5, x0 + 1.4):
            m.boite(x - 0.15, x + 0.15, yb + 0.14, yb + 0.36, 1.87, 1.885, "papier")
            m.boite(x + 0.27, x + 0.50, yb + 0.22, yb + 0.25, 1.87, 2.05, "encre")
        # Escaliers et rampe.
        for k in range(7):
            xe = s * (4.1 + 0.26 * k)
            m.boite(*sorted((xe, xe + s * 0.26)), 1.25, 2.3, 0, 1.35 * (1 - (k + 1) / 8), "marbre_clair", dessus="tapis")
        lisse = [Vector((s * 4.1, 1.22, 2.25)), Vector((s * 5.95, 1.22, 0.95))]
        fil("rampe", [lisse], 0.028, "bois_sombre")
        fil("balustres", [[Vector((s * (4.1 + 0.26 * k), 1.22, 1.35 * (1 - k / 8))), lisse[0].lerp(lisse[1], k * 0.26 / 1.85)] for k in range(8)], 0.011, "laiton")
        m.boite(*sorted((s * 1.1, s * 3.1)), 2.45, 2.95, 1.35, 2.75, "velours")
        m.boite(*sorted((s * 1.08, s * 3.12)), 2.43, 2.97, 2.75, 2.80, "bois")
    m.boite(-4.1, 4.1, 1.4, SAILLIE, 0, 1.35, "marbre_griotte", dessus="tapis")
    # Bureau du président, sur sa haute marche.
    m.boite(-1.15, 1.15, 1.55, SAILLIE, 1.35, 2.05, "bois_sombre", dessus="tapis")
    m.boite(-0.92, 0.92, 1.68, 2.15, 2.05, 2.72, "bois_sombre")
    panneau(m, -0.92, 0.92, 1.668, 2.10, 2.715, "bureau", ((0.0, 0.0), (1, 0.97)))
    m.boite(-0.97, 0.97, 1.63, 2.2, 2.72, 2.78, "bois_sombre")
    m.boite(-0.45, 0.45, 1.72, 2.05, 2.78, 2.81, "cuir")
    tour(m, [(0.07, 0, "or"), (0.075, 0.02, "or"), (0.05, 0.05, "or"), (0.045, 0.12, "or"), (0.02, 0.15, "or"), (0.015, 0.20, "or"), (0, 0.21, None)], 20, Matrix.Translation((-0.68, 1.85, 2.78)))
    m.boite(0.55, 0.85, 1.86, 1.89, 2.80, 3.0, "encre")
    # Fauteuil du président.
    m.boite(-0.34, 0.34, 2.32, 2.85, 2.05, 2.55, "velours")
    m.boite(-0.34, 0.34, 2.78, 2.90, 2.5, 3.32, "velours")
    for x in (-0.38, 0.38):
        m.boite(x - 0.035, x + 0.035, 2.3, 2.92, 2.05, 2.75, "or")
        m.boite(x - 0.035, x + 0.035, 2.78, 2.92, 2.75, 3.38, "or")
    m.boite(-0.42, 0.42, 2.77, 2.93, 3.32, 3.42, "or")
    # Table des comptes rendus.
    m.boite(-1.25, 1.25, -0.62, 0.0, 0.70, 0.745, "bois")
    m.boite(-1.2, 1.2, -0.57, -0.05, 0.745, 0.75, "cuir")
    m.boite(-1.18, 1.18, -0.55, -0.07, 0.10, 0.70, "bois_sombre")
    for i in range(4):
        x = -0.9 + 0.6 * i
        m.boite(x - 0.11, x + 0.11, -0.52, -0.44, 0.75, 0.80, "bois_sombre")
    m.objet("estrade", lisse=30)
    fil("micros_tribune", [[Vector((s * 0.38, y + 0.3, 2.22)), Vector((s * 0.36, y + 0.25, 2.42)), Vector((s * 0.27, y + 0.12, 2.56)), Vector((s * 0.14, y + 0.12, 2.60))] for s in (-1, 1)], 0.006, "encre")
    bois, rouge = chaise("cuir", False), chaise("velours", True)
    for i in range(4):
        poser(bois, "chaise", Matrix.Translation((-0.9 + 0.6 * i, 0.22, 0)) @ Matrix.Rotation(pi, 4, "Z"))
    for s in (-1, 1):
        for k in range(3):
            poser(rouge, "chaise", Matrix.Translation((s * (1.75 + 0.62 * k), -0.35 + 0.18 * k, 0)) @ Matrix.Rotation(pi - s * 0.35, 4, "Z"))
    drapeau("drapeau_francais", 0.62, 2.6, 2.05, ["bleu", "drapeau_blanc", "rouge"], 1)
    drapeau("drapeau_europeen", 0.52, 2.72, 2.05, ["bleu"], -1)


# --- Lumières, vues, contrôles -----------------------------------------------------------------------------------------

def lumiere(nom, genre, force, couleur, matrice, **reglages):
    d = bpy.data.lights.new(nom, genre)
    d.energy, d.color = force, couleur
    for k, v in reglages.items():
        setattr(d, k, v)
    o = poser(d, nom, matrice)
    o.visible_camera = o.visible_glossy = False
    return o


def eclairer():
    jour, chaud = (0.93, 0.97, 1.0), (1.0, 0.80, 0.54)
    lumiere("jour", "AREA", 3100, jour, Matrix.Translation((0, -3.6, Z_VERRIERE + 0.2)), shape="ELLIPSE", size=13, size_y=6.4)
    # Rampe cachée derrière la crête : elle dore le bas de la coupole.
    for i in range(40):
        a = -pi * (i + 0.5) / 40
        vers = (pol(-0.25, a) + Vector((0, 0, 1))).normalized()
        lumiere("rampe", "AREA", 16, chaud, Matrix.Translation(pol(14.95, a, HAUT_CORNICHE + 0.06)) @ (-vers).to_track_quat("-Z", "Y").to_matrix().to_4x4() @ Matrix.Rotation(pi, 4, "X"), shape="RECTANGLE", size=1.1, size_y=0.12)
    for t in range(TRAVEES):
        a = angle_travee(t + 0.5)
        lumiere("galerie", "POINT", 22, chaud, Matrix.Translation(pol(17.4, a, 7.6)), shadow_soft_size=0.1)
        lumiere("galerie_haute", "POINT", 26, chaud, Matrix.Translation(pol(17.0, a, 10.5)), shadow_soft_size=0.1)
    for x in (-10.5, -5.0, 0, 5.0, 10.5):
        lumiere("estrade", "SPOT", 330, (1.0, 0.92, 0.80), Matrix.Translation((x * 0.8, -5.5, 16.2)) @ (Vector((x, 3.2, 6.0)) - Vector((x * 0.8, -5.5, 16.2))).to_track_quat("-Z", "Y").to_matrix().to_4x4(), spot_size=1.1, spot_blend=0.8, shadow_soft_size=0.4)
    monde = bpy.context.scene.world or bpy.data.worlds.new("monde")
    bpy.context.scene.world = monde
    monde.use_nodes = True
    monde.node_tree.nodes["Background"].inputs[0].default_value = (0, 0, 0, 1)


def crete(orn, modil):
    arc = [tuple(pol(SALLE, angle_travee(t / 5)).xy) for t in range(TRAVEES * 5 + 1)]
    m = Maille()
    entablement(m, arc)
    # Le corps central avance au droit de chaque colonne.
    y, chemin = SAILLIE, [(-SALLE, 0), (-SALLE, MUR), (-CORPS, MUR), (-CORPS, SAILLIE)]
    for x in COLONNES_FOND:
        chemin += [(x - 0.36, y), (x - 0.36, y - 0.72), (x + 0.36, y - 0.72), (x + 0.36, y)]
    chemin += [(CORPS, SAILLIE), (CORPS, MUR), (SALLE, MUR), (SALLE, 0)]
    # Un ressaut touche le bord : on retire les points confondus.
    net = [chemin[0]]
    for p in chemin[1:]:
        if hypot(p[0] - net[-1][0], p[1] - net[-1][1]) > 0.02:
            net.append(p)
    entablement(m, net)
    m.objet("entablement", lisse=20)
    n = 118
    for i in range(n):
        a = -pi * (i + 0.5) / n
        poser(modil, "modillon", Matrix.Translation(pol(SALLE - 0.12, a, 12.62)) @ Matrix.Rotation(a + pi / 2, 4, "Z"))
    for p, d in le_long(net, 0.42):
        poser(modil, "modillon", Matrix.Translation((*(p + d * 0.12), 12.62)) @ Matrix.Rotation(math.atan2(d.y, d.x) - pi / 2, 4, "Z"))
    n = 92
    for i in range(n):
        a = -pi * (i + 0.5) / n
        grand = 1.35 if i % 4 == 0 else 0.95
        poser(orn, "ornement", Matrix.Translation(pol(SALLE - 0.55, a, 13.0)) @ Matrix.Rotation(a + pi / 2, 4, "Z") @ Matrix.Scale(grand, 4))


def choisir_siege(groupes):
    """Au 6e rang, le siège le plus proche de l'axe qui a un voisin de chaque côté."""
    rang = [(a, n, 0 < k < len(s) - 1) for i, _, s in groupes if i == 5 for k, (a, n) in enumerate(s)]
    return min((x for x in rang if x[2]), key=lambda x: abs(x[0] + pi / 2))


def camera(nom, place, vise=None, angle=90.0, matrice=None):
    c = bpy.data.cameras.new(nom)
    c.angle, c.clip_start = math.radians(angle), 0.02
    if matrice is None:
        matrice = Matrix.Translation(place) @ (Vector(vise) - Vector(place)).to_track_quat("-Z", "Y").to_matrix().to_4x4()
    return poser(c, nom, matrice)


# Faces d'une texture cube : direction visée et bas de l'image, dans le repère de l'application (y en haut, -z vers l'estrade).
FACES = {"px": ((1, 0, 0), (0, -1, 0)), "nx": ((-1, 0, 0), (0, -1, 0)), "py": ((0, 1, 0), (0, 0, 1)),
         "ny": ((0, -1, 0), (0, 0, -1)), "pz": ((0, 0, 1), (0, -1, 0)), "nz": ((0, 0, -1), (0, -1, 0))}


def camera_de_face(nom, oeil):
    # La face avant vise la tribune, même depuis un siège à côté de l'axe.
    cap = Matrix.Rotation(math.atan2(oeil.x, 1.0 - oeil.y), 3, "Z")
    vers = lambda v: cap @ Vector((v[0], -v[2], v[1]))
    d, bas = (vers(v) for v in FACES[nom])
    haut = -bas
    return camera(nom, oeil, matrice=Matrix.Translation(oeil) @ Matrix((d.cross(haut), haut, -d)).transposed().to_4x4())


CONTROLES = {
    "fond": ((-2.5, -13.2, 7.4), (0.6, 3.0, 5.6), 78),
    "arriere": ((1.0, 0.8, 2.6), (-1.0, -12, 7.0), 78),
    "tribune": ((0, -4.2, 1.9), (0, 3, 3.6), 70),
    "ministres": ((1.6, -1.2, 1.7), (-1.2, -7.5, 1.2), 62),
    "plafond": ((0, -9, 3), (0, -4, 19), 80),
}


def controler(groupes, poses):
    attendus = sum(n > 0 for _, _, s in groupes for _, n in s)
    assert poses == attendus == len(json.loads((ICI.parents[1] / "android/app/src/main/assets/sieges.json").read_text(encoding="utf-8"))), "sièges manquants"
    sans = [o.name for o in bpy.data.objects if o.type in ("MESH", "CURVE", "FONT") and not any(o.data.materials)]
    assert not sans, f"objets sans matière : {sans[:5]}"
    print("CONTRÔLE :", attendus, "sièges,", len(bpy.data.objects), "objets, tous avec une matière")


def main(args):
    taille, echantillons = 2048, 128
    if "--taille" in args:
        i = args.index("--taille")
        taille = int(args[i + 1])
        del args[i:i + 2]
    if "--echantillons" in args:
        i = args.index("--echantillons")
        echantillons = int(args[i + 1])
        del args[i:i + 2]
    gens = None
    if "--personnes" in args:
        i = args.index("--personnes")
        gens = args[i + 1]
        del args[i:i + 2]
    textures, sortie, *vues = args
    sortie = Path(sortie).resolve()
    matieres.DOSSIER = Path(textures).resolve()
    for collection in (bpy.data.objects, bpy.data.meshes, bpy.data.materials, bpy.data.cameras, bpy.data.lights, bpy.data.worlds):
        for x in list(collection):
            collection.remove(x)
    scene = bpy.context.scene
    groupes = lire_sieges()
    a, numero, _ = choisir_siege(groupes)
    oeil = pol(RANGEE_1 + 5 * ECART - 0.02, a, 5 * MARCHE + 1.30)
    scene["oeil"] = tuple(oeil)
    print("SIÈGE :", numero, "ŒIL :", tuple(round(c, 2) for c in oeil))
    _, reperes = bancs(groupes, numero, {r["siege"] for r in personnes.ROLES})
    gradins(groupes)
    col, rose, orn, modil = colonne(HAUT_COLONNES - HAUT_BALCON, 0.285), rosace(), ornement(), modillon()
    for o in list(bpy.data.objects):
        if o.data in (col, rose, orn, modil):
            bpy.data.objects.remove(o)
    disque = rose
    mur_en_arc(col, disque)
    mur_du_fond(col, disque)
    crete(orn, modil)
    coupole(rose)
    verriere()
    estrade()
    for o in list(bpy.data.objects):
        # Modèles posés ailleurs en plusieurs exemplaires : l'original reste à l'origine.
        if o.name in ("chaise", "statue_1", "statue_2", "statue_3", "statue_4") and o.matrix_world == Matrix():
            bpy.data.objects.remove(o)
    eclairer()
    if gens:
        personnes.importer(gens, reperes)
    controler(groupes, sum(o.name.startswith("dossier_") and "-" not in o.name for o in bpy.data.objects))

    r = scene.render
    r.engine = "CYCLES"
    r.resolution_x = r.resolution_y = taille
    r.image_settings.file_format = "PNG"
    r.use_persistent_data = len(vues) > 1      # une seule vue : la mémoire est rendue au plus tôt
    r.use_simplify = True
    scene.cycles.texture_limit_render = "2048"
    c = scene.cycles
    c.device, c.samples, c.use_adaptive_sampling, c.adaptive_threshold = "CPU", echantillons, True, 0.03
    c.use_denoising, c.denoiser, c.max_bounces, c.diffuse_bounces = True, "OPENIMAGEDENOISE", 4, 3
    c.glossy_bounces, c.caustics_reflective, c.caustics_refractive, c.sample_clamp_indirect = 3, False, False, 6
    c.use_light_tree = True
    scene.view_settings.view_transform = "AgX"
    scene.view_settings.look = "AgX - Medium High Contrast"
    scene.view_settings.exposure = 0.12
    sortie.mkdir(parents=True, exist_ok=True)
    for vue in vues:
        if vue in FACES:
            scene.camera = camera_de_face(vue, oeil)
        elif vue == "siege":
            scene.camera = camera(vue, oeil, (0, 2, 3.6), 75)
        else:
            place, vise, angle = CONTROLES[vue]
            scene.camera = camera(vue, place, vise, angle)
        r.filepath = str(sortie / f"{vue}.png")
        bpy.ops.render.render(write_still=True)
        print("VUE :", vue, flush=True)
    bpy.ops.wm.save_as_mainfile(filepath=str(sortie / "salle.blend"))


if __name__ == "__main__":
    main(sys.argv[sys.argv.index("--") + 1:])
