"""Dossiers législatifs : parcours de chaque texte, et votes qui ont fixé son sort pour de bon."""
from __future__ import annotations

import json
import re
import zipfile
from collections.abc import Callable
from dataclasses import dataclass, replace
from datetime import date
from pathlib import Path

from .modeles import Scrutin
from .sources import _liste

DEFINITIF, ETAPE, ATTENTE = "définitif", "étape", "attente"

_TEXTE_ENTIER = re.compile(r"\s*(?:l['’]ensemble\b|l['’]article unique\b|la proposition de résolution\b)", re.IGNORECASE)
_TEXTE_DE_LOI = re.compile(r"(?:projet|proposition)s? de (?:loi|résolution)", re.IGNORECASE)
_CMP = re.compile(r"commission mixte paritaire", re.IGNORECASE)
_PETITE_LOI = re.compile(r"/petite-loi[\w-]*/\d{4}-\d{4}/\d+\.html")


@dataclass(frozen=True)
class Acte:
    code: str  # « AN1-DEBATS-DEC », « CMP-DEC »…
    jour: date | None
    conclusion: str = ""
    texte: str | None = None  # texte déposé, ou rapport
    adopte: str | None = None  # texte adopté à cette étape
    seance: str | None = None
    votes: tuple[str, ...] = ()


@dataclass(frozen=True)
class DossierLegislatif:
    ref: str
    titre: str
    procedure: str
    senat: str | None  # adresse de la page du dossier sur le site du Sénat
    actes: tuple[Acte, ...]  # dans l'ordre du parcours


def _parcourir(noeud):
    for acte in _liste(noeud):
        yield acte
        yield from _parcourir((acte.get("actesLegislatifs") or {}).get("acteLegislatif"))


def _texte_adopte(acte: dict) -> str | None:
    if isinstance(acte.get("texteAdopte"), str):
        return acte["texteAdopte"]
    for t in _liste((acte.get("textesAssocies") or {}).get("texteAssocie")):
        if t.get("typeTexte") == "BTA":
            return t["refTexteAssocie"]
    return None


def _acte(brut: dict) -> Acte:
    jour, conclusion = brut.get("dateActe"), brut.get("statutConclusion")
    texte = brut.get("texteAssocie")
    return Acte(
        code=brut.get("codeActe") or "",
        jour=date.fromisoformat(jour[:10]) if jour else None,
        conclusion=(conclusion or {}).get("libelle") or "",
        texte=texte if isinstance(texte, str) else None,
        adopte=_texte_adopte(brut),
        seance=brut.get("reunionRef"),
        votes=tuple(_liste((brut.get("voteRefs") or {}).get("voteRef"))),
    )


def lire_dossiers(zip_: Path, refs: set[str]) -> dict[str, DossierLegislatif]:
    """Les seuls dossiers demandés."""
    resultat = {}
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            ref = Path(nom).stem
            if ref not in refs or not nom.endswith(".json"):
                continue
            brut = json.loads(z.read(nom)).get("dossierParlementaire")
            if brut is None:
                continue
            titre = brut["titreDossier"]
            resultat[ref] = DossierLegislatif(
                ref=ref,
                titre=titre["titre"],
                procedure=(brut.get("procedureParlementaire") or {}).get("libelle") or "",
                senat=(titre.get("senatChemin") or "").replace("http://", "https://") or None,
                actes=tuple(_acte(a) for a in _parcourir((brut.get("actesLegislatifs") or {}).get("acteLegislatif"))),
            )
    return resultat


def porte_sur_tout_le_texte(s: Scrutin) -> bool:
    """Vote nominatif sur une loi ou une résolution entière, ou sur son article unique."""
    return s.type_code != "MOC" and bool(_TEXTE_ENTIER.match(s.titre)) and bool(_TEXTE_DE_LOI.search(s.titre))


def _decision(s: Scrutin, d: DossierLegislatif) -> Acte | None:
    """Décision de l'Assemblée prise par ce vote."""
    decisions = [a for a in d.actes if a.code.startswith(("AN", "CMP-DEBATS-AN")) and a.code.endswith("-DEC")]
    par_vote = [a for a in decisions if s.uid in a.votes]
    return next(iter(par_vote or [a for a in decisions if a.jour == s.date]), None)


def _accepte(conclusion: str) -> bool:
    return conclusion.lower().startswith("adopt")


def sort_du_texte(s: Scrutin, d: DossierLegislatif, senat_a_adopte: Callable[[DossierLegislatif], bool]) -> str:
    """Ce vote a-t-il fixé pour de bon le sort du texte ?

    « définitif » : le texte est accepté ou refusé, et ne change plus. « étape » : il continue son parcours.
    « attente » : les données publiées ne permettent pas encore de le dire.
    """
    if "résolution" in s.titre.lower():
        return DEFINITIF  # une seule assemblée la vote, une seule fois
    if any(a.code.startswith("PROM") for a in d.actes) and _dernier_vote(s, d):
        return DEFINITIF
    decision, adopte = _decision(s, d), s.sort.startswith("adopt")
    code = decision.code if decision else ""
    if code.startswith("ANLDEF") or "lecture définitive" in s.titre.lower():
        return DEFINITIF
    if code.startswith("CMP") or _CMP.search(s.titre):
        if not adopte:
            return ETAPE
        votes = [a for a in d.actes if a.code == "CMP-DEBATS-SN-DEC"]
        if votes:
            return DEFINITIF if _accepte(votes[-1].conclusion) else ETAPE
        return DEFINITIF if senat_a_adopte(d) else ATTENTE
    if decision is None or not decision.conclusion:
        return ATTENTE
    if not adopte:
        # Refusée par la première assemblée saisie, une proposition s'arrête là ; un projet du Gouvernement continue.
        premiere = next((a.code[:2] for a in d.actes if a.code.endswith("-DEC")), "")
        arretee = code.startswith("AN1") and premiere == "AN" and "proposition de loi" in s.titre.lower()
        return DEFINITIF if arretee else ETAPE
    if "sans modification" in decision.conclusion:
        return DEFINITIF
    suite = [a for a in d.actes[d.actes.index(decision) + 1 :] if a.code.endswith("-DEC")]
    if suite and suite[0].code.startswith("SN") and "sans modification" in suite[0].conclusion:
        return DEFINITIF  # le Sénat a ensuite voté exactement ce texte
    return ETAPE


def _dernier_vote(s: Scrutin, d: DossierLegislatif) -> bool:
    jours = [a.jour for a in d.actes if a.jour and a.code.startswith(("AN", "CMP-DEBATS-AN")) and a.code.endswith("-DEC")]
    return s.sort.startswith("adopt") and bool(jours) and s.date >= max(jours)


def adresse_petite_loi(page: str) -> str | None:
    """Dernier texte voté par le Sénat après l'accord en commission mixte paritaire, d'après la page du dossier."""
    i = page.lower().rfind("commission mixte paritaire (accord)")
    liens = _PETITE_LOI.findall(page[i:]) if i >= 0 else []
    return f"https://www.senat.fr{liens[-1]}" if liens else None


def jusqu_au_vote(s: Scrutin, d: DossierLegislatif) -> DossierLegislatif:
    """Le dossier sans ce qui a suivi le vote."""
    return replace(d, actes=tuple(a for a in d.actes if a.jour is None or a.jour <= s.date))
