"""Débats d'un texte, en commission et en séance, découpés en titres, interventions et notes."""
from __future__ import annotations

import re
from dataclasses import dataclass, replace
from datetime import date

from .modeles import Acteurs, Depute, Groupe, Parole, Scrutin
from .noms import mots_utiles, normaliser
from .pages import Paragraphe

COMMISSION, SEANCE, VOTE_FINAL = "commission", "séance", "vote final"

MOIS = ("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
_DATE = re.compile(rf"(\d{{1,2}})(?:er)? ({'|'.join(MOIS)}) (\d{{4}})")
_REUNION = re.compile(r"^(?:Lors de|Au cours de|Dans sa|Réunie|Le (?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)|La commission .{0,60}(?:s.est réunie|réunie)).*commission", re.IGNORECASE)
_ORATEUR = re.compile(r"^(?:M\.|Mme|MM\.|Mmes) ?\S.{1,160}$")
_FIN_COMMISSION = re.compile(r"^(?:annexe|liste des (?:personnes|contributions)|personnes (?:entendues|auditionnées)|tableau comparatif|texte de la commission)", re.IGNORECASE)
_TITRE = re.compile(r"^(?:Articles? (?:\d|1er|unique|premier)|Après l.article|Avant l.article|Titre)\b.{0,250}$")
_TITRE_NUMEROTE = re.compile(r"^\d{1,2}\. (?:Audition|Table ronde|Réunion|Discussion|Examen)\b.{0,300}$")
_AMENDEMENT = re.compile(r"^(?:Sous-a|A)mendements? .{0,600}$")
_VIDEO = re.compile(r"assnat\.fr|^–+ \d+ –+$|^[—–\-\s\uf000-\uf0ff]+$", re.IGNORECASE)
_SIGLE = re.compile(r"\(([^()]{1,20})\)")
_FONCTION = re.compile(r"^(?:le|la|l['’])\s*(?:président|rapporteur|ministre|secrétaire|garde)", re.IGNORECASE)
_ANNONCE = re.compile(r"Voici le résultat(?= du scrutin| *:)|Nombre de votants|Majorité requise pour l.adoption|Pour l.adoption\D{0,5}\d")
_MILLIERS = re.compile(r"(?<=\d) (?=\d{3}(?!\d))")
_NUMEROS = re.compile(r"\bn[o°º]s?((?:\s*(?:\d+|,|\bet\b|\bà\b|rectifiée?s?|\(rect\.\)|bis|ter))+)")
_HORS_DEBAT = re.compile(r"questions? au gouvernement|ordre du jour|souhaits de bienvenue|hommage|rappels? au règlement|motions? de censure", re.IGNORECASE)


@dataclass(frozen=True)
class Transcription:
    genre: str  # commission, séance ou vote final
    titre: str
    jour: date
    cle: str  # distingue les réunions d'un même jour
    paroles: tuple[Parole, ...]


# --- Commission -------------------------------------------------------------


def _jour(texte: str) -> date | None:
    m = _DATE.search(texte)
    return date(int(m[3]), MOIS.index(m[2]) + 1, int(m[1])) if m else None


def _annee(jour: date, annee: int) -> date:
    return jour.replace(year=annee, day=min(jour.day, 28)) if (jour.month, jour.day) == (2, 29) else jour.replace(year=annee)


def _nom_orateur(p: Paragraphe) -> str | None:
    """Nom en gras, suivi d'un point, au début d'une intervention."""
    debut = p.debut_gras.rstrip(" .")
    if not debut or p.gras or p.italique or not _ORATEUR.match(debut):
        return None
    reste = p.texte[len(debut) :].lstrip()
    return debut if reste.startswith((".", "(")) or p.debut_gras.endswith(".") else None


class Annuaire:
    """Retrouve un député d'après son nom écrit dans un compte rendu de commission."""

    def __init__(self, deputes: dict[str, Depute], groupes: dict[str, Groupe]) -> None:
        self._par_nom = {normaliser(d.nom): ref for ref, d in deputes.items()}
        self._sigles = {normaliser(g.sigle): ref for ref, g in groupes.items() if g.sigle}

    def acteur(self, orateur: str) -> str | None:
        nom = re.sub(r"^(?:M\.|Mme) ?(?:l[ea] président[e]? )?", "", orateur).split(",")[0].split("(")[0]
        return self._par_nom.get(normaliser(nom))

    def groupe(self, orateur: str) -> str | None:
        m = _SIGLE.search(orateur)
        return self._sigles.get(normaliser(m[1])) if m else None


def reunions(rapport: list[Paragraphe], annuaire: Annuaire, defaut: date, depot: date | None = None) -> list[Transcription]:
    """Compte rendu des réunions de commission reproduit dans un rapport, une transcription par réunion.

    `defaut` est la date du rapport, `depot` celle du texte : une réunion hors de ces dates a une année mal écrite.
    """
    prises = [i for i, p in enumerate(rapport) if _nom_orateur(p)]
    if len(prises) < 2:
        return []
    ouvertures = [i for i, p in enumerate(rapport[: prises[0]]) if _REUNION.match(p.texte) and _jour(p.texte)]
    debut = ouvertures[-1] if ouvertures else prises[0]
    fin = next((i for i in range(prises[-1] + 1, len(rapport)) if _FIN_COMMISSION.match(rapport[i].texte)), len(rapport))
    resultat: list[Transcription] = []
    paroles: list[Parole] = []
    jour, orateur, acteur = defaut, "", None

    def finir() -> None:
        if any(p.orateur for p in paroles):
            resultat.append(Transcription(COMMISSION, "En commission", jour, f"C{len(resultat) + 1}", tuple(paroles)))
        paroles.clear()

    for p in rapport[debut:fin]:
        if _VIDEO.search(p.texte) or re.search(r"footnote|header|footer|toc", p.classe, re.IGNORECASE):
            continue
        if _REUNION.match(p.texte) and (nouveau := _jour(p.texte)):
            finir()
            if depot and not depot <= nouveau <= defaut:
                nouveau = next((j for a in (defaut.year, depot.year) if depot <= (j := _annee(nouveau, a)) <= defaut), defaut)
            jour, orateur, acteur = nouveau, "", None
            paroles.append(Parole(None, "", p.texte, False, None))
            continue
        nom = _nom_orateur(p)
        if nom:
            orateur, acteur = nom, annuaire.acteur(nom)
            texte = p.texte[len(nom) :].lstrip(" .")
            if (m := re.match(r"\([^()]{1,20}\)\.? ?", texte)) and "(" not in nom:
                orateur, texte = f"{nom} {m[0].strip(' .')}", texte[m.end() :]
            paroles.append(Parole(acteur, orateur, texte, False, None))
        elif p.gras or _TITRE_NUMEROTE.match(p.texte) or _TITRE.match(p.texte) and (p.debut_gras or p.italique):
            orateur = ""
            paroles.append(Parole(None, "", p.texte, True, 2))
        elif _AMENDEMENT.match(p.texte) and p.italique and not re.search(r"\b(?:est|sont|rejet|adopt|tomb)", p.texte):
            orateur = ""
            paroles.append(Parole(None, "", p.texte, True, 3))
        elif p.italique:
            paroles.append(Parole(None, "", p.texte, False, None))
        else:
            paroles.append(Parole(acteur if orateur else None, orateur, p.texte, False, None))
    finir()
    return resultat


# --- Séance -----------------------------------------------------------------


def _sections(paroles: list[Parole]) -> list[tuple[int, int]]:
    titres = [i for i, p in enumerate(paroles) if p.titre and p.niveau == 1]
    return list(zip(titres, [*titres[1:], len(paroles)]))


def _cite(texte: str, numeros: set[str]) -> bool:
    return any(numeros & set(re.findall(r"\d+", m[1])) for m in _NUMEROS.finditer(texte))


def debats_du_texte(paroles: list[Parole], numeros: set[str], titres: list[str]) -> list[Parole]:
    """Parties de la séance consacrées au texte.

    Leur ouverture cite le numéro du texte ; à défaut, le titre qui lui ressemble le plus est retenu.
    """
    sections = [(a, b) for a, b in _sections(paroles) if not _HORS_DEBAT.search(paroles[a].texte)]
    retenues = [
        (a, b) for a, b in sections
        if any(_cite(p.texte, numeros) for p in paroles[a : min(a + 8, b)] if not p.titre)
    ]
    voulus = set().union(*(mots_utiles(t) for t in titres))
    intitules = {re.sub(r"\s*\(suite\)$", "", paroles[a].texte) for a, _ in retenues}
    if not retenues:
        notes = {(a, b): len(mots_utiles(paroles[a].texte) & voulus) for a, b in sections}
        meilleure = max(notes.values(), default=0)
        retenues = [s for s, n in notes.items() if n == meilleure and n >= 2]
    else:  # une reprise « (suite) » ne redonne pas toujours le numéro
        retenues = [(a, b) for a, b in sections if (a, b) in retenues or re.sub(r"\s*\(suite\)$", "", paroles[a].texte) in intitules]
    return [p for a, b in retenues for p in paroles[a:b]]


def _place_du_resultat(s: Scrutin, paroles: list[Parole]) -> int | None:
    motif = re.compile(
        rf"Nombre de votants\D{{0,5}}{s.votants}\D.*?Pour l.adoption\D{{0,5}}{s.pour}\D.*?Contre\D{{0,5}}{s.contre}(\D|$)"
    )
    places = [i for i, p in enumerate(paroles) if "ombre de votants" in p.texte and motif.search(_MILLIERS.sub("", p.texte))]
    return places[-1] if places else None


def sans_resultat(s: Scrutin, paroles: tuple[Parole, ...]) -> list[Parole]:
    """Les débats jusqu'au vote final, sans rien de ce qui suit son annonce."""
    i = _place_du_resultat(s, list(paroles))
    if i is None:
        i = next((j for j in range(len(paroles) - 1, -1, -1) if _ANNONCE.search(paroles[j].texte)), None)
    if i is None:
        raise ValueError(f"résultat du scrutin {s.uid} introuvable dans le compte rendu de la séance")
    return [*paroles[:i], *_avant_annonce(paroles[i])]


def _avant_annonce(p: Parole) -> list[Parole]:
    texte = p.texte[: _ANNONCE.search(p.texte).start()].strip()
    return [replace(p, texte=texte)] if texte else []


# --- Pour l'IA --------------------------------------------------------------


def _ligne(p: Parole, acteurs: Acteurs) -> str:
    if p.titre:
        return f"## {p.texte}"
    if not p.orateur:
        return p.texte
    groupe = acteurs.groupes.get(acteurs.groupe_par_acteur.get(p.acteur_ref or "", ""))
    nom = p.orateur
    if groupe and groupe.sigle:  # le sigle de l'annuaire remplace celui du nom, souvent écrit autrement
        nom = f"{re.sub(r'\s*\([^)]*\)\s*$', '', nom)} ({groupe.sigle})"
    return f"{nom} : {p.texte}"


def en_lignes(paroles: list[Parole], acteurs: Acteurs) -> str:
    """Une ligne par intervention ; le nom n'est donné qu'au début de chacune."""
    lignes, dernier = [], None
    for p in paroles:
        if not p.texte:
            continue
        qui = (p.orateur, p.acteur_ref) if p.orateur else None
        lignes.append(p.texte if qui and qui == dernier else _ligne(p, acteurs))
        dernier = qui
    return "\n".join(lignes)


def _abreger(partie: str, limite: int) -> str:
    """Début d'un passage trop long, coupé à la fin d'une ligne."""
    if len(partie) <= limite:
        return partie
    return partie[: partie.rfind("\n", 0, limite) if "\n" in partie[:limite] else limite] + "\n[…]"


def alleger(texte: str, limite: int) -> str:
    """Garde le début et la fin d'un débat trop long, puis ses passages les plus débattus, dans l'ordre."""
    if len(texte) <= limite:
        return texte
    reserve = limite // 4
    parties = [_abreger(p, reserve) for p in re.split(r"\n(?=## )", texte)]
    gardees: set[int] = set()
    taille = 0
    for ordre in (range(len(parties)), range(len(parties) - 1, -1, -1)):
        prise = 0
        for i in ordre:
            if i in gardees or prise + len(parties[i]) > reserve + 4:
                break
            gardees.add(i)
            prise += len(parties[i])
        taille += prise
    for i in sorted(range(len(parties)), key=lambda i: -len(parties[i])):
        if i not in gardees and taille + len(parties[i]) <= limite:
            gardees.add(i)
            taille += len(parties[i])
    lignes, precedente = [], -1
    for i in sorted(gardees):
        if i != precedente + 1:
            lignes.append("[…]")
        lignes.append(parties[i])
        precedente = i
    return "\n".join(lignes + ([] if precedente == len(parties) - 1 else ["[…]"]))
