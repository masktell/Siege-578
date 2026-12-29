"""Les personnes de la salle : corps, vêtements, postures et mouvements. Tous les visages sont inventés.

Usage : blender -b -P outils/salle/personnes.py -- SORTIE NOM...      (un fichier NOM.blend par personne)
Demande l'extension Blender MPFB et les lots CC0 de MakeHuman cités dans `photos.md`.
Les mouvements tiennent en `IMAGES` images et se répètent exactement : la vidéo tourne en boucle sans à-coup.
"""
import math
import random
import sys
from math import pi, sin
from pathlib import Path

import bpy
from mathutils import Matrix, Quaternion, Vector

DUREE, IMAGES = 10.0, 80


def _service():
    import addon_utils
    addon_utils.enable("bl_ext.user_default.mpfb")
    from bl_ext.user_default.mpfb.services.humanservice import HumanService
    return HumanService


VISAGE = ["head-oval", "head-round", "head-rectangular", "head-square", "head-triangular", "head-fat-incr", "head-scale-horiz-decr",
          "chin-width-incr", "chin-width-decr", "chin-prominent-incr", "chin-height-incr", "nose-scale-horiz-incr", "nose-hump-incr", "nose-scale-vert-incr",
          "nose-point-down", "nose-point-up", "mouth-scale-horiz-incr", "mouth-scale-horiz-decr", "forehead-scale-vert-incr"]


def _teindre(m, teinte):
    """`teinte` : (gris, couleur) ; multiplie la couleur, ramenée d'abord au gris, `gris` fois plus clair, si `gris` n'est pas nul."""
    gris, couleur = teinte
    n, l = m.node_tree.nodes, m.node_tree.links
    for lien in [k for k in l if k.from_node.type == "TEX_IMAGE" and k.from_socket.name == "Color" and "olor" in k.to_socket.name or k.to_socket.name == "A"]:
        if "diffuse" not in lien.from_node.name.lower() and lien.to_socket.name != "Base Color":
            continue
        de, vers = lien.from_socket, lien.to_socket
        s, x = n.new("ShaderNodeHueSaturation"), n.new("ShaderNodeMix")
        s.inputs["Saturation"].default_value = 0.0 if gris else 1.0
        s.inputs["Value"].default_value = float(gris or 1)
        x.data_type, x.blend_type = "RGBA", "MULTIPLY"
        x.inputs[0].default_value = 1.0
        x.inputs[7].default_value = (*couleur, 1)
        l.new(de, s.inputs["Color"])
        l.new(s.outputs[0], x.inputs[6])
        l.new(x.outputs[2], vers)
        return True
    return False


def creer(r):
    """Le corps habillé d'un rôle ; rend son squelette."""
    H, h = _service(), random.Random(r["nom"])
    d = H._create_default_human_info_dict()
    race = {k: 0.04 for k in ("asian", "caucasian", "african")}
    race[r["origine"]] = 0.92
    femme = r["femme"]
    d["phenotype"].update(gender=0.0 if femme else 1.0, age=r["age"], weight=r.get("poids", 0.5), height=r.get("taille", 0.5), muscle=0.5, proportions=0.6, race=race)
    fichier = lambda n, genre="mhclo": f"{n}/{n}.{genre}"
    sourcil = f"eyebrow{h.choice((6, 8, 10) if femme else (1, 2, 3)):03d}"
    d.update(name=r["nom"], rig="default", eyes=fichier("high-poly"), eyebrows=fichier(sourcil), eyelashes=fichier("eyelashes01"), teeth=fichier("teeth_base"),
             hair=fichier(r["cheveux"]) if r.get("cheveux") else "", clothes=[fichier(x) for x in (r["costume"], r.get("lunettes"), r.get("souliers")) if x],
             skin_mhmat=fichier(r["peau"], "mhmat"), skin_material_type="ENHANCED_SSS", eyes_material_type="MAKESKIN", clothes_material_type="MAKESKIN",
             targets=[{"target": c, "value": h.uniform(0.25, 0.75)} for c in h.sample(VISAGE, 5)])
    # Sans lissage géométrique : à cette distance il ne se voit pas, et triple la mémoire.
    os_ = H.deserialize_from_dict(d, {**H.get_default_deserialization_settings(), "subdiv_levels": 0}).parent
    for o in os_.children_recursive:
        if o.type != "MESH":
            continue
        for cle, genre in (("teinte", "costume"), ("chevelure", "cheveux")):
            if r.get(cle) and r[genre] in o.name:
                assert all([_teindre(m, r[cle]) for m in o.data.materials]), f"{o.name} : couleur introuvable"
        for m in o.modifiers:
            m.show_viewport = False      # Le calcul de l'image les applique ; régler la posture n'en a pas besoin.
        o.name = f"personne_{o.name}"
    os_.name = f"squelette_{r['nom']}"
    for b in os_.pose.bones:
        b.rotation_mode = "QUATERNION"
    return os_


