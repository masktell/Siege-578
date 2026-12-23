"""Passage du compte rendu qui précède le résultat d'un scrutin, sans ce résultat."""
from __future__ import annotations

import logging
import re
from dataclasses import dataclass, replace

from .modeles import Acteurs, Parole, Scrutin

LIMITE = 45_000
SEUIL_COMPLEMENT = 3_000
LIMITE_DISCUSSION = 20_000
SEPARATEUR = "\n[…]\n"
TITRE_MAX = 3  # niveau le plus profond d'un titre qui ouvre une section de débat
PAROLES_AVANT = 3
PAROLES_APRES = 2

journal = logging.getLogger(__name__)

_NUMERO_DU_TITRE = re.compile(r"amend\w*\s+n[o°º]s?\s*(\d+)", re.IGNORECASE)
_AMENDEMENT_PARENT = re.compile(r"sous-amendement\b.*?\bà l['’]amendement\s+n[o°º]s?\s*(\d+)", re.IGNORECASE)
_LISTE_DE_NUMEROS = re.compile(
    r"\bn[o°º]s?((?:\s*(?:\d+|,|\bet\b|\bou\b|\bà\b|identiques?|rectifiée?s?|\(rect\.\)))+)"
)
_GROUPE_DANS_LE_NOM = re.compile(r"\s*\([^)]*\)\s*$")
_MILLIERS = re.compile(r"(?<=\d) (?=\d{3}(?!\d))")
_INCIDENT = re.compile(r"rappels? au règlement|quorum|suspension et reprise|fait personnel", re.IGNORECASE)
_PRESENTATION = re.compile(r"soutenir|saisi de|défendu|présent|la parole est à", re.IGNORECASE)
_VOTE = re.compile(r"mets? aux voix", re.IGNORECASE)
_ANNONCE = re.compile(r"Voici le résultat(?= du scrutin| *:)|Nombre de votants|Majorité requise pour l.adoption|Pour l.adoption\D{0,5}\d")
_SUITE = re.compile(r"\s*\(\s*suite\s*\)\s*$", re.IGNORECASE)

FORT = 2  # numéro cité juste avant le résultat
FAIBLE = 1  # numéro cité seulement après, ou scrutin sans numéro


@dataclass(frozen=True)
class Passage:
    texte: str
    trouve: bool


def numero_vote(scrutin: Scrutin) -> str | None:
    """Numéro de l'amendement voté : le premier du titre (celui du sous-amendement)."""
    m = _NUMERO_DU_TITRE.search(scrutin.titre)
    return m.group(1) if m else None


def cite(texte: str, numero: str) -> bool:
    """Le numéro figure dans une liste ouverte par « n° », « no » ou « nos »."""
    return any(numero in re.findall(r"\d+", m.group(1)) for m in _LISTE_DE_NUMEROS.finditer(texte))


def _motif(scrutin: Scrutin) -> re.Pattern[str]:
    if scrutin.type_code == "MOC":  # une motion de censure n'annonce que les voix « pour »
        return re.compile(rf"Pour l.adoption\D{{0,5}}{scrutin.pour}(\D|$)")
    return re.compile(
        rf"Nombre de votants\D{{0,5}}{scrutin.votants}\D.*?"
        rf"Pour l.adoption\D{{0,5}}{scrutin.pour}\D.*?Contre\D{{0,5}}{scrutin.contre}(\D|$)"
    )


def _resultats(scrutin: Scrutin, paroles: list[Parole]) -> list[int]:
    """Indices des paroles qui annoncent le résultat de ce scrutin (ou d'un scrutin identique)."""
    motif = _motif(scrutin)
    mot_cle = "censure" if scrutin.type_code == "MOC" else "ombre de votants"
    return [
        i
        for i, p in enumerate(paroles)
        if mot_cle in p.texte and motif.search(_MILLIERS.sub("", p.texte))
    ]


def _candidats(scrutin: Scrutin, paroles: list[Parole]) -> dict[int, int]:
    """Résultats possibles du scrutin, avec la force de l'indice qui le relie à ce résultat."""
    candidats = _resultats(scrutin, paroles)
    numero = numero_vote(scrutin)
    if numero is None:
        return dict.fromkeys(candidats, FAIBLE)
    retenus = {}
    for i in candidats:
        if any(cite(p.texte, numero) for p in paroles[max(0, i - PAROLES_AVANT) : i + 1]):
            retenus[i] = FORT
        elif any(cite(p.texte, numero) for p in paroles[i + 1 : i + PAROLES_APRES + 1]):
            retenus[i] = FAIBLE
    return retenus


