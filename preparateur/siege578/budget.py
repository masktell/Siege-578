"""Coût des lots Claude, plafonds du mois et du jour."""
from __future__ import annotations

from datetime import datetime

PLAFOND = 7.00  # dollars par mois civil
PLAFOND_JOUR = 1.00  # dollars par jour, heure UTC comme les mois
TARIF_ENTREE = 1  # dollars par million de tokens, Claude Sonnet 5.6, API Batch
TARIF_SORTIE = 5


def cout(tokens_entree: int, tokens_sortie: int) -> float:
    """Coût en dollars au tarif Batch."""
    return (tokens_entree * TARIF_ENTREE + tokens_sortie * TARIF_SORTIE) / 1_000_000


def mois(instant: datetime) -> str:
    """Clé du mois civil dans `Etat.depenses`."""
    return f"{instant:%Y-%m}"


def jour(instant: datetime) -> str:
    """Clé du jour dans `Etat.depenses_jour`."""
    return f"{instant:%Y-%m-%d}"


def compter(etat, instant: datetime, montant: float) -> None:
    """Ajoute une dépense au mois et au jour. Seul le jour en cours est gardé."""
    etat.depenses[mois(instant)] = etat.depenses.get(mois(instant), 0.0) + montant
    etat.depenses_jour = {jour(instant): etat.depenses_jour.get(jour(instant), 0.0) + montant}
