"""Matières de la salle : photos redressées par `textures.py`, ou motifs calculés."""
import bpy

DOSSIER = None
_faites = {}


def _noeuds(nom):
    m = bpy.data.materials.new(nom)
    m.use_nodes = True
    n = m.node_tree.nodes
    return m, n, m.node_tree.links, n["Principled BSDF"]


def _bosse(n, l, p, hauteur, force, distance=0.01):
    b = n.new("ShaderNodeBump")
    b.inputs["Strength"].default_value = force
    b.inputs["Distance"].default_value = distance
    l.new(hauteur, b.inputs["Height"])
    l.new(b.outputs[0], p.inputs["Normal"])


def _bruit(n, l, echelle, detail=6, etirement=(1, 1, 1), repere="Object", distorsion=0.0):
    c, m, b = n.new("ShaderNodeTexCoord"), n.new("ShaderNodeMapping"), n.new("ShaderNodeTexNoise")
    m.inputs["Scale"].default_value = etirement
    l.new(c.outputs[repere], m.inputs[0])
    l.new(m.outputs[0], b.inputs["Vector"])
    b.inputs["Scale"].default_value = echelle
    b.inputs["Detail"].default_value = detail
    b.inputs["Distortion"].default_value = distorsion
    return b.outputs[0]


def _degrade(n, l, valeur, *arrets):
    r = n.new("ShaderNodeValToRGB")
    e = r.color_ramp.elements
    while len(e) < len(arrets):
        e.new(0.5)
    for x, (place, couleur) in zip(e, arrets):
        x.position, x.color = place, (*couleur, 1)
    l.new(valeur, r.inputs[0])
    return r.outputs[0]


def unie(nom, couleur, rugosite=0.5, metal=0.0, vernis=0.0, bosse=0.0, grain=40, lumiere=0.0):
    m, n, l, p = _noeuds(nom)
    p.inputs["Base Color"].default_value = (*couleur, 1)
    p.inputs["Roughness"].default_value = rugosite
    p.inputs["Metallic"].default_value = metal
    p.inputs["Coat Weight"].default_value = vernis
    if bosse:
        _bosse(n, l, p, _bruit(n, l, grain), bosse)
    if lumiere:
        p.inputs["Emission Color"].default_value = (*couleur, 1)
        p.inputs["Emission Strength"].default_value = lumiere
    return m


def photo(nom, fichier=None, echelle=None, rugosite=0.6, bosse=0.0, vernis=0.0, distance=0.02, metal=0.0):
    """`echelle` : taille en mètres d'une répétition ; sans elle, l'image couvre la face une fois."""
    m, n, l, p = _noeuds(nom)
    t = n.new("ShaderNodeTexImage")
    t.image = bpy.data.images.load(str(DOSSIER / f"{fichier or nom}.png"), check_existing=True)
    t.extension = "MIRROR" if echelle else "EXTEND"
    if echelle:
        c, k = n.new("ShaderNodeTexCoord"), n.new("ShaderNodeMapping")
        k.inputs["Scale"].default_value = (1 / echelle[0], 1 / echelle[1], 1)
        l.new(c.outputs["UV"], k.inputs[0])
        l.new(k.outputs[0], t.inputs[0])
    l.new(t.outputs[0], p.inputs["Base Color"])
    p.inputs["Roughness"].default_value = rugosite
    p.inputs["Coat Weight"].default_value = vernis
    p.inputs["Metallic"].default_value = metal
    if bosse:
        _bosse(n, l, p, t.outputs[0], bosse, distance)
    return m


def velours(nom, sombre, clair, repere="Object"):
    m, n, l, p = _noeuds(nom)
    l.new(_degrade(n, l, _bruit(n, l, 3.5, 5, repere=repere), (0.3, sombre), (0.7, clair)), p.inputs["Base Color"])
    p.inputs["Roughness"].default_value = 0.85
    p.inputs["Sheen Weight"].default_value = 0.6
    p.inputs["Sheen Roughness"].default_value = 0.35
    p.inputs["Sheen Tint"].default_value = (1, 0.35, 0.4, 1)
    _bosse(n, l, p, _bruit(n, l, 260, 2, repere=repere), 0.25, 0.002)
    return m


def bois(nom, sombre, clair, vernis=0.5):
    """Veines dans le sens de la longueur (u)."""
    m, n, l, p = _noeuds(nom)
    veines = _bruit(n, l, 9, 5, (0.22, 16, 1), "UV", 0.35)
    l.new(_degrade(n, l, veines, (0.32, sombre), (0.68, clair)), p.inputs["Base Color"])
    p.inputs["Roughness"].default_value = 0.38
    p.inputs["Coat Weight"].default_value = vernis
    p.inputs["Coat Roughness"].default_value = 0.12
    _bosse(n, l, p, veines, 0.08, 0.004)
    return m


def marbre(nom, fond, veine, echelle=1.6, finesse=0.035, rugosite=0.22):
    m, n, l, p = _noeuds(nom)
    v = _bruit(n, l, echelle, 6, distorsion=0.7)
    l.new(_degrade(n, l, v, (0.5 - finesse * 3, fond), (0.5, veine), (0.5 + finesse, fond)), p.inputs["Base Color"])
    p.inputs["Roughness"].default_value = rugosite
    return m


def verre(nom, couleur, force):
    m, n, l, p = _noeuds(nom)
    e = n.new("ShaderNodeEmission")
    e.inputs[0].default_value = (*couleur, 1)
    e.inputs[1].default_value = force
    l.new(e.outputs[0], n["Material Output"].inputs[0])
    return m


