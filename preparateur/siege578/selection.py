"""Tirage reproductible des scrutins à traiter."""
from __future__ import annotations

import random
import re
from collections import defaultdict
from datetime import date, timedelta
from typing import Protocol

from siege578.modeles import Scrutin

FENETRE_TEST_JOURS = 30

# Au début du titre et hors parenthèses : le nom de la loi débattue ne compte pas.
_PROCEDURE = re.compile(
    r"la\s+(?:demande|proposition)\b(?!\s+de\s+(?:loi|résolution)\b)[^()]*?"
    r"\b(?:suspension\s+de\s+(?:la\s+)?séance|prolong(?:er|ation\s+de)\s+la\s+séance)\b",
    re.IGNORECASE,
)


class StrategieSelection(Protocol):
    def choisir(self, cle: str, scrutins: list[Scrutin], nombre: int) -> list[Scrutin]: ...


class SelectionAleatoire:
    """Tirage dont le résultat ne dépend que de la clé et des uid."""

    def choisir(self, cle: str, scrutins: list[Scrutin], nombre: int) -> list[Scrutin]:
        tries = sorted(scrutins, key=lambda s: s.uid)
        return random.Random(cle).sample(tries, min(nombre, len(tries)))


def cle_semaine(d: date) -> str:
    annee, semaine, _ = d.isocalendar()
    return f"{annee}-S{semaine:02d}"


def _sans_procedure(scrutins) -> list[Scrutin]:
    """Écarte les suspensions et prolongations de séance, qui ne disent rien du fond d'un texte."""
    return [s for s in scrutins if not _PROCEDURE.match(s.titre)]


def _regrouper(scrutins, cle, deja: set[str]) -> dict[str, list[Scrutin]]:
    groupes: dict[str, list[Scrutin]] = defaultdict(list)
    for s in scrutins:
        k = cle(s.date)
        if k not in deja:
            groupes[k].append(s)
    return dict(groupes)


def periodes_test(scrutins, fin: date, deja: set[str]) -> dict[str, list[Scrutin]]:
    debut = fin - timedelta(days=FENETRE_TEST_JOURS)
    dans_fenetre = [s for s in _sans_procedure(scrutins) if debut <= s.date <= fin]
    return _regrouper(dans_fenetre, cle_semaine, deja)


def periodes_normales(scrutins, debut: date, fin: date, deja: set[str]) -> dict[str, list[Scrutin]]:
    dans_periode = [s for s in _sans_procedure(scrutins) if debut <= s.date <= fin]
    return _regrouper(dans_periode, lambda d: d.isoformat(), deja)
