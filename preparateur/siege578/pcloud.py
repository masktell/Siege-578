"""Dépôt de fichiers dans un dossier pCloud, par son lien de dépôt et sans compte.

Le code du lien donne le droit d'écrire dans le dossier et figure dans l'URL des appels. Les erreurs de
`urllib` peuvent le contenir : elles ne sont ni citées, ni enchaînées, ni journalisées.
"""
from __future__ import annotations

import http.client
import json
import logging
import re
import time
import urllib.error
import urllib.request
import uuid
from typing import Protocol
from urllib.parse import parse_qs, urlencode, urlsplit

HOTE_US = "api.pcloud.com"
HOTE_EUROPE = "eapi.pcloud.com"
EXPEDITEUR = "Preparateur"  # nom demandé par la page de dépôt de pCloud, absent de sa documentation
ESSAIS = 3
DELAI = 60  # secondes

_INCONNU = {2012, 7001}
_PASSAGERS = {2041, 5000, 5001}
_REFUS = {
    7002: "le lien de dépôt a été supprimé",
    7004: "le lien de dépôt a expiré",
    7007: "la limite d'espace du lien de dépôt est atteinte",
    7008: "le lien de dépôt a atteint son nombre de fichiers maximal",
}
_NOM_SUR = re.compile(r"[A-Za-z0-9_-][A-Za-z0-9._-]*")

journal = logging.getLogger(__name__)


class ErreurDepot(Exception):
    """Un fichier n'a pas pu être déposé. Le message ne contient jamais le lien."""


class Depot(Protocol):
    def deposer(self, nom: str, contenu: bytes) -> None: ...


class _Panne(Exception):
    """Échec passager, à retenter."""


def _lire_lien(lien: str) -> tuple[str, str] | None:
    """(hôte, code) d'un lien de dépôt, ou None s'il est illisible."""
    try:
        parties = urlsplit(lien.strip())
        domaine = parties.hostname or ""
    except ValueError:
        return None
    # Le fragment a deux formes : « #page=puplink&code=… » et « #/puplink?code=… ».
    fragment = parties.fragment.rpartition("?")[2]
    codes = parse_qs(parties.query).get("code") or parse_qs(fragment).get("code")
    if not codes:
        return None
    return (HOTE_EUROPE if re.match(r"e[.\d]", domaine) else HOTE_US), codes[0]


class DepotPcloud:
    def __init__(self, lien: str) -> None:
        lu = _lire_lien(lien)
        if lu is None:
            raise ErreurDepot("Le lien de dépôt pCloud est illisible : il doit contenir « code=… ».")
        self._hote, self._code = lu

    def deposer(self, nom: str, contenu: bytes) -> None:
        """Ajoute un fichier au dossier. pCloud n'écrase jamais un fichier du même nom."""
        if not _NOM_SUR.fullmatch(nom):
            raise ErreurDepot(f"Nom de fichier refusé : {nom!r}.")
        autre = HOTE_US if self._hote == HOTE_EUROPE else HOTE_EUROPE
        for hote in (self._hote, autre):
            code = self._envoyer_avec_reprise(hote, nom, contenu)
            if code == 0:
                self._hote = hote
                return
            if code not in _INCONNU:
                raise ErreurDepot(f"Dépôt de {nom} refusé : {_REFUS.get(code, f'pCloud a répondu le code {code}')}.")
        raise ErreurDepot(
            f"Dépôt de {nom} refusé : lien inconnu de pCloud. Vérifier que c'est bien le lien de dépôt, "
            "et non le lien de lecture."
        )

    def _envoyer_avec_reprise(self, hote: str, nom: str, contenu: bytes) -> int:
        for essai in range(ESSAIS):
            if essai:
                time.sleep(2**essai)
            try:
                return self._envoyer(hote, nom, contenu)
            except _Panne as e:
                raison = str(e)
            journal.warning("Dépôt de %s : %s (essai %d sur %d).", nom, raison, essai + 1, ESSAIS)
        raise ErreurDepot(f"Dépôt de {nom} impossible après {ESSAIS} essais sur pCloud : {raison}.")

    def _envoyer(self, hote: str, nom: str, contenu: bytes) -> int:
        """Code de résultat de pCloud. Les exceptions sont levées hors des `except`, donc sans contexte."""
        statut, corps = self._appeler(hote, nom, contenu)
        if isinstance(statut, str):
            raise _Panne(statut)
        if statut >= 500:
            raise _Panne(f"réponse HTTP {statut}")
        if statut != 200:
            raise ErreurDepot(f"Dépôt de {nom} refusé : pCloud a répondu HTTP {statut}.")
        code = _code_resultat(corps)
        if code is None:
            raise _Panne("réponse illisible")
        if code in _PASSAGERS:
            raise _Panne(f"code {code}")
        if code:
            explication = str(json.loads(corps).get("error", "")).replace(self._code, "***")
            journal.warning("pCloud répond le code %d : %s", code, explication[:200])
        return code

    def _appeler(self, hote: str, nom: str, contenu: bytes) -> tuple[int | str, bytes]:
        """(statut HTTP, corps), ou (nom de la panne, vide) si le réseau a lâché."""
        separation = uuid.uuid4().hex
        corps = (
            f'--{separation}\r\nContent-Disposition: form-data; name="file"; filename="{nom}"\r\n'
            "Content-Type: application/json\r\n\r\n"
        ).encode() + contenu + f"\r\n--{separation}--\r\n".encode()
        requete = urllib.request.Request(
            f"https://{hote}/uploadtolink?{urlencode({'code': self._code, 'names': EXPEDITEUR, 'nopartial': 1})}",
            data=corps,
            headers={
                "Content-Type": f"multipart/form-data; boundary={separation}",
                "User-Agent": "siege578-preparateur",
            },
            method="POST",
        )
        try:
            with urllib.request.urlopen(requete, timeout=DELAI) as reponse:
                return reponse.status, reponse.read()
        except urllib.error.HTTPError as e:
            e.close()
            return e.code, b""
        except (OSError, http.client.HTTPException) as e:
            return f"panne réseau ({type(e).__name__})", b""


def _code_resultat(corps: bytes) -> int | None:
    try:
        code = json.loads(corps)["result"]
    except (ValueError, KeyError, TypeError):
        return None
    return code if type(code) is int else None
