"""Tout ce qui est publié sur un texte, du dépôt au vote final : versions, amendements et débats."""
from __future__ import annotations

import logging
import re
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date

from .amendements import Amendement
from .dossiers import Acte, DossierLegislatif, adresse_petite_loi, jusqu_au_vote
from .modeles import Acteurs, Parole, Scrutin
from .pages import URL_TEXTE, Paragraphe, lire_page, paragraphes
from .textes import Bloc, completer, decouper, en_texte
from .transcriptions import (
    COMMISSION, SEANCE, VOTE_FINAL, Annuaire, Transcription, alleger, debats_du_texte, en_lignes, reunions, sans_resultat,
)

# Caractères confiés à l'IA pour chaque partie ; 1 million vaut environ 40 centimes.
LIMITE_TEXTE = 200_000
LIMITE_VERSION = 40_000  # une version intermédiaire plus longue n'est pas jointe
LIMITE_CMP = 80_000
LIMITE_AMENDEMENTS = 250_000
LIMITE_COMMISSION = 300_000
LIMITE_SEANCES = 500_000
TOMES = ("I", "II", "III")

_JAMAIS_DEBATTU = re.compile(r"irrecevable|non soutenu|non renseigné|en traitement|à discuter|recevable", re.IGNORECASE)
_NUMERO = re.compile(r"ANR5L\d+B(?:TC)?0*(\d+)$")
_LECTURES = (
    ("ANLDEF", "lecture définitive"), ("ANLUNI", "lecture unique"), ("ANNLEC", "nouvelle lecture"), ("SNNLEC", "nouvelle lecture"),
    ("CMP", "texte de la commission mixte paritaire"),
    ("AN1", "première lecture"), ("AN2", "deuxième lecture"), ("AN3", "troisième lecture"),
    ("SN1", "première lecture"), ("SN2", "deuxième lecture"), ("SN3", "troisième lecture"),
)

journal = logging.getLogger(__name__)


@dataclass(frozen=True)
class Historique:
    source: str  # confié à l'IA, sans le résultat du vote final
    texte: list[Bloc]  # texte soumis au vote final
    transcriptions: list[Transcription] = field(default_factory=list)  # complètes, résultats compris


def _lecture(code: str) -> str:
    return next((nom for debut, nom in _LECTURES if code.startswith(debut)), "")


def _fr(jour: date | None) -> str:
    return f"{jour:%d/%m/%Y}" if jour else "date inconnue"


class Pages:
    """Pages déjà lues pendant cette exécution."""

    def __init__(self, lire: Callable[[str], str] = lire_page) -> None:
        self._lire = lire
        self._vues: dict[str, str] = {}
        self._documents: dict[str, list[Paragraphe]] = {}

    def __call__(self, url: str) -> str:
        if url not in self._vues:
            self._vues[url] = self._lire(url)
        return self._vues[url]

    def document(self, uid: str) -> list[Paragraphe]:
        """Paragraphes d'un document de l'Assemblée, ou d'une page donnée par son adresse."""
        if uid not in self._documents:
            self._documents[uid] = paragraphes(self(uid if "://" in uid else URL_TEXTE.format(uid)))
        return self._documents[uid]

    def rapport(self, uid: str) -> list[Paragraphe]:
        """Un gros rapport est publié en plusieurs tomes."""
        entier = self.document(uid)
        if entier:
            return entier
        tomes: list[Paragraphe] = []
        for tome in TOMES:
            suite = self.document(f"{uid}-t{tome}")
            if not suite:
                break
            tomes += suite
        return tomes

    def senat_a_adopte(self, d: DossierLegislatif) -> bool:
        """Le Sénat publie le texte signé après l'avoir voté."""
        url = adresse_petite_loi(self(d.senat)) if d.senat else None
        return bool(url) and "Délibéré en séance publique" in " ".join(p.texte for p in self.document(url))


def _versions(d: DossierLegislatif) -> list[tuple[Acte, str]]:
    """Textes successifs publiés par l'Assemblée, du premier dépôt au dernier vote."""
    vus: dict[str, Acte] = {}
    for a in d.actes:
        uid = a.adopte or (a.texte if a.code.endswith("DEPOT") else None)
        if uid and re.match(r"(?:PION|PRJL|PNRE)\w*AN", uid):
            vus.setdefault(uid, a)
    return [(a, uid) for uid, a in vus.items()]