class Personne:
    """Un corps placé dans la salle ; `poser(t)` règle sa posture, `t` allant de 0 à 1 sur la boucle."""

    def __init__(self, role, os_):
        self.role, self.os = role, os_

    # --- Outils de posture, dans le repère du squelette : x vers sa gauche, -y devant, z en haut ---

    def b(self, nom):
        return self.os.pose.bones[nom]

    def _maj(self):
        bpy.context.view_layer.update()

    def tourner(self, nom, axe, degres):
        """Tourne un os, et ce qu'il porte, autour d'un axe du squelette passant par son articulation."""
        b = self.b(nom)
        p = b.head.copy()
        b.matrix = Matrix.Translation(p) @ Matrix.Rotation(math.radians(degres), 4, axe) @ Matrix.Translation(-p) @ b.matrix
        self._maj()

    def viser(self, nom, bout, cible):
        """Tourne un os pour que `bout` aille dans la direction de `cible`."""
        b = self.b(nom)
        p = b.head.copy()
        r = (self.b(bout).head - p).rotation_difference(Vector(cible) - p).to_matrix().to_4x4()
        b.matrix = Matrix.Translation(p) @ r @ Matrix.Translation(-p) @ b.matrix
        self._maj()

    def main(self, cote, cible, coude=(0.5, 0.6, -1.0), doigts=(0, -1, 0), paume=(0, 0, -1)):
        """Amène le poignet à `cible` ; `coude` : vers où il plie ; `doigts` et `paume` : leurs directions."""
        s = 1 if cote == "L" else -1
        epaule, c0, p0 = (self.b(f"{n}.{cote}").head.copy() for n in ("upperarm01", "lowerarm01", "wrist"))
        a, b = (c0 - epaule).length, (p0 - c0).length
        cible = Vector(cible)
        d = cible - epaule
        l = min(d.length, (a + b) * 0.995)
        d.normalize()
        cible = epaule + d * l
        x = (a * a - b * b + l * l) / (2 * l)
        pli = Vector((coude[0] * s, coude[1], coude[2]))
        pli = (pli - d * pli.dot(d)).normalized()
        self.viser(f"upperarm01.{cote}", f"lowerarm01.{cote}", epaule + d * x + pli * math.sqrt(max(0, a * a - x * x)))
        self.viser(f"lowerarm01.{cote}", f"wrist.{cote}", cible)
        # La main : d'abord les doigts, puis la paume.
        w = self.b(f"wrist.{cote}")
        p = w.head.copy()
        f = (self.b(f"finger3-1.{cote}").head - p).normalized()
        doigts = Vector((doigts[0] * s, doigts[1], doigts[2])).normalized()
        r1 = f.rotation_difference(doigts)
        travers = r1 @ (self.b(f"finger2-1.{cote}").head - self.b(f"finger5-1.{cote}").head)
        n = travers.cross(doigts).normalized() * -s
        voulu = Vector((paume[0] * s, paume[1], paume[2]))
        voulu = (voulu - doigts * voulu.dot(doigts)).normalized()
        angle = math.atan2(n.cross(voulu).dot(doigts), n.dot(voulu))
        r = (Quaternion(doigts, angle) @ r1).to_matrix().to_4x4()
        # Une part de la rotation revient à l'avant-bras, comme dans la réalité.
        w.matrix = Matrix.Translation(p) @ r @ Matrix.Translation(-p) @ w.matrix
        self._maj()

    def plier_doigts(self, cote, degres):
        for doigt in range(2, 6):
            for k, part in ((1, 0.6), (2, 1.0), (3, 0.7)):
                b = self.b(f"finger{doigt}-{k}.{cote}")
                b.rotation_quaternion = Quaternion((1, 0, 0), math.radians(degres * part)) @ b.rotation_quaternion
        self._maj()

    def remettre(self):
        for b in self.os.pose.bones:
            b.matrix_basis = Matrix()
        self._maj()

    def asseoir(self, penche=6.0):
        for c in "LR":
            s = 1 if c == "L" else -1
            h, g, a = (self.b(f"{n}.{c}").head.copy() for n in ("upperleg01", "lowerleg01", "foot"))
            cuisse, jambe = (g - h).length, (a - g).length
            genou = h + Vector((s * 0.05, -1, -0.04)).normalized() * cuisse
            self.viser(f"upperleg01.{c}", f"lowerleg01.{c}", genou)
            self.viser(f"lowerleg01.{c}", f"foot.{c}", genou + Vector((0, 0.10, -1)).normalized() * jambe)
            self.tourner(f"foot.{c}", "X", 4)
        self.tourner("spine05", "X", penche)

    def tete(self, lacet, tangage, roulis=0.0):
        """En degrés : vers sa gauche, vers le bas, sur le côté."""
        for os_, part in (("neck01", 0.2), ("neck02", 0.2), ("head", 0.6)):
            self.tourner(os_, "Z", lacet * part)
            self.tourner(os_, "X", tangage * part)
            self.tourner(os_, "Y", roulis * part)

    def visage(self, bouche=0.0, paupieres=0.0):
        """`bouche` et `paupieres` : 0 au repos ; 1, bouche ouverte, yeux fermés."""
        if bouche:
            self.tourner("jaw", "X", 13 * bouche)
        if paupieres:
            for c in "LR":
                self.tourner(f"orbicularis03.{c}", "X", 26 * paupieres)

    def but(self, gauche, devant, haut):
        """Un point donné depuis le siège : vers sa gauche, devant son bassin, au-dessus du plancher."""
        return Vector((gauche - self.dx, -devant - self.dy, haut - self.dz))

    def placer(self, repere, assis=True):
        """`repere` : le sol au milieu du siège, y vers l'avant ; debout, le bassin est à l'aplomb."""
        self.remettre()
        h = (self.b("upperleg01.L").head + self.b("upperleg01.R").head) / 2
        self.dx, self.dy, self.dz = 0.0, (0.10 if assis else 0) - h.y, (0.575 - h.z) if assis else 0.0
        self.os.matrix_world = repere @ Matrix.Rotation(pi, 4, "Z") @ Matrix.Translation((self.dx, self.dy, self.dz))
        self._maj()

    def poser(self, t):
        self.remettre()
        ACTIONS[self.role["action"]](self, t, random.Random(self.role["nom"] + "geste"))


