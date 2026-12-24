"""Texte d'une loi, découpé en titres, articles et alinéas."""
from __future__ import annotations

import re

from .pages import Paragraphe

# Un bloc est (genre, texte). Genres : division (« TITRE Ier », « Chapitre II » et leur intitulé), article,
# mention (« (Supprimé) »), alinea.
Bloc = tuple[str, str]

_ARTICLE = re.compile(r"^Articles? (?:1er|premier|unique|liminaire|\d+)(?: ?(?:bis|ter|quater|quinquies|sexies|septies|octies|nonies|decies|\d?[A-Z]{1,4}))*(?: \([^)]*\))*$")
_DIVISION = re.compile(r"^(?:TITRE|Titre|LIVRE|Livre|CHAPITRE|Chapitre|SECTION|Section|SOUS-SECTION|Sous-section|PARTIE) (?:[IVXL]+|\d+|1?er|Ier|unique|préliminaire)\b.{0,12}$", re.IGNORECASE)
_MENTION = re.compile(r"^\([^()]{3,120}\)$")
_EXPOSE = re.compile(r"^EXPOS[ÉE] DES MOTIFS$", re.IGNORECASE)
_INTITULE = re.compile(r"^(?:PROPOSITION|PROJET) DE (?:LOI|R[ÉE]SOLUTION)", re.IGNORECASE)
_FIN = re.compile(r"^(?:Délibéré en séance publique|Délibéré, en séance publique|Vu pour être annexé|Fait à Paris, le)", re.IGNORECASE)
_PAGE = re.compile(r"^[–—\- ]*\d+[–—\- ]*$")
_POINTILLES = re.compile(r"^(?:[.…·]\s*){3,}$")
_SANS_CONTENU = re.compile(r"supprim|suppression|conforme|non modifié", re.IGNORECASE)
_NOTE = re.compile(r"footnote|header|footer", re.IGNORECASE)


def _genre(p: Paragraphe) -> str:
    if p.texte.startswith("«"):  # titre ou article d'un code, cité par la loi
        return "alinea"
    if _ARTICLE.match(p.texte):
        return "article"
    if _POINTILLES.match(p.texte):
        return "pointilles"
    if re.search(r"assnat[4-8]|TCNum(?!Article)|TCInt(?!Article)", p.classe) or _DIVISION.match(p.texte):
        return "division"
    return "mention" if _MENTION.match(p.texte) else "alinea"


def decouper(liste: list[Paragraphe]) -> list[Bloc]:
    """Le texte seul, à partir du premier article ou titre. Vide si la page ne contient pas d'article."""
    blocs: list[Bloc] = []
    if (expose := next((i for i, p in enumerate(liste) if _EXPOSE.match(p.texte)), None)) is not None:
        liste = liste[next((i for i in range(expose, len(liste)) if _INTITULE.match(liste[i].texte)), expose) + 1 :]
    debut = next((i for i, p in enumerate(liste) if _genre(p) in ("article", "division", "pointilles")), None)
    if debut is None:
        return []
    for p in liste[debut:]:
        if _FIN.match(p.texte):
            break
        if _NOTE.search(p.classe) or _PAGE.match(p.texte):
            continue
        genre, texte = _genre(p), p.texte
        if genre == "article" and (m := re.match(r"(.*?) (\((?!nouveau).*\))$", texte)):  # « Article 3 (Supprimé) »
            blocs += [("article", m.group(1)), ("mention", m.group(2))]
        else:
            blocs.append((genre, re.sub(r" \(nouveau\)$", "", texte) if genre == "article" else texte))
    return blocs if any(g in ("article", "pointilles") for g, _ in blocs) else []


def cle(titre: str) -> str:
    return re.sub(r"\W+", " ", titre.lower().replace("premier", "1er").replace("articles", "article")).strip()


def articles(blocs: list[Bloc]) -> dict[str, list[Bloc]]:
    """Blocs de chaque article, son titre compris, dans l'ordre du texte."""
    resultat: dict[str, list[Bloc]] = {}
    courant = None
    for genre, texte in blocs:
        if genre == "article":
            courant = resultat.setdefault(cle(texte), [])
        elif genre != "alinea" and genre != "mention":
            courant = None
        if courant is not None:
            courant.append((genre, texte))
    return resultat


def _entier(article: list[Bloc]) -> bool:
    return any(genre == "alinea" for genre, _ in article)


def _supprime(article: list[Bloc]) -> bool:
    return not _entier(article) and any("suppr" in t.lower() for _, t in article)


def _derniere_version(nom: str, precedentes: list[list[Bloc]]) -> list[Bloc] | None:
    """Dernière rédaction complète d'un article, ou None s'il a été supprimé ensuite. `precedentes` va de l'ancien au récent."""
    for version in reversed(precedentes):
        article = articles(version).get(nom)
        if article is None:
            continue
        if _supprime(article):
            return None
        if _entier(article):
            return article
    return None


def completer(final: list[Bloc], precedentes: list[list[Bloc]]) -> list[Bloc]:
    """Remet les articles déjà adoptés, que la dernière version remplace par des pointillés ou « (Conforme) »."""
    ordre: list[str] = []  # ordre de tous les articles connus
    for version in [*precedentes, final]:
        avant = -1
        for nom in articles(version):
            if nom in ordre:
                avant = ordre.index(nom)
            else:
                avant += 1
                ordre.insert(avant, nom)
    presents = articles(final)
    complet: list[Bloc] = []
    precedent = None
    i = 0
    while i < len(final):
        genre, texte = final[i]
        if genre == "article":
            precedent = cle(texte)
            article = presents[precedent]
            if not _entier(article) and any("conforme" in t.lower() and "suppr" not in t.lower() for _, t in article):
                ancien = _derniere_version(precedent, precedentes)
                if ancien:
                    complet += _nettoyer(ancien)
                    i += len(article)
                    continue
        if genre != "pointilles":
            complet.append(final[i])
            i += 1
            continue
        suivant = next((cle(t) for g, t in final[i:] if g == "article"), None)
        de = ordre.index(precedent) + 1 if precedent else 0
        a = ordre.index(suivant) if suivant else len(ordre)
        for nom in ordre[de:a]:
            ancien = None if nom in presents else _derniere_version(nom, precedentes)
            if ancien:
                complet += _nettoyer(ancien)
        i += 1
        while i < len(final) and final[i][0] == "pointilles":
            i += 1
    return _nettoyer(complet)


def _nettoyer(blocs: list[Bloc]) -> list[Bloc]:
    """Sans les mentions de procédure d'un article qui garde son contenu, comme « (Non modifié) »."""
    gardes = []
    for i, (genre, texte) in enumerate(blocs):
        if genre == "mention" and _SANS_CONTENU.search(texte) and i + 1 < len(blocs) and blocs[i + 1][0] == "alinea":
            continue
        if genre == "mention" and re.search(r"suppression", texte, re.IGNORECASE):
            texte = "(Supprimé)"
        gardes.append((genre, texte))
    return gardes


def en_texte(blocs: list[Bloc]) -> str:
    return "\n".join(f"## {t}" if g in ("article", "division") else t for g, t in blocs)