def texte_final(d: DossierLegislatif, pages: Pages) -> tuple[list[Bloc], str]:
    """Texte complet soumis au vote final, et sa référence. `d` s'arrête au vote."""
    versions = _versions(d)
    candidats = [uid for _, uid in reversed(versions)]
    petite_loi = None
    if any(a.code.startswith("CMP") for a in d.actes) and d.senat:
        petite_loi = adresse_petite_loi(pages(d.senat))
    if petite_loi:
        apres = next((i for i, (a, _) in enumerate(reversed(versions)) if not a.code.endswith("-DEC") or not a.code.startswith("CMP")), 0)
        candidats.insert(apres, petite_loi)
    for reference in candidats:
        final = decouper(pages.document(reference))
        if final:
            precedentes = [decouper(pages.document(uid)) for _, uid in versions if uid != reference]
            return completer(final, [p for p in precedentes if p]), reference
    raise ValueError(f"texte final introuvable pour le dossier {d.ref}")


# --- Débats -----------------------------------------------------------------


def seances(s: Scrutin, d: DossierLegislatif) -> set[str]:
    """Séances de l'Assemblée où le texte a été débattu, jusqu'au vote final."""
    return {s.seance_ref} | {
        a.seance for a in jusqu_au_vote(s, d).actes
        if a.seance and re.fullmatch(r"AN\w*-DEBATS-SEANCE|CMP-DEBATS-AN-SEANCE", a.code)
    }


def _transcriptions(
    s: Scrutin, d: DossierLegislatif, comptes_rendus: dict[str, list[Parole]], annuaire: Annuaire, pages: Pages,
) -> list[Transcription]:
    numeros = {m[1] for a in d.actes for uid in (a.texte, a.adopte) if uid and (m := _NUMERO.search(uid))}
    resultat: list[Transcription] = []
    vues: set[str] = set()
    for a in d.actes:
        if a.texte and re.fullmatch(r"AN\w*-COM-FOND-RAPPORT", a.code) and a.texte not in vues:
            vues.add(a.texte)
            depot = min((b.jour for b in d.actes if b.jour and b.code == f"{a.code.split('-')[0]}-DEPOT"), default=None)
            for t in reunions(pages.rapport(a.texte), annuaire, a.jour or s.date, depot):
                resultat.append(Transcription(COMMISSION, f"En commission, {_lecture(a.code)}", t.jour, t.cle, t.paroles))
        elif a.seance in comptes_rendus and a.seance not in vues and a.seance in seances(s, d):
            vues.add(a.seance)
            paroles = debats_du_texte(comptes_rendus[a.seance], numeros, [d.titre, s.titre])
            if not paroles:
                continue
            final = a.seance == s.seance_ref
            titre = "Vote final" if final else f"En séance, {_lecture(a.code)}"
            resultat.append(Transcription(VOTE_FINAL if final else SEANCE, titre, a.jour or s.date, a.seance, tuple(paroles)))
    if s.seance_ref not in vues:
        paroles = debats_du_texte(comptes_rendus[s.seance_ref], numeros, [d.titre, s.titre])
        if paroles:
            resultat.append(Transcription(VOTE_FINAL, "Vote final", s.date, s.seance_ref, tuple(paroles)))
    if not any(t.genre == VOTE_FINAL for t in resultat):
        raise ValueError(f"débat du vote final introuvable pour le scrutin {s.uid}")
    rang = {COMMISSION: 0, SEANCE: 1, VOTE_FINAL: 2}
    return sorted(resultat, key=lambda t: (t.jour, rang[t.genre]))


# --- Source confiée à l'IA --------------------------------------------------


def _parcours(s: Scrutin, d: DossierLegislatif) -> str:
    lignes = []
    for a in d.actes:
        chambre = "Sénat" if a.code.startswith(("SN", "CMP-DEBATS-SN")) else "Assemblée"
        if a.code.endswith("DEPOT") and a.texte:
            lignes.append(f"{_fr(a.jour)} : texte déposé ({chambre}, {_lecture(a.code)})")
        elif a.code.endswith("COM-FOND-RAPPORT"):
            lignes.append(f"{_fr(a.jour)} : examen en commission ({chambre}, {_lecture(a.code)})")
        elif a.code == "CMP-DEC":
            lignes.append(f"{_fr(a.jour)} : commission mixte paritaire, {a.conclusion.lower()}")
        elif a.code.endswith("-DEC") and s.uid not in a.votes and a.jour != s.date:
            lignes.append(f"{_fr(a.jour)} : vote ({chambre}, {_lecture(a.code)}), texte {a.conclusion}")
    return "\n".join([*lignes, f"{_fr(s.date)} : vote final à l'Assemblée"])


