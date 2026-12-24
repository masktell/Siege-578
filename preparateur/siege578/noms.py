"""Comparaison de noms et de titres écrits différemment."""
from __future__ import annotations

import re
import unicodedata


def normaliser(texte: str) -> str:
    """Minuscules sans accents ni ponctuation, « & » devenant « et »."""
    sans_accents = "".join(c for c in unicodedata.normalize("NFD", texte.casefold()) if not unicodedata.combining(c))
    return " ".join(re.findall(r"\w+", sans_accents.replace("&", " et ")))


def mots_utiles(texte: str) -> set[str]:
    """Débuts des mots longs, pour rapprocher « renforcer » et « renforcement »."""
    return {mot[:5] for mot in normaliser(texte).split() if len(mot) >= 5 or mot.isdigit()} - {"propo", "proje"}
