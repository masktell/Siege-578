"""Calcule, depuis le siège de l'application, les images des personnes en mouvement : une vignette par personne ou par groupe.

Usage : blender -b SALLE.blend -P outils/salle/animer.py -- SORTIE [--echantillons N] [--debut N] [--fin N] [--pas N]
SALLE.blend : enregistré par `salle.py`. SORTIE reçoit `cadres.json` (la place de chaque vignette), puis `0000.png`… : toutes les
vignettes d'un même instant. Les images déjà là sont gardées.
"""
import json
import math
import sys
import time
from pathlib import Path

import bpy
from mathutils import Matrix, Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
import personnes  # noqa: E402

FINESSE = 30          # pixels par degré, autant que les faces du cube en leur milieu
MARGE = 0.13          # mètres autour des os : la chair, les habits et l'ombre
MOBILES = ("spine0", "neck", "head", "upperarm", "lowerarm", "wrist", "finger", "special")


def option(args, nom, defaut):
    if nom not in args:
        return defaut
    i = args.index(nom)
    v = int(args[i + 1])
    del args[i:i + 2]
    return v


def repere_de_vue(d):
    """Passage de la caméra à la salle, pour une caméra droite qui vise `d`."""
    d = d.normalized()
    droite = d.cross(Vector((0, 0, 1))).normalized()
    return Matrix((droite, droite.cross(d), -d)).transposed()


def etendues(oeil):
    """Pour chaque personne, les points que le haut du corps occupe pendant la boucle."""
    points = {r["nom"]: [] for r in personnes.ROLES}
    for i in range(0, personnes.IMAGES, 6):
        bpy.context.scene.frame_set(i)
        for nom, suite in points.items():
            os_ = bpy.data.objects[f"squelette_{nom}"]
            for b in os_.pose.bones:
                if b.name.startswith(MOBILES):
                    for q in (b.head, b.tail):
                        v = os_.matrix_world @ q
                        haut = 0.20 if b.name == "head" else MARGE
                        suite += [v + Vector(e) - oeil for e in ((MARGE, 0, 0), (-MARGE, 0, 0), (0, MARGE, 0), (0, -MARGE, 0), (0, 0, haut), (0, 0, -MARGE))]
    return points


def cadrer(points):
    """Direction visée et demi-tangentes du plus petit cadre droit autour des points."""
    d = sum((q.normalized() for q in points), Vector())
    for _ in range(4):
        m = repere_de_vue(d)
        l = [m.transposed() @ q for q in points]
        x, y = [q.x / -q.z for q in l], [q.y / -q.z for q in l]
        d = m @ Vector(((min(x) + max(x)) / 2, (min(y) + max(y)) / 2, -1))
    return d.normalized(), (max(x) - min(x)) / 2, (max(y) - min(y)) / 2


def se_touchent(a, b):
    m = repere_de_vue(a["d"]).transposed()
    c = m @ b["d"]
    return c.z < 0 and abs(c.x / -c.z) < a["tx"] + b["tx"] and abs(c.y / -c.z) < a["ty"] + b["ty"]


def grouper(oeil):
    groupes = [dict(gens=[nom], points=points) for nom, points in etendues(oeil).items()]
    for g in groupes:
        g["d"], g["tx"], g["ty"] = cadrer(g["points"])
    while True:
        paire = next(((a, b) for i, a in enumerate(groupes) for b in groupes[i + 1:] if se_touchent(a, b)), None)
        if not paire:
            return groupes
        a, b = paire
        a["gens"] += b["gens"]
        a["points"] += b["points"]
        a["d"], a["tx"], a["ty"] = cadrer(a["points"])
        groupes.remove(b)