def _attribuer(candidats: dict[int, dict[int, int]]) -> dict[int, set[int]]:
    """Retire à chaque scrutin les résultats que d'autres scrutins identiques lui prennent.

    Un indice fort l'emporte sur un indice faible ; un résultat revendiqué sans équivoque
    par un seul scrutin n'est plus disponible pour les autres.
    """
    restes = {n: set(c) for n, c in candidats.items()}
    for n, c in candidats.items():  # un scrutin numéroté qui a des indices forts ignore les faibles
        if FORT in c.values():
            restes[n] = {i for i, force in c.items() if force == FORT}
    for i in {i for c in restes.values() for i in c}:
        forts = {n for n, c in candidats.items() if i in restes[n] and c[i] == FORT}
        if forts:
            for n in restes:
                if n not in forts:
                    restes[n].discard(i)
    modifie = True
    while modifie:
        modifie = False
        seuls = [next(iter(c)) for c in restes.values() if len(c) == 1]
        pris = {i for i in seuls if seuls.count(i) == 1}
        for c in restes.values():
            if len(c) > 1 and c & pris:
                c -= pris
                modifie = True
    return restes


def _trouver_resultat(scrutin: Scrutin, paroles: list[Parole], scrutins_seance: list[Scrutin]) -> int | None:
    """Indice du résultat de ce scrutin, ou None si on ne peut pas l'affirmer."""
    identiques = {
        g.numero: _candidats(g, paroles)
        for g in [*scrutins_seance, scrutin]
        if (g.votants, g.pour, g.contre, g.type_code == "MOC")
        == (scrutin.votants, scrutin.pour, scrutin.contre, scrutin.type_code == "MOC")
    }
    restes = _attribuer(identiques)
    possibles = restes[scrutin.numero]
    if not possibles:
        journal.warning(
            "Scrutin %s : son résultat est déjà attribué à un autre scrutin, passage non retenu.",
            scrutin.uid,
        )
        return None
    en_lice = sorted(n for n, c in restes.items() if c & possibles)
    # Certain seulement si les scrutins en lice se partagent exactement ces résultats.
    if len(en_lice) == len(possibles) and all(restes[n] == possibles for n in en_lice):
        return sorted(possibles)[en_lice.index(scrutin.numero)]
    journal.warning(
        "Scrutin %s : %d résultats possibles pour %d scrutins en lice, passage non retenu.",
        scrutin.uid, len(possibles), len(en_lice),
    )
    return None


def _titres(paroles: list[Parole], avant: int):
    """Indices des titres de niveau <= 3 avant `avant`, du plus proche au plus lointain."""
    for j in range(avant - 1, -1, -1):
        p = paroles[j]
        if p.titre and p.niveau is not None and p.niveau <= TITRE_MAX:
            yield j


def _fin_de_section(paroles: list[Parole], debut: int) -> int:
    """Indice (exclu) de la fin de la section ouverte par le titre `debut`."""
    niveau = paroles[debut].niveau
    for j in range(debut + 1, len(paroles)):
        p = paroles[j]
        if p.titre and p.niveau is not None and niveau is not None and p.niveau <= niveau:
            return j
    return len(paroles)


def _avant_resultat(parole: Parole) -> list[Parole]:
    """Ce que la parole dit avant d'annoncer un résultat, par exemple la mise aux voix."""
    texte = parole.texte[: _ANNONCE.search(parole.texte).start()].strip()
    return [replace(parole, texte=texte)] if texte else []


def _debut_de_section(paroles: list[Parole], i: int) -> int:
    """Titre qui ouvre l'article ou le texte débattu, hors titres incidents et reprises « (suite) »."""
    titres = [j for j in _titres(paroles, i) if not _INCIDENT.search(paroles[j].texte)]
    if not titres:
        return 0
    debut = titres[0]
    base = _SUITE.sub("", paroles[debut].texte)
    for j in titres[1:]:
        if _SUITE.sub("", paroles[j].texte) != base:
            break  # un autre article ou un autre texte
        debut = j
    return debut


def _debut_avec_parent(paroles: list[Parole], i: int, scrutin: Scrutin) -> int:
    """Début du débat ; pour un sous-amendement, la présentation de l'amendement qu'il modifie, si elle précède."""
    debut = _debut(paroles, i, numero_vote(scrutin))
    parent = _AMENDEMENT_PARENT.search(scrutin.titre)
    if parent is None:
        return debut
    for j in range(_debut_de_section(paroles, i), debut):
        texte = paroles[j].texte
        if not paroles[j].titre and cite(texte, parent.group(1)) and _PRESENTATION.search(texte) and not _VOTE.search(texte):
            return j
    return debut


def _debut(paroles: list[Parole], i: int, numero: str | None) -> int:
    debut = _debut_de_section(paroles, i)
    if numero is None:
        return debut
    citations = [
        j for j in range(debut, i) if not paroles[j].titre and cite(paroles[j].texte, numero)
    ]
    for j in citations:
        if _PRESENTATION.search(paroles[j].texte) and not _VOTE.search(paroles[j].texte):
            return j
    for j in citations:
        if not _VOTE.search(paroles[j].texte):
            return j
    # Présenté à une séance précédente : seules les paroles autour du vote sont fiables.
    return citations[0] if citations else max(debut, i - PAROLES_AVANT)