# --- Mouvements : tout est périodique sur `t` ----------------------------------------------------------------------------

def onde(t, k, phase=0.0):
    return sin(2 * pi * (k * t + phase))


def bosse(t, centre, monte, tient=0.0):
    """0, puis 1 autour de `centre`, avec un départ et une arrivée doux."""
    d = abs((t - centre + 0.5) % 1 - 0.5)
    x = min(1, max(0, 1 - (d - tient / 2) / monte))
    return x * x * (3 - 2 * x)


def _vivre(p, t, h, penche, regards, debout=False):
    """Respiration, regards successifs et clignements communs à tous. `regards` : (lacet, tangage) l'un après l'autre."""
    if not debout:
        p.asseoir(penche)
    f = h.random()
    p.tourner("spine02", "X", -0.9 * onde(t, 3, f))
    p.tourner("spine04", "Y", 0.8 * onde(t, 1, f))
    p.tourner("spine03", "Z", 1.2 * onde(t, 1, f + 0.3))
    n = len(regards)
    lacet = tangage = total = 0
    for i, (l, g) in enumerate(regards):
        w = bosse(t, (i + 0.5) / n + 0.03, 0.10, max(0.0, 1 / n - 0.10)) if n > 1 else 1
        lacet, tangage, total = lacet + l * w, tangage + g * w, total + w
    lacet, tangage = lacet / max(total, 1e-6), tangage / max(total, 1e-6)
    cligne = max(bosse((t + f) % 1, c, 0.013, 0.006) for c in (0.08, 0.41, 0.74))
    p.tete(lacet + 1.0 * onde(t, 2, f), tangage + 0.8 * onde(t, 3, f + 0.2), 1.0 * onde(t, 1, f))
    p.visage(0, cligne)


