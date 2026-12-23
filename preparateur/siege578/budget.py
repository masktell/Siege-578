"""Coût des lots Claude et plafond mensuel."""
from __future__ import annotations

from datetime import datetime

PLAFOND = 5.00  # dollars par mois civil
TARIF_ENTREE = 2  # dollars par million de tokens, API Batch
TARIF_SORTIE = 10


def cout(tokens_entree: int, tokens_sortie: int) -> float:
    """Coût en dollars au tarif Batch."""
    return (tokens_entree * TARIF_ENTREE + tokens_sortie * TARIF_SORTIE) / 1_000_000


def mois(instant: datetime) -> str:
    """Clé du mois civil dans `Etat.depenses`."""
    return f"{instant:%Y-%m}"