def _catalogue():
    ROUGE, VIF = (0.25, 0.006, 0.016), (0.52, 0.018, 0.042)
    return {
        "velours": lambda k: velours(k, ROUGE, VIF),
        "tapis": lambda k: velours(k, (0.27, 0.010, 0.028), (0.38, 0.018, 0.045)),
        "tenture_rouge": lambda k: velours(k, (0.10, 0.003, 0.010), (0.16, 0.006, 0.018)),
        "bois": lambda k: bois(k, (0.155, 0.056, 0.019), (0.275, 0.108, 0.038)),
        "bois_sombre": lambda k: bois(k, (0.065, 0.020, 0.009), (0.115, 0.038, 0.015)),
        "cuir": lambda k: unie(k, (0.42, 0.17, 0.04), 0.4, vernis=0.3, bosse=0.1, grain=90),
        "or": lambda k: unie(k, (0.85, 0.55, 0.18), 0.32, metal=0.9, bosse=0.25, grain=45),
        "or_mat": lambda k: unie(k, (0.62, 0.40, 0.14), 0.5, metal=0.6, bosse=0.5, grain=30),
        "lettre": lambda k: unie(k, (0.85, 0.58, 0.20), 0.4, metal=0.25),
        "laiton": lambda k: unie(k, (0.83, 0.60, 0.25), 0.2, metal=1.0),
        "ivoire": lambda k: unie(k, (0.72, 0.66, 0.55), 0.5, bosse=0.05),
        "blanc": lambda k: unie(k, (0.76, 0.73, 0.68), 0.45),
        "bleu_gris": lambda k: unie(k, (0.20, 0.22, 0.30), 0.6),
        "nervure": lambda k: unie(k, (0.36, 0.26, 0.17), 0.7, bosse=0.4, grain=18),
        "creme": lambda k: unie(k, (0.55, 0.43, 0.30), 0.7, bosse=0.15, grain=12),
        "ocre": lambda k: unie(k, (0.40, 0.26, 0.13), 0.7, bosse=0.2, grain=12),
        "nuit": lambda k: unie(k, (0.025, 0.028, 0.045), 0.8),
        "colonne": lambda k: marbre(k, (0.64, 0.63, 0.61), (0.52, 0.52, 0.53), 5.0, 0.05, 0.16),
        "marbre_vert": lambda k: marbre(k, (0.045, 0.06, 0.052), (0.32, 0.36, 0.33), 2.5, 0.03),
        "marbre_clair": lambda k: marbre(k, (0.66, 0.64, 0.60), (0.36, 0.35, 0.35), 1.8, 0.03),
        "marbre_griotte": lambda k: marbre(k, (0.075, 0.017, 0.012), (0.15, 0.05, 0.035), 7, 0.03),
        "marbre_rose": lambda k: marbre(k, (0.34, 0.17, 0.145), (0.41, 0.23, 0.195), 4.0, 0.05, 0.4),
        "pierre": lambda k: unie(k, (0.62, 0.59, 0.54), 0.6, bosse=0.15, grain=8),
        "noir": lambda k: unie(k, (0.012, 0.012, 0.013), 0.42, bosse=0.35, grain=220),
        "acier": lambda k: unie(k, (0.05, 0.05, 0.055), 0.35, metal=0.8),
        "touche": lambda k: unie(k, (0.8, 0.8, 0.78), 0.3),
        "encre": lambda k: unie(k, (0.02, 0.02, 0.02), 0.6),
        "papier": lambda k: unie(k, (0.8, 0.79, 0.75), 0.8),
        "bleu": lambda k: unie(k, (0.01, 0.03, 0.22), 0.7),
        "drapeau_blanc": lambda k: unie(k, (0.8, 0.8, 0.8), 0.7),
        "rouge": lambda k: unie(k, (0.55, 0.012, 0.02), 0.7),
        "ecran": lambda k: unie(k, (0.33, 0.36, 0.72), 0.3, lumiere=0.25),
        "ecran_bandeau": lambda k: unie(k, (0.03, 0.06, 0.42), 0.3, lumiere=0.4),
        "verriere": lambda k: verre(k, (0.90, 0.95, 1.0), 1.7),
        "verriere_chaude": lambda k: verre(k, (1.0, 0.86, 0.62), 2.0),
        "hublot": lambda k: verre(k, (1.0, 0.95, 0.85), 4.0),
        "spot": lambda k: verre(k, (0.8, 0.95, 1.0), 14.0),
        "marbre_rouge": lambda k: photo(k, echelle=(2.6, 1.15), rugosite=0.25),
        "marbre_jaune": lambda k: photo(k, echelle=(1.9, 0.95), rugosite=0.25),
        "marbre_blanc": lambda k: photo(k, echelle=(0.45, 3.0), rugosite=0.22),
        "tapisserie": lambda k: photo(k, rugosite=0.95, bosse=0.15, distance=0.004),
        "bas_relief": lambda k: photo(k, bosse=0.6, distance=0.05),
        "tribune": lambda k: photo(k, rugosite=0.4, bosse=0.7, distance=0.05),
        "bureau": lambda k: photo(k, rugosite=0.35, bosse=0.5, vernis=0.3),
        "couronne": lambda k: photo(k, rugosite=0.4, bosse=0.6, distance=0.03),
        "balcon_long": lambda k: photo(k, bosse=0.6),
        "balcon_court": lambda k: photo(k, bosse=0.6),
        "sous_loge": lambda k: photo(k, bosse=0.4, rugosite=0.4),
        "plafond_loge": lambda k: photo(k, bosse=0.4, rugosite=0.4),
        "tenture": lambda k: photo(k, rugosite=0.9, bosse=0.2, distance=0.01),
    }


def matiere(nom):
    if nom not in _faites:
        fabrique = _catalogue().get(nom)
        _faites[nom] = fabrique(nom) if fabrique else photo(nom)
    return _faites[nom]