def _amendements(liste: list[Amendement], d: DossierLegislatif) -> str:
    etapes = {}
    for a in d.actes:
        if a.adopte:
            etapes[a.adopte] = f"séance, {_lecture(a.code)}"
        if a.texte and a.code.endswith("DEPOT"):
            etapes[a.texte] = f"commission, {_lecture(a.code)}"
    debattus = [a for a in liste if a.sort and not _JAMAIS_DEBATTU.search(a.sort)]

    def bloc(a: Amendement, contenu: int, motif: int) -> str:
        return (
            f"n° {a.numero} ({etapes.get(a.texte_ref, 'étape inconnue')}) — auteur : {a.auteur}{f' ({a.sigle})' if a.sigle else ''} — "
            f"{a.endroit} — sort officiel : {a.sort}\nContenu : {a.contenu[:contenu]}\nMotif : {a.motif[:motif]}"
        )

    for tailles in ((1500, 900), (600, 400), (300, 250)):
        blocs = [bloc(a, *tailles) for a in debattus]
        if sum(map(len, blocs)) <= LIMITE_AMENDEMENTS:
            return "\n\n".join(blocs)
    ordre = ("adopt", "rejet", "tomb", "retir")
    rang = lambda a: next((i for i, debut in enumerate(ordre) if a.sort.lower().startswith(debut)), len(ordre))
    gardes, taille = set(), 0
    for i in sorted(range(len(debattus)), key=lambda i: (rang(debattus[i]), i)):
        if taille + len(blocs[i]) > LIMITE_AMENDEMENTS:
            break
        gardes.add(i)
        taille += len(blocs[i])
    return "\n\n".join(blocs[i] for i in sorted(gardes))


def _rapport_cmp(d: DossierLegislatif, pages: Pages) -> str:
    uid = next((a.texte for a in reversed(d.actes) if a.code == "CMP-COM-RAPPORT-AN" and a.texte), None)
    if not uid:
        return ""
    texte = "\n".join(p.texte for p in pages.rapport(uid))
    travaux = [m.start() for m in re.finditer(r"^TRAVAUX DE LA COMMISSION.*$", texte, re.IGNORECASE | re.MULTILINE)]
    debut = travaux[-1] if travaux else 0
    fin = [m.start() for m in re.finditer(r"^TABLEAU COMPARATIF.*$", texte, re.IGNORECASE | re.MULTILINE) if m.start() > debut]
    return texte[debut : fin[0] if fin else None][:LIMITE_CMP]


def _debats(liste: list[Transcription], textes: list[str], limite: int) -> list[str]:
    """Les débats les plus courts restent entiers ; les plus longs se partagent le reste de la limite."""
    parts: dict[int, int] = {}
    reste = limite
    for rang, i in enumerate(sorted(range(len(textes)), key=lambda i: (liste[i].genre != VOTE_FINAL, len(textes[i])))):
        parts[i] = min(len(textes[i]), reste if liste[i].genre == VOTE_FINAL else reste // (len(textes) - rang))
        reste -= parts[i]
    return [f"# {t.titre}, {_fr(t.jour)}\n{alleger(textes[i], parts[i])}" for i, t in enumerate(liste)]


def assembler(
    s: Scrutin, d: DossierLegislatif, comptes_rendus: dict[str, list[Parole]], amendements: list[Amendement],
    acteurs: Acteurs, annuaire: Annuaire, pages: Pages,
) -> Historique:
    d = jusqu_au_vote(s, d)
    texte, reference = texte_final(d, pages)
    transcriptions = _transcriptions(s, d, comptes_rendus, annuaire, pages)
    versions = _versions(d)
    parties = [f"# Parcours du texte\n{_parcours(s, d)}"]
    if versions:
        depose = "\n".join(p.texte for p in pages.document(versions[0][1]))
        parties.append(f"# Texte déposé au départ, avec son exposé des motifs\n{depose[:LIMITE_TEXTE]}")
    for a, uid in versions[1:]:
        intermediaire = en_texte(decouper(pages.document(uid)))
        if uid != reference and intermediaire and len(intermediaire) <= LIMITE_VERSION:
            parties.append(f"# Version du {_fr(a.jour)} ({_lecture(a.code)})\n{intermediaire}")
    if rapport := _rapport_cmp(d, pages):
        parties.append(f"# Rapport de la commission mixte paritaire\n{rapport}")
    if debattus := _amendements(amendements, d):
        parties.append(f"# Amendements déposés à l'Assemblée\n{debattus}")
    en_commission = [t for t in transcriptions if t.genre == COMMISSION]
    en_seance = [t for t in transcriptions if t.genre != COMMISSION]
    parties += _debats(en_commission, [en_lignes(list(t.paroles), acteurs) for t in en_commission], LIMITE_COMMISSION)
    parties += _debats(
        en_seance,
        [en_lignes(sans_resultat(s, t.paroles) if t.genre == VOTE_FINAL else list(t.paroles), acteurs) for t in en_seance],
        LIMITE_SEANCES,
    )
    parties.append(f"# Texte final mis aux voix\n{en_texte(texte)[:LIMITE_TEXTE]}")
    return Historique("\n\n".join(parties), texte, transcriptions)