def _bouche(t, f, force=1.0):
    return force * max(0.0, 0.30 + 0.35 * onde(t, 23, f) + 0.25 * onde(t, 31, f * 2))


def ecouter(p, t, h):
    s = h.choice((-1, 1))
    _vivre(p, t, h, h.uniform(-2, 6), [(0, 2), (s * h.uniform(12, 24), 4), (s * -6, 0)])
    x = h.uniform(0.05, 0.09)
    p.main("L", p.but(x, 0.37, 0.80), doigts=(-0.8, -0.5, -0.05))
    p.main("R", p.but(-x, 0.42, 0.785), doigts=(-0.8, -0.5, -0.05))
    for c in "LR":
        p.plier_doigts(c, 16)


def ecrire(p, t, h):
    _vivre(p, t, h, 13, [(-3, 24), (-5, 27), (4, 5), (-3, 25)])
    # La main avance le long de la ligne, puis revient.
    u = (t * 4) % 1
    ligne = u / 0.85 if u < 0.85 else 1 - (u - 0.85) / 0.15
    p.main("L", p.but(0.16, 0.38, 0.785), doigts=(-0.6, -0.8, -0.05))
    p.main("R", p.but(-0.17 + 0.07 * ligne, 0.36 + 0.004 * onde(t, 37), 0.80 + 0.004 * onde(t, 29)), doigts=(-0.45, -0.8, -0.25), paume=(-0.6, 0, -1))
    p.plier_doigts("L", 10)
    p.plier_doigts("R", 38)


def taper(p, t, h):
    _vivre(p, t, h, 9, [(0, 17), (3, 20), (h.choice((-1, 1)) * 14, 3), (0, 18)])
    haut = p.role.get("table", 0.735) + 0.075
    for c, s, k in (("L", 1, 19), ("R", -1, 23)):
        p.main(c, p.but(s * 0.10 + 0.012 * onde(t, 5, s * 0.2), 0.36, haut + 0.009 * onde(t, k)), doigts=(-0.12, -1, -0.12))
        p.plier_doigts(c, 24 + 7 * onde(t, k + 6))


def telephoner(p, t, h):
    """Consulte son téléphone tenu devant soi."""
    _vivre(p, t, h, 7, [(4, 27), (4, 29), (-10, 3), (4, 27)])
    p.main("L", p.but(0.07, 0.30, 0.86), doigts=(-0.35, -0.8, 0.55), paume=(-0.3, 0.8, 0.7))
    p.main("R", p.but(-0.09, 0.40 + 0.012 * bosse((t * 5) % 1, 0.5, 0.3), 0.84), doigts=(-0.75, -0.5, 0.25))
    for c in "LR":
        p.plier_doigts(c, 30)


def converser(p, t, h):
    """Tourné vers son voisin ; `role["vers"]` : 1 à sa gauche, -1 à sa droite ; `tour` : le moment où il parle."""
    s, f = p.role["vers"], p.role.get("tour", 0.25)
    parle = bosse(t, f, 0.05, 0.42)
    _vivre(p, t, h, 4, [(s * 48, 3), (s * 40, 6), (s * 52, 1)])
    p.tourner("spine03", "Z", s * 9)
    a, b = ("L", "R") if s > 0 else ("R", "L")
    c = 1 if a == "L" else -1
    p.main(b, p.but(-c * 0.08, 0.38, 0.79), doigts=(-0.8, -0.5, -0.05))
    p.main(a, p.but(c * (0.20 + 0.05 * parle * onde(t, 5)), 0.36, 0.80 + parle * (0.10 + 0.05 * onde(t, 4, 0.2))), doigts=(-0.3, -0.9, 0.35 * parle), paume=(-1, 0, -1 + parle))
    for x in "LR":
        p.plier_doigts(x, 20)
    p.visage(_bouche(t, f) * parle)


def presider(p, t, h):
    _vivre(p, t, h, 4, [(0, 12), (22, 8), (0, 24), (-20, 9)])
    p.main("L", p.but(0.17, 0.44, 0.80), doigts=(-0.8, -0.6, -0.05))
    p.main("R", p.but(-0.17 + 0.03 * onde(t, 2), 0.44, 0.80), doigts=(-0.8, -0.6, -0.05))
    for c in "LR":
        p.plier_doigts(c, 14)


