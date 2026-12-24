"""Pages de l'Assemblée et du Sénat : téléchargement, et paragraphes avec leur mise en forme."""
from __future__ import annotations

import http.client
import re
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from html.parser import HTMLParser

from .sources import ErreurSource

URL_TEXTE = "https://www.assemblee-nationale.fr/dyn/opendata/{}.html"
AGENT = "Mozilla/5.0 (compatible; siege578-preparateur)"
ESSAIS = 4

_BLOCS = {"p", "h1", "h2", "h3", "h4", "h5", "h6", "li"}
_MUETS = {"script", "style", "head", "title"}
_VIDES = {"br", "img", "hr", "col", "input", "meta", "link", "wbr", "area", "base", "embed", "source", "track"}
_APPEL_DE_NOTE = re.compile(r"\s*\(?\[\d+\]\)?")


@dataclass(frozen=True)
class Paragraphe:
    texte: str
    classe: str = ""
    debut_gras: str = ""  # texte en gras au tout début, par exemple le nom d'un orateur
    gras: bool = False  # en entier
    italique: bool = False  # en entier


def lire_page(url: str) -> str:
    """Contenu d'une page, ou une chaîne vide si elle n'existe pas."""
    raison = ""
    for essai in range(ESSAIS):
        if essai:
            time.sleep(3**essai)
        try:
            requete = urllib.request.Request(url, headers={"User-Agent": AGENT})
            with urllib.request.urlopen(requete, timeout=90) as reponse:
                return reponse.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            e.close()
            if e.code in (404, 410):
                return ""
            raison = f"réponse HTTP {e.code}"
        except (OSError, http.client.HTTPException) as e:
            raison = type(e).__name__
    raise ErreurSource(f"page impossible à lire, {url} : {raison}")


class _Lecteur(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.pile: list[tuple[str, bool, bool, bool]] = []  # balise, gras, italique, à taire
        self.paragraphes: list[Paragraphe] = []
        self.morceaux: list[tuple[str, bool, bool]] = []
        self.classe = ""

    def handle_starttag(self, balise, attributs):
        if balise in _VIDES:
            if balise == "br":
                self.handle_data(" ")
            return
        a = {cle: valeur or "" for cle, valeur in attributs}
        style, classe = a.get("style", "").replace(" ", "").lower(), a.get("class", "")
        _, gras, italique, muet = self.pile[-1] if self.pile else ("", False, False, False)
        if balise in _BLOCS:
            self._finir()
            self.classe = classe
        gras = (gras or balise in ("b", "strong") or "font-weight:bold" in style) and "font-weight:normal" not in style
        italique = (italique or balise in ("i", "em") or "font-style:italic" in style) and "font-style:normal" not in style
        # Le Sénat ajoute la future numérotation des articles en tout petit, et des pastilles d'alinéa.
        numero = "TCNum" in self.classe and "font-size:7pt" in style
        muet = muet or balise in _MUETS or numero or "pastille" in classe or "strikethrough" in classe
        self.pile.append((balise, gras, italique, muet))

    def handle_endtag(self, balise):
        if not any(b == balise for b, *_ in self.pile):
            return
        while self.pile.pop()[0] != balise:
            pass
        if balise in _BLOCS:
            self._finir()

    def handle_data(self, texte):
        _, gras, italique, muet = self.pile[-1] if self.pile else ("", False, False, False)
        if not muet:
            self.morceaux.append((texte, gras, italique))

    def _finir(self) -> None:
        morceaux, self.morceaux, classe, self.classe = self.morceaux, [], self.classe, ""
        texte = _propre("".join(m[0] for m in morceaux))
        if not texte:
            return
        visibles = [m for m in morceaux if m[0].strip()]
        debut = ""
        for morceau, gras, _ in morceaux:
            if morceau.strip() and not gras:
                break
            debut += morceau
        self.paragraphes.append(Paragraphe(
            texte, classe, _propre(debut), all(m[1] for m in visibles), all(m[2] or m[1] for m in visibles) and any(m[2] for m in visibles),
        ))


def _propre(texte: str) -> str:
    sans_note = _APPEL_DE_NOTE.sub("", re.sub(r"\s+", " ", texte.replace("\u00ad", "")))
    return sans_note.strip()


def paragraphes(html: str) -> list[Paragraphe]:
    lecteur = _Lecteur()
    lecteur.feed(html)
    lecteur.close()
    lecteur._finir()
    return lecteur.paragraphes


def texte_brut(html: str) -> str:
    return "\n".join(p.texte for p in paragraphes(html))
