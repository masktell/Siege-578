"""Adresse de la vidéo de chaque séance, donnée par la page de son compte rendu."""
from __future__ import annotations

import logging
import re
from collections.abc import Callable

URL_COMPTE_RENDU = "https://www.assemblee-nationale.fr/dyn/17/comptes-rendus/seance/{}"
_VIDEO = re.compile(r"https://videos-diffusion\.assemblee-nationale\.fr/[\w./-]+\.m3u8")

journal = logging.getLogger(__name__)


def adresses_videos(comptes_rendus: dict[str, str], lire: Callable[[str], str]) -> dict[str, str]:
    """Séance -> adresse, pour les vidéos encore en ligne : l'Assemblée les retire au bout d'un an environ.

    Une vidéo manque sans gêner le reste : le débat est publié sans elle.
    """
    resultat = {}
    for seance, uid in comptes_rendus.items():
        try:
            m = _VIDEO.search(lire(URL_COMPTE_RENDU.format(uid)))
            if m and lire(m[0]).startswith("#EXTM3U"):
                resultat[seance] = m[0]
            else:
                journal.info("Séance %s : pas de vidéo en ligne.", seance)
        except Exception as e:
            journal.warning("Séance %s : vidéo impossible à vérifier (%s).", seance, type(e).__name__)
    return resultat