def haranguer(p, t, h):
    """L'orateur, debout à la tribune."""
    _vivre(p, t, h, 0, [(-14, 3), (6, 16), (22, 1), (-4, 4), (4, 17)], debout=True)
    p.tourner("spine05", "X", 6)
    geste = bosse(t, 0.30, 0.10, 0.22) + bosse(t, 0.78, 0.09, 0.10)
    haut = p.role["table"]
    p.main("L", p.but(0.30, 0.34, haut + 0.04), doigts=(-0.5, -0.9, -0.05))
    repos, leve = p.but(-0.28, 0.34, haut + 0.04), p.but(-0.30 + 0.05 * onde(t, 4), 0.42, haut + 0.29 + 0.055 * onde(t, 6))
    p.main("R", repos.lerp(leve, geste), doigts=(-0.4, -0.9, 0.55 * geste - 0.05), paume=(-geste, 0, -1 + 0.8 * geste))
    p.plier_doigts("L", 12)
    p.plier_doigts("R", 12 + 14 * geste)
    p.visage(_bouche(t, 0.1, 1.0 - 0.8 * bosse(t, 0.52, 0.02, 0.03)))


def veiller(p, t, h):
    """L'huissier, debout, les mains croisées devant lui."""
    _vivre(p, t, h, 0, [(0, 2), (28, 4), (-24, 3)], debout=True)
    p.tourner("root", "Y", 0.5 * onde(t, 1))
    p.main("L", p.but(0.03, 0.17, 0.90), doigts=(-0.75, -0.2, -0.7), paume=(0, 1, 0))
    p.main("R", p.but(-0.03, 0.20, 0.91), doigts=(-0.75, -0.2, -0.7), paume=(0, 1, 0))
    for c in "LR":
        p.plier_doigts(c, 18)


ACTIONS = {f.__name__: f for f in (ecouter, ecrire, taper, telephoner, converser, presider, haranguer, veiller)}


# --- Distribution ------------------------------------------------------------------------------------------------------

def _r(nom, femme, age, origine, peau, cheveux, costume, action, siege=None, **plus):
    return dict(nom=nom, femme=bool(femme), age=age, origine=origine, peau=peau, cheveux=cheveux, costume=costume, action=action, siege=siege, **plus)


ARGENT, POIVRE, BRUN, CHATAIN, ROUX = (3.2, (.95, .97, 1.0)), (1.7, (.9, .92, .95)), (True, (.13, .10, .08)), (True, (.42, .27, .16)), (1.6, (.75, .33, .14))
NOIR, MARINE, GRIS, BORDEAUX, VERT = (True, (.16, .16, .18)), (True, (.12, .16, .32)), (True, (.5, .5, .52)), (True, (.42, .10, .14)), (True, (.13, .28, .22))
C, A, F = "caucasian", "asian", "african"
RAYE, SOMBRE, CRAVATE, CROISE = "toigo_male_suit_3", "male_elegantsuit01", "toigo_male_suit_tie_and_jacket", "toigo_male_double-breasted_suit"
TAILLEUR, TAILLEUR2, CROISE_F, CHEMISIER = "toigo_female_suit", "toigo_female_suit_2", "toigo_female_double-breasted_suit", "female_elegantsuit01"

