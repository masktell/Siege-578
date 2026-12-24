"""Amendements d'un dossier, lus à distance dans une archive trop grosse pour être téléchargée."""
from __future__ import annotations

import html
import http.client
import io
import json
import re
import urllib.request
import zipfile
from dataclasses import dataclass

from .modeles import Acteurs
from .pages import AGENT
from .sources import URL_BASE, ErreurSource

URL = URL_BASE + "loi/amendements_div_legis/Amendements.json.zip"
TAMPON = 4 << 20  # octets demandés à la fois
CONTIGU = 64 << 20
ESSAIS = 4


@dataclass(frozen=True)
class Amendement:
    texte_ref: str  # texte auquel il s'applique
    numero: str
    auteur: str
    sigle: str
    endroit: str
    sort: str
    contenu: str
    motif: str


class _Distant(io.RawIOBase):
    """Fichier d'un site web, lu par morceaux."""

    def __init__(self, url: str) -> None:
        self._url, self._place = url, 0
        self._bloc = (0, memoryview(b""))
        with self._ouvrir(method="HEAD") as r:
            self._taille = int(r.headers["Content-Length"])

    def _ouvrir(self, method: str = "GET", **entetes):
        requete = urllib.request.Request(self._url, headers={"User-Agent": AGENT, **entetes}, method=method)
        return urllib.request.urlopen(requete, timeout=120)

    def seekable(self) -> bool:
        return True

    def readable(self) -> bool:
        return True

    def tell(self) -> int:
        return self._place

    def seek(self, decalage: int, origine: int = 0) -> int:
        self._place = decalage + (0, self._place, self._taille)[origine]
        return self._place

    def readinto(self, tampon) -> int:
        debut, bloc = self._bloc
        if not debut <= self._place < debut + len(bloc):
            if self._place >= self._taille:
                return 0
            self.charger(self._place, self._place + max(TAMPON, len(tampon)))
            debut, bloc = self._bloc
        morceau = bloc[self._place - debut :][: len(tampon)]
        tampon[: len(morceau)] = morceau
        self._place += len(morceau)
        return len(morceau)

    def charger(self, debut: int, fin: int) -> None:
        """Garde en mémoire cette partie du fichier (fin exclue)."""
        fin = min(fin, self._taille)
        for essai in range(ESSAIS):
            try:
                with self._ouvrir(Range=f"bytes={debut}-{fin - 1}") as r:
                    recu = r.read()
                if len(recu) == fin - debut:
                    self._bloc = (debut, memoryview(recu))
                    return
            except (OSError, http.client.HTTPException):
                if essai == ESSAIS - 1:
                    raise
        raise ErreurSource("archive des amendements : transfert coupé")


def _net(valeur) -> str:
    if not isinstance(valeur, str):
        return ""
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", html.unescape(valeur))).strip()


def _lire(brut: dict, acteurs: Acteurs) -> Amendement:
    a = brut["amendement"]
    contenu, cycle = (a.get("corps") or {}).get("contenuAuteur") or {}, a["cycleDeVie"]
    auteur = a["signataires"]["auteur"]
    sort = cycle.get("sort") if isinstance(cycle.get("sort"), str) else cycle["etatDesTraitements"]["etat"]["libelle"]
    ref = auteur.get("groupePolitiqueRef")
    groupe = acteurs.groupes.get(ref) if isinstance(ref, str) else None
    nom = _net(a["signataires"].get("libelle")).split(",")[0]
    if auteur.get("typeAuteur") == "Rapporteur":
        nom += ", rapporteur"
    return Amendement(
        texte_ref=a["texteLegislatifRef"],
        numero=a["identification"]["numeroLong"],
        auteur=nom or "Le Gouvernement",
        sigle=groupe.sigle if groupe else "",
        endroit=((a.get("pointeurFragmentTexte") or {}).get("division") or {}).get("articleDesignationCourte") or "",
        sort=sort or "",
        contenu=_net(contenu.get("dispositif")),
        motif=_net(contenu.get("exposeSommaire")),
    )


def lire_amendements(dossiers: set[str], acteurs: Acteurs, url: str = URL) -> dict[str, list[Amendement]]:
    """Amendements de chaque dossier demandé, dans l'ordre de l'archive."""
    resultat: dict[str, list[Amendement]] = {ref: [] for ref in dossiers}
    if not dossiers:
        return resultat
    distant = _Distant(url)
    with zipfile.ZipFile(io.BufferedReader(distant)) as z:
        voulus: dict[str, list[zipfile.ZipInfo]] = {}
        for i in z.infolist():
            ref = next((m for m in i.filename.split("/") if m in dossiers), None)
            if ref and i.filename.endswith(".json"):
                voulus.setdefault(ref, []).append(i)
        for ref, entrees in voulus.items():
            # Les amendements d'un dossier se suivent dans l'archive : un seul transfert suffit.
            debut, dernier = min(i.header_offset for i in entrees), max(entrees, key=lambda i: i.header_offset)
            fin = dernier.header_offset + dernier.compress_size + 4096
            if fin - debut <= CONTIGU:
                distant.charger(debut, fin)
            resultat[ref] = [_lire(json.loads(z.read(i)), acteurs) for i in entrees]
    return resultat
