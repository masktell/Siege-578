"""Rattachement d'un scrutin à la loi dont il fait partie."""
from __future__ import annotations

import hashlib
import logging
import re
import unicodedata
from collections import Counter

from .modeles import Scrutin

AUTRES = ("autres", "Autres votes")
MOTION = "Motion de censure"

journal = logging.getLogger(__name__)

_NOM_DU_TEXTE = re.compile(r"(?:projet|proposition) de loi\b.*", re.IGNORECASE | re.DOTALL)
_MENTION_FINALE = re.compile(
    r"\s*\([^()]*(?:lecture|délibération|commission mixte|\bart(?:icle|\.))[^()]*\)[\s.)]*$", re.IGNORECASE
)


def _nom_du_texte(titre: str) -> str | None:
    """« projet de loi … » ou « proposition de loi … », sans la mention finale de lecture."""
    m = _NOM_DU_TEXTE.search(titre)
    if not m:
        return None
    nom = m.group(0)
    while (court := _MENTION_FINALE.sub("", nom)) != nom:
        nom = court
    return nom.rstrip(" .)")


def normaliser(texte: str) -> str:
    """Minuscules sans accents ni ponctuation, « & » devenant « et », pour comparer deux écritures d'un nom."""
    sans_accents = "".join(
        c for c in unicodedata.normalize("NFD", texte.casefold()) if not unicodedata.combining(c)
    )
    return " ".join(re.findall(r"\w+", sans_accents.replace("&", " et ")))


def _mots_utiles(texte: str) -> set[str]:
    """Débuts des mots longs, pour rapprocher « renforcer » et « renforcement »."""
    return {mot[:5] for mot in normaliser(texte).split() if len(mot) >= 5 or mot.isdigit()} - {"propo", "proje"}


def _concorde(nom: str, libelle: str) -> bool:
    return bool(_mots_utiles(nom) & _mots_utiles(libelle))


def _contredit(nom: str, t: Scrutin, tous: list[Scrutin]) -> bool:
    """Le dossier de `t` est-il celui d'un autre texte que `nom` ?

    Un libellé sans mot commun avec le titre ne suffit pas (« Fin de vie » pour l'aide à mourir). Il faut
    qu'un autre scrutin montre le bon usage : même dossier pour un texte qui lui ressemble, ou même texte
    dans un dossier qui lui ressemble.
    """
    if not t.dossier_libelle or _concorde(nom, t.dossier_libelle):
        return False
    cible = normaliser(nom)
    for autre in tous:
        if not autre.dossier_ref or not autre.dossier_libelle:
            continue
        autre_nom = _nom_du_texte(autre.titre)
        if (
            autre_nom
            and (autre.dossier_ref == t.dossier_ref or normaliser(autre_nom) == cible)
            and _concorde(autre_nom, autre.dossier_libelle)
        ):
            return True
    return False


def _loi_du_titre(nom: str, memes: list[Scrutin]) -> tuple[str, str]:
    """Loi identifiée par son seul nom, la même pour tous les scrutins `memes` qui le portent."""
    if memes:
        nom = _nom_du_texte(min(memes, key=lambda t: t.numero).titre) or nom
    empreinte = hashlib.sha256(normaliser(nom).encode()).hexdigest()[:12]
    return f"texte-{empreinte}", nom[0].upper() + nom[1:]


def rattacher(s: Scrutin, tous: list[Scrutin]) -> tuple[str, str]:
    """(identifiant, titre) de la loi. Le titre se lit avant le vote : une motion n'y nomme pas ses auteurs."""
    ref, titre = _trouver_loi(s, tous)
    return ref, MOTION if normaliser(titre).startswith(normaliser(MOTION)) else titre


def _trouver_loi(s: Scrutin, tous: list[Scrutin]) -> tuple[str, str]:
    """(identifiant, titre) de la loi : dossier du scrutin, sinon nom du texte, sinon « Autres votes ».

    Si le titre officiel contredit le dossier, le titre l'emporte.
    """
    nom = _nom_du_texte(s.titre)
    if s.dossier_ref:
        libelle = s.dossier_libelle or nom or s.dossier_ref
        if not nom or _concorde(nom, libelle):
            return s.dossier_ref, libelle
        contredit = _contredit(nom, s, tous)
        journal.warning(
            "Scrutin %s : le dossier « %s » ne ressemble pas au texte « %s », %s.",
            s.uid, libelle, nom, "titre retenu" if contredit else "dossier gardé faute d'autre preuve",
        )
        if not contredit:
            return s.dossier_ref, libelle
    if nom:
        cible = normaliser(nom)
        memes = [t for t in tous if normaliser(_nom_du_texte(t.titre) or "") == cible]
        avec_dossier = [t for t in memes if t.dossier_ref]
        refs_fausses = {
            ref for ref, t in {t.dossier_ref: t for t in avec_dossier}.items() if _contredit(nom, t, tous)
        }
        fiables = [t for t in avec_dossier if t.dossier_ref not in refs_fausses]
        fiables = [t for t in fiables if t.seance_ref == s.seance_ref] or fiables
        if fiables:
            dossiers = Counter(t.dossier_ref for t in fiables)
            ref = dossiers.most_common(1)[0][0]
            if len(dossiers) > 1:
                journal.warning(
                    "Scrutin %s : rattachement incertain, %d dossiers portent le nom « %s » ; %s retenu.",
                    s.uid, len(dossiers), nom, ref,
                )
            return ref, next((t.dossier_libelle for t in fiables if t.dossier_ref == ref and t.dossier_libelle), nom)
        if s.dossier_ref or refs_fausses:
            return _loi_du_titre(nom, memes)
    journal.warning("Scrutin %s : aucune loi trouvée pour « %s », classé dans « %s ».", s.uid, s.titre, AUTRES[1])
    return AUTRES