ROLES = [
    # À l'estrade.
    _r("orateur", 0, .66, C, "middleage_caucasian_male", "short02", SOMBRE, "haranguer", lieu=("debout", 0.0, 1.22, 1.35, 180), table=0.85, chevelure=POIVRE),
    _r("presidente", 1, .70, C, "middleage_caucasian_female", "toigo_curled_under_bob", TAILLEUR, "presider", lieu=("assis", 0.0, 2.50, 2.15, 180), teinte=MARINE, chevelure=CHATAIN),
    _r("secretaire1", 0, .55, F, "mindfront_skin_male_african_middleage", "short04", CRAVATE, "ecrire", lieu=("assis", -2.3, 2.02, 1.35, 180)),
    _r("secretaire2", 1, .52, A, "middleage_asian_female", "bob02", TAILLEUR2, "taper", lieu=("assis", 2.6, 2.02, 1.35, 180), teinte=NOIR, chevelure=BRUN),
    _r("stenographe1", 1, .55, C, "young_caucasian_female", "ponytail01", CHEMISIER, "taper", lieu=("assis", -0.9, 0.30, 0.0, 180)),
    _r("stenographe2", 0, .50, C, "young_caucasian_male", "short03", RAYE, "taper", lieu=("assis", 0.3, 0.30, 0.0, 180)),
    _r("huissier", 0, .62, C, "old_caucasian_male", "short01", "toigo_suit_with_jacket_and_bowtie", "veiller", lieu=("debout", 5.0, 0.35, 0.0, 155), souliers="shoes04", chevelure=ARGENT),
    # Devant nous, de dos.
    _r("dos1", 0, .72, C, "old_caucasian_male", "short04", SOMBRE, "ecouter", 258, chevelure=ARGENT),
    _r("dos2", 1, .55, C, "young_caucasian_female", "long01", TAILLEUR, "ecrire", 409, teinte=BORDEAUX),
    _r("ministre1", 0, .62, C, "middleage_caucasian_male", "short02", SOMBRE, "converser", -5, vers=-1, tour=0.25),
    _r("ministre2", 1, .60, F, "middleage_african_female", "braid01", CROISE_F, "converser", -6, vers=1, tour=0.75, teinte=GRIS),
    # À gauche.
    _r("gauche1", 1, .58, C, "middleage_caucasian_female", "toigo_blunt_bob", CROISE_F, "converser", 249, vers=1, tour=0.75, teinte=VERT, chevelure=CHATAIN),
    _r("gauche2", 0, .60, A, "middleage_asian_male", "short03", RAYE, "converser", 250, vers=-1, tour=0.25),
    _r("gauche3", 0, .58, F, "middleage_african_male", "short04", SOMBRE, "ecouter", 92, lunettes="kwnet_at_optical_glasses"),
    _r("gauche4", 1, .66, C, "old_caucasian_female", "toigo_curled_under_bob", TAILLEUR2, "ecouter", 86, teinte=GRIS, chevelure=ARGENT),
    _r("gauche5", 0, .55, C, "toigo_light_skin_male_ginger", "short02", CRAVATE, "telephoner", 197, chevelure=ROUX),
    _r("gauche6", 0, .70, C, "old_caucasian_male", "short01", CROISE, "ecouter", 309, chevelure=ARGENT),
    # À droite.
    _r("droite1", 0, .52, C, "young_caucasian_male", "short02", SOMBRE, "telephoner", 415),
    _r("droite2", 1, .55, F, "young_african_female", "bob02", TAILLEUR, "ecrire", 420, teinte=NOIR, chevelure=BRUN),
    _r("droite3", 0, .68, C, "middleage_caucasian_male", "short01", RAYE, "ecouter", 501, lunettes="kwnet_at_optical_glasses", poids=.65, chevelure=POIVRE),
    _r("droite4", 1, .60, A, "middleage_asian_female", "toigo_blunt_bob", TAILLEUR2, "taper", 510, teinte=MARINE, chevelure=BRUN),
    _r("droite5", 0, .60, C, "middleage_caucasian_male", "short03", CROISE, "ecrire", 468),
]


def repere(role, sieges):
    """Le sol à la place du rôle, y vers l'avant. `sieges` : repère de chaque siège, par numéro."""
    if role["siege"] is not None:
        return sieges[role["siege"]]
    _, x, y, z, cap = role["lieu"]
    return Matrix.Translation((x, y, z)) @ Matrix.Rotation(math.radians(cap), 4, "Z")