def ranger(cadres, largeur=1024):
    """Place les vignettes dans l'image commune, par étagères ; rend la taille de l'image, multiple de 16."""
    x = y = etage = 0
    for c in sorted(cadres, key=lambda c: -c["taille"][1]):
        l, h = c["taille"]
        if x + l > largeur:
            x, y, etage = 0, y + etage, 0
        c["place"] = [x, y]
        x, etage = x + l, max(etage, h)
    return [largeur, (y + etage + 15) // 16 * 16]


def objectif(cadres, taille):
    """La caméra qui peint chaque vignette à sa place dans l'image commune ; ailleurs, rien n'est calculé."""
    cas = []
    for c in cadres:
        (x, y), (l, h), (tx, ty) = c["place"], c["taille"], c["demi"]
        m = repere_de_vue(Vector(c["direction"]))
        droite, haut, arriere = m.col
        v = lambda a: f"vector({a.x:.7f}, {a.y:.7f}, {-a.z:.7f})"
        cas.append(f"""  if (x >= {x} && x < {x + l} && y >= {y} && y < {y + h}) {{
    direction = normalize({(2 * tx / l):.9f} * (x - {x + l / 2}) * {v(droite)} - {(2 * ty / h):.9f} * (y - {y + h / 2}) * {v(haut)} - {v(arriere)});
    return;
  }}""")
    return f"""shader camera(output point position = 0.0, output vector direction = vector(0, 0, 1), output color throughput = 1.0)
{{
  point p = camera_shader_raster_position();
  float x = p.x * {taille[0]}, y = (1 - p.y) * {taille[1]};
""" + "\n".join(cas) + "\n  throughput = 0.0;\n}\n"


def main(args):
    echantillons = option(args, "--echantillons", 8)
    debut, fin, pas = option(args, "--debut", 0), option(args, "--fin", personnes.IMAGES), option(args, "--pas", 1)
    sortie = Path(args[0]).resolve()
    sortie.mkdir(parents=True, exist_ok=True)
    scene = bpy.context.scene
    oeil = Vector(scene["oeil"])
    fichier = sortie / "cadres.json"
    if not fichier.exists():
        cadres = []
        for g in grouper(oeil):
            taille = [4 * round(math.degrees(math.atan(t)) * FINESSE / 2) for t in (g["tx"], g["ty"])]
            cadres.append(dict(gens=g["gens"], direction=list(g["d"]), demi=[g["tx"], g["ty"]], taille=taille))
        fichier.write_text(json.dumps(dict(taille=ranger(cadres), oeil=list(oeil), cadres=cadres), indent=1), encoding="utf-8")
    plan = json.loads(fichier.read_text(encoding="utf-8"))
    print("CADRES :", plan["taille"], [(c["gens"], c["taille"]) for c in plan["cadres"]], flush=True)

    texte = bpy.data.texts.new("objectif.osl")
    texte.write(objectif(plan["cadres"], plan["taille"]))
    c = bpy.data.cameras.new("vignettes")
    o = bpy.data.objects.new("vignettes", c)
    scene.collection.objects.link(o)
    o.location, scene.camera = oeil, o
    c.type, c.custom_mode, c.custom_shader, c.clip_start = "CUSTOM", "INTERNAL", texte, 0.02
    r = scene.render
    # Le même grain à chaque instant : ce qui ne bouge pas ne scintille pas.
    scene.cycles.samples, scene.cycles.seed, scene.cycles.use_animated_seed = echantillons, 0, False
    r.resolution_x, r.resolution_y = plan["taille"]
    # Rien à calculer hors du rectangle qui entoure les vignettes.
    l, h = plan["taille"]
    zones = [(*c["place"], *c["taille"]) for c in plan["cadres"]]
    r.use_border, r.use_crop_to_border = True, False
    r.border_min_x, r.border_max_x = min(z[0] for z in zones) / l, max(z[0] + z[2] for z in zones) / l
    r.border_min_y, r.border_max_y = 1 - max(z[1] + z[3] for z in zones) / h, 1 - min(z[1] for z in zones) / h
    for i in range(debut, fin, pas):
        image = sortie / f"{i:04d}.png"
        if image.exists():
            continue
        t = time.time()
        scene.frame_set(i)
        r.filepath = str(image)
        bpy.ops.render.render(write_still=True)
        print(f"IMAGE : {i} {time.time() - t:.1f} s", flush=True)


if __name__ == "__main__":
    main(sys.argv[sys.argv.index("--") + 1:])
