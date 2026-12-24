"""Types partagés par tout le préparateur."""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date


@dataclass(frozen=True)
class PositionGroupe:
    organe_ref: str
    position: str | None
    pour: int
    contre: int
    abstentions: int


@dataclass(frozen=True)
class Scrutin:
    uid: str
    numero: int
    date: date
    type_code: str
    type_libelle: str
    titre: str
    sort: str
    seance_ref: str
    dossier_ref: str | None
    dossier_libelle: str | None
    votants: int
    pour: int
    contre: int
    abstentions: int
    groupes: tuple[PositionGroupe, ...]


@dataclass(frozen=True)
class Groupe:
    organe_ref: str
    nom: str
    sigle: str
    couleur: str


@dataclass(frozen=True)
class Parole:
    acteur_ref: str | None
    orateur: str
    texte: str
    titre: bool
    niveau: int | None
    instant: int | None = None  # secondes depuis le début de la vidéo de la séance


@dataclass(frozen=True)
class Voix:
    """Vote d'un député, avec le groupe et le siège qu'il avait ce jour-là."""

    organe_ref: str
    choix: str  # pour, contre ou abstention
    delegation: bool
    siege: int | None


@dataclass(frozen=True)
class VotesDeputes:
    voix: dict[str, Voix]  # acteur -> vote
    causes: dict[str, str]  # acteur non votant -> raison officielle (PAN : préside l'Assemblée, PSE : la séance)


@dataclass(frozen=True)
class Depute:
    nom: str
    organe_ref: str
    siege: int | None
    depuis: date


@dataclass(frozen=True)
class Acteurs:
    groupes: dict[str, Groupe]
    groupe_par_acteur: dict[str, str]  # acteur -> organe_ref