def accessoires(p):
    """L'ordinateur, la feuille, le stylo ou le téléphone que demande l'action."""
    from matieres import matiere

    def boite(nom, x, y, z, centre, mat, pivot=Matrix()):
        me = bpy.data.meshes.new(nom)
        me.from_pydata([(centre[0] + i * x / 2, centre[1] + j * y / 2, centre[2] + k * z / 2) for i in (-1, 1) for j in (-1, 1) for k in (-1, 1)], [],
                       [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)])
        me.transform(pivot)
        me.materials.append(matiere(mat))
        o = bpy.data.objects.new(f"accessoire_{p.role['nom']}_{nom}", me)
        bpy.context.scene.collection.objects.link(o)
        return o

    def poser(o):
        o.parent = p.os

    def tenir(o, cote):
        """Attache l'objet à la main, dans la posture actuelle."""
        os_ = f"wrist.{cote}"
        monde = p.os.matrix_world @ o.matrix_basis
        o.parent, o.parent_type, o.parent_bone = p.os, "BONE", os_
        bpy.context.view_layer.update()
        o.matrix_world = monde

    action, haut = p.role["action"], p.role.get("table", 0.735) + 0.025
    if action == "taper":
        charniere = p.but(0, 0.50, haut + 0.012)
        ecran = Matrix.Translation(charniere) @ Matrix.Rotation(math.radians(18), 4, "X")
        for o in (boite("clavier", 0.31, 0.21, 0.014, p.but(0, 0.40, haut + 0.007), "acier"), boite("touches", 0.27, 0.10, 0.002, p.but(0, 0.43, haut + 0.015), "encre"),
                  boite("ecran", 0.31, 0.006, 0.20, (0, 0, 0.10), "acier", ecran)):
            poser(o)
    if action in ("ecrire", "presider", "haranguer"):
        for k, (x, y) in enumerate(((-0.12, 0.42), (0.10, 0.43))):
            b = p.but(x, y, haut + 0.003 * (k + 1))
            poser(boite(f"feuille{k}", 0.19, 0.27, 0.002, (0, 0, 0), "papier", Matrix.Translation(b) @ Matrix.Rotation(0.12 * (1 - 2 * k), 4, "Z")))
    if action == "ecrire":
        a, b = p.b("finger2-3.R").tail.copy(), p.b("finger2-1.R").head.copy()
        axe = (b - a + Vector((0, 0.02, 0.05))).normalized()
        tenir(boite("stylo", 0.008, 0.008, 0.14, (0, 0, 0.06), "encre", Matrix.Translation(a) @ axe.to_track_quat("Z", "Y").to_matrix().to_4x4()), "R")
    if action == "telephoner":
        paume = (p.b("wrist.L").head + p.b("finger3-1.L").head * 2) / 3
        haut_ = (p.b("finger3-1.L").head - p.b("wrist.L").head).normalized()
        vers = (p.b("head").head - paume)
        n = (vers - haut_ * vers.dot(haut_)).normalized()
        m = Matrix((haut_.cross(n), haut_, n)).transposed().to_4x4()
        tenir(boite("telephone", 0.072, 0.15, 0.009, (0, 0.03, 0.026), "encre", Matrix.Translation(paume) @ m), "L")


def fabriquer(role, fichier):
    """Crée une personne à l'origine, anime sa boucle et enregistre le fichier."""
    for x in list(bpy.data.objects):
        bpy.data.objects.remove(x)
    p = Personne(role, creer(role))
    p.placer(Matrix(), role["siege"] is not None or role["lieu"][0] == "assis")
    p.poser(0)
    accessoires(p)
    for i in range(IMAGES):
        p.poser(i / IMAGES)
        for b in p.os.pose.bones:
            b.keyframe_insert("location", frame=i)
            b.keyframe_insert("rotation_quaternion", frame=i)
    bpy.context.scene.frame_set(0)
    # À plusieurs mètres, des textures plus fines ne se verraient pas, et rempliraient la mémoire.
    for image in bpy.data.images:
        l, h = image.size
        if max(l, h) > 1024:
            image.scale(l * 1024 // max(l, h), h * 1024 // max(l, h))
            image.pack()
    bpy.ops.file.pack_all()
    bpy.ops.wm.save_as_mainfile(filepath=str(fichier), compress=False)
    print("PERSONNE :", role["nom"], flush=True)


def importer(dossier, sieges):
    """Assoit dans la salle ouverte les personnes enregistrées dans `dossier`."""
    for role in ROLES:
        with bpy.data.libraries.load(str(Path(dossier).resolve() / f"{role['nom']}.blend"), link=False) as (de, vers):
            vers.objects = de.objects
        for o in vers.objects:
            bpy.context.scene.collection.objects.link(o)
        os_ = bpy.data.objects[f"squelette_{role['nom']}"]
        os_.matrix_world = repere(role, sieges) @ os_.matrix_basis


def main(args):
    import matieres  # noqa: F401
    sortie, *noms = args
    Path(sortie).mkdir(parents=True, exist_ok=True)
    for role in ROLES:
        if role["nom"] in noms:
            bpy.ops.wm.read_homefile(app_template="")
            matieres._faites.clear()
            fabriquer(role, Path(sortie).resolve() / f"{role['nom']}.blend")


if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    main(sys.argv[sys.argv.index("--") + 1:])