def _discussion_generale(paroles: list[Parole], debut: int) -> tuple[int, int] | None:
    """Section « Discussion générale » du texte qui contient le passage, sinon None."""
    for j in range(debut - 1, -1, -1):
        p = paroles[j]
        if p.titre and "discussion générale" in p.texte.lower():
            if any(
                q.titre and q.niveau is not None and p.niveau is not None and q.niveau < p.niveau
                for q in paroles[j + 1 : debut]
            ):
                return None  # un autre texte a commencé entre-temps
            return j, min(_fin_de_section(paroles, j), debut)
    return None


def _ligne(parole: Parole, acteurs: Acteurs) -> str:
    if parole.titre:
        return f"## {parole.texte}"
    if not parole.orateur:
        return parole.texte
    groupe = acteurs.groupes.get(acteurs.groupe_par_acteur.get(parole.acteur_ref or "", ""))
    nom = parole.orateur
    if groupe and groupe.sigle:  # le sigle de l'annuaire remplace celui du nom, souvent écrit autrement
        nom = f"{_GROUPE_DANS_LE_NOM.sub('', nom)} ({groupe.sigle})"
    return f"{nom} : {parole.texte}"


def _taille(lignes: list[str]) -> int:
    return sum(map(len, lignes)) + max(len(lignes) - 1, 0)


def _tete(lignes: list[str], budget: int) -> list[str]:
    retenues: list[str] = []
    for ligne in lignes:
        if _taille([*retenues, ligne]) > budget:
            break
        retenues.append(ligne)
    if not retenues and lignes:
        retenues = [lignes[0][: budget - 1] + "…"]
    return retenues


def _queue(lignes: list[str], budget: int) -> list[str]:
    retenues: list[str] = []
    for ligne in reversed(lignes):
        if _taille([ligne, *retenues]) > budget:
            break
        retenues.insert(0, ligne)
    if not retenues and lignes:
        retenues = ["…" + lignes[-1][-(budget - 1) :]]
    return retenues


def _limiter(lignes: list[str]) -> str:
    if _taille(lignes) <= LIMITE:
        return "\n".join(lignes)
    tiers = LIMITE // 3
    tete = _tete(lignes, tiers)
    queue = _queue(lignes, LIMITE - tiers - len(SEPARATEUR))
    return "\n".join(tete) + SEPARATEUR + "\n".join(queue)


def extraire_passage(
    s: Scrutin, paroles: list[Parole], scrutins_seance: list[Scrutin], acteurs: Acteurs
) -> Passage:
    """Débat qui précède le vote `s`, sans son résultat, ou `Passage("", False)` si on ne peut pas l'affirmer."""
    i = _trouver_resultat(s, paroles, scrutins_seance)
    if i is None:
        return Passage("", False)
    if s.type_code == "MOC":
        # Plusieurs motions partagent un débat, puis sont votées à la suite : le passage s'arrête à la
        # première annonce, car la suite ne contient que des résultats et des réactions.
        debut = _dernier_titre_censure(paroles, i)
        debut = i if debut is None else debut
        fin = next(j for j in range(debut, i + 1) if _ANNONCE.search(paroles[j].texte))
        retenues = paroles[debut:fin] + _avant_resultat(paroles[fin])
        lignes = [_ligne(p, acteurs) for p in retenues]
    else:
        debut = _debut_avec_parent(paroles, i, s)
        # Un autre amendement peut avoir eu exactement les mêmes nombres : ils sont retirés aussi.
        annonces = {*_resultats(s, paroles), i}
        retenues = [
            p
            for j in range(debut, i + 1)
            for p in (_avant_resultat(paroles[j]) if j in annonces else [paroles[j]])
        ]
        lignes = [_ligne(p, acteurs) for p in retenues]
        if _taille(lignes) < SEUIL_COMPLEMENT:
            section = _discussion_generale(paroles, debut)
            if section:
                general = [_ligne(p, acteurs) for p in paroles[section[0] : section[1]]]
                lignes = _tete(general, LIMITE_DISCUSSION) + lignes
    if not lignes:
        journal.warning("Scrutin %s : rien ne précède son résultat, passage non retenu.", s.uid)
        return Passage("", False)
    return Passage(_limiter(lignes), True)


def bornes(s: Scrutin, paroles: list[Parole], scrutins_seance: list[Scrutin]) -> tuple[int, int] | None:
    """Indices du débat propre au vote `s`, de sa présentation à l'annonce de son résultat (fin exclue)."""
    i = _trouver_resultat(s, paroles, scrutins_seance)
    if i is None:
        return None
    debut = _dernier_titre_censure(paroles, i) if s.type_code == "MOC" else _debut_avec_parent(paroles, i, s)
    fin = i + 1
    if fin < len(paroles) and not paroles[fin].titre and not paroles[fin].orateur:
        fin += 1  # « (L'amendement n'est pas adopté.) »
    return (i if debut is None else debut), fin


def _dernier_titre_censure(paroles: list[Parole], avant: int) -> int | None:
    for j in range(avant - 1, -1, -1):
        p = paroles[j]
        if p.titre and "censure" in p.texte.lower() and p.niveau is not None and p.niveau <= TITRE_MAX:
            return j
    return None
