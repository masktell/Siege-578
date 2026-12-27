"""Contenu des fichiers JSON lus par l'application Android."""
from __future__ import annotations

import hashlib
import json
import re
import unicodedata
from datetime import date, datetime, timezone

from .modeles import Acteurs, Depute, Groupe, PositionGroupe, Scrutin, VotesDeputes
from .textes import Bloc
from .transcriptions import Annuaire, Transcription

VERSION = 3
LONGUEUR_TITRE = 60  # du titre dans le nom d'un fichier
_PRESIDENCE = re.compile(r"^(?:M\.|Mme) l[ea] président|, présidente?$", re.IGNORECASE)
_GROUPE_DANS_LE_NOM = re.compile(r"\s*\([^)]*\)\s*$")
GROUPE_INCONNU = {"nom": "Ancien groupe", "sigle": "?", "couleur": "#8D949A"}


def horodatage(instant: datetime) -> str:
    """Heure UTC employée dans les noms de fichiers ; l'ordre des noms suit celui du temps."""
    return f"{instant.astimezone(timezone.utc):%Y%m%dT%H%M%SZ}"


def en_json(donnees: dict) -> bytes:
    return json.dumps(donnees, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")


def _nommer(debut: str, donnees: dict) -> tuple[str, bytes]:
    """Nom lié au contenu : un fichier identique garde le même nom."""
    contenu = en_json(donnees)
    return f"{debut}-{hashlib.sha256(contenu).hexdigest()[:12]}.json", contenu


def _titre_court(titre: str) -> str:
    """Titre réduit à des minuscules, chiffres et tirets, coupé entre deux mots."""
    sans_accent = unicodedata.normalize("NFKD", titre.lower().replace("œ", "oe").replace("æ", "ae"))
    mots = re.findall(r"[a-z0-9]+", "".join(c for c in sans_accent if not unicodedata.combining(c)))
    court = "-".join(mots)
    if len(court) > LONGUEUR_TITRE:
        court = court[: LONGUEUR_TITRE + 1].rpartition("-")[0] or court[:LONGUEUR_TITRE]
    return court or "vote"


def _position(g: PositionGroupe) -> str | None:
    """Choix qui a le plus de voix ; None s'il y a autant de pour que de contre en tête, ou aucune voix.

    À égalité avec l'abstention, le pour ou le contre l'emporte.

    La position annoncée par la source est ignorée : elle contredit parfois son propre décompte.
    """
    if g.abstentions > max(g.pour, g.contre):
        return "abstention"
    if g.pour == g.contre:  # couvre aussi « aucune voix »
        return None
    return "pour" if g.pour > g.contre else "contre"


def fichier_scrutin(
    s: Scrutin, loi: tuple[str, str], fiche: dict, a_verifier: bool, texte: str, debats: list[dict], deputes: list[dict],
) -> tuple[str, bytes]:
    """Tout ce qui concerne un vote. `texte` et `debats` citent les fichiers à part ; `deputes` : voir `lignes_votes`."""
    return _nommer(
        f"{s.date.isoformat()}_{_titre_court(fiche['titre_simple'])}_{s.uid}",
        {
            "uid": s.uid,
            "date": s.date.isoformat(),
            "type": s.type_libelle,
            "titre_officiel": s.titre,
            "loi": {"id": loi[0], "titre": loi[1]},
            "fiche": fiche,
            "a_verifier": a_verifier,
            "texte": texte,
            "debats": debats,
            "resultat": {
                "sort": s.sort,
                "votants": s.votants,
                "pour": s.pour,
                "contre": s.contre,
                "abstentions": s.abstentions,
            },
            "groupes": [
                {
                    "organe_ref": g.organe_ref,
                    "position": _position(g),
                    "pour": g.pour,
                    "contre": g.contre,
                    "abstentions": g.abstentions,
                }
                for g in s.groupes
            ],
            "deputes": deputes,
        },
    )


def lignes_votes(jour: date, votes: VotesDeputes, deputes: dict[str, Depute]) -> list[dict]:
    """Vote de chaque député en fonction ce jour-là. Sans `vote`, il n'a pas voté.

    L'Assemblée ne publie les présences qu'en commission : rien ne dit si un non-votant était absent.
    Les valeurs vides sont omises, pour un fichier plus léger.
    """
    lignes = []
    en_fonction = {ref for ref, d in deputes.items() if d.depuis <= jour}
    for ref in sorted(en_fonction | set(votes.voix) | set(votes.causes)):
        d, v = deputes.get(ref), votes.voix.get(ref)
        ligne = {
            "id": ref,
            "nom": d and d.nom,
            "groupe": v.organe_ref if v else d and d.organe_ref,
            "siege": v.siege if v else d and d.siege,
            "vote": v and v.choix,
            "delegation": bool(v and v.delegation),
            "cause": None if v else votes.causes.get(ref),
        }
        lignes.append({k: x for k, x in ligne.items() if x})
    return lignes


def fichier_texte(uid: str, jour: date, titre: str, blocs: list[Bloc]) -> tuple[str, bytes]:
    """Texte complet de la loi : `t` donne le genre de chaque bloc (division, article, mention ou alinea)."""
    return _nommer(f"{jour.isoformat()}_texte-{uid}", {"uid": uid, "titre": titre, "blocs": [{"t": g, "x": x} for g, x in blocs]})


def fichier_debat(uid: str, rang: int, t: Transcription, acteurs: Acteurs, annuaire: Annuaire, video: str | None = None) -> tuple[str, bytes]:
    """Débats d'une réunion ou d'une séance : les orateurs une fois chacun, puis titres et paroles dans l'ordre.

    Qui préside parle au nom de l'Assemblée : son groupe n'est pas donné.
    Avec une vidéo, `debut` donne la seconde où commence chaque prise de parole.
    """
    if all(p.instant is None for p in t.paroles):  # sans repère, la vidéo de toute la séance ne sert à rien
        video = None
    orateurs: dict[tuple, int] = {}
    lignes = []
    for p in t.paroles:
        ligne: dict = {"texte": p.texte}
        if p.titre:
            ligne["titre"] = p.niveau or 1
        elif p.orateur:
            ligne["orateur"] = orateurs.setdefault((p.orateur, p.acteur_ref), len(orateurs))
            if video and p.instant is not None:
                ligne["debut"] = p.instant
        lignes.append(ligne)
    liste = []
    for nom, acteur in orateurs:
        groupe = None if _PRESIDENCE.search(nom) else acteurs.groupe_par_acteur.get(acteur or "") or annuaire.groupe(nom)
        personne = {"nom": _GROUPE_DANS_LE_NOM.sub("", nom), "id": acteur, "groupe": groupe}
        liste.append({k: x for k, x in personne.items() if x})
    return _nommer(
        f"{t.jour.isoformat()}_debat-{uid}-{rang:02}",
        {"uid": uid, "titre": t.titre, "date": t.jour.isoformat(), "orateurs": liste, "paroles": lignes}
        | ({"video": video} if video else {}),
    )


def fichier_groupes(groupes: list[Groupe], refs: set[str], suites: dict[str, str], actifs: set[str]) -> tuple[str, bytes]:
    """`suite` : le groupe actuel qui continue celui-ci. `disparu` : le groupe n'existe plus et rien ne le continue."""
    connus = {g.organe_ref: {"nom": g.nom, "sigle": g.sigle, "couleur": g.couleur} for g in groupes}

    def sort(ref: str) -> dict:
        if ref in suites:
            return {"suite": suites[ref]}
        return {} if ref in actifs else {"disparu": True}

    cites = refs | {suites[ref] for ref in refs if ref in suites}
    return _nommer("groupes", {ref: connus.get(ref, GROUPE_INCONNU) | sort(ref) for ref in cites})


def fichier_index(publies: dict[str, dict], groupes: str, maintenant: datetime, alerte: dict | None = None) -> tuple[str, bytes]:
    """Liste des lois et de leurs scrutins, du vote le plus récent au plus ancien.

    `alerte` : panne du robot à montrer dans l'application, `{"type": "credits", "plafond" ou "plafond_jour", "depuis": jour}`.
    """
    lois: dict[str, dict] = {}
    for uid, p in sorted(publies.items(), key=lambda e: (e[1]["date"], e[0]), reverse=True):
        # Le premier scrutin rencontré, le plus récent, donne la date et le titre de la loi.
        loi = lois.setdefault(
            p["loi_id"],
            {"id": p["loi_id"], "titre": p["loi_titre"], "dernier_vote": p["date"], "scrutins": []},
        )
        loi["scrutins"].append({"uid": uid, "date": p["date"], "fichier": p["fichier"], "categorie": p["categorie"]})
    contenu = {
        "version": VERSION,
        "genere_le": f"{maintenant.astimezone(timezone.utc):%Y-%m-%dT%H:%M:%SZ}",
        "groupes": groupes,
        "lois": list(lois.values()),
    } | ({"alerte": alerte} if alerte else {})
    return f"index-{horodatage(maintenant)}.json", en_json(contenu)
