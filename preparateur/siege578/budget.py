"""Coût des lots Claude et plafond mensuel."""
from __future__ import annotations

from datetime import datetime

PLAFOND = 5.00  # dollars par mois civil
PLAFONDS_DU_MOIS = {"2026-12": 7.00}  # mois où le plafond est différent
TARIF_ENTREE = 1  # dollars par million de tokens, Claude Sonnet 5.6, API Batch
TARIF_SORTIE = 5
TARIF_TRI_ENTREE = 0.10  # Claude Haiku 5.5, API directe, jusqu'à 100 000 tokens en entrée
TARIF_TRI_SORTIE = 0.50


def cout(tokens_entree: int, tokens_sortie: int) -> float:
    """Coût en dollars au tarif Batch."""
    return (tokens_entree * TARIF_ENTREE + tokens_sortie * TARIF_SORTIE) / 1_000_000


def cout_tri(tokens_entree: int, tokens_sortie: int) -> float:
    """Coût en dollars du tri d'une journée ; au-delà de 100 000 tokens en entrée, le tarif est cinq fois plus élevé."""
    facteur = 5 if tokens_entree > 100_000 else 1
    return facteur * (tokens_entree * TARIF_TRI_ENTREE + tokens_sortie * TARIF_TRI_SORTIE) / 1_000_000


def plafond(cle: str) -> float:
    """Plafond d'un mois, en dollars."""
    return PLAFONDS_DU_MOIS.get(cle, PLAFOND)


def mois(instant: datetime) -> str:
    """Clé du mois civil dans `Etat.depenses`."""
    return f"{instant:%Y-%m}"
