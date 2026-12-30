"""État du préparateur, conservé d'une exécution à l'autre."""
from __future__ import annotations

import json
import os
from dataclasses import asdict, dataclass, field, fields
from pathlib import Path


@dataclass
class Etat:
    # uid -> {etape, fiche, motifs, echecs}, plus a_verifier à l'étape `prete`
    en_cours: dict[str, dict] = field(default_factory=dict)
    abandons: dict[str, str] = field(default_factory=dict)  # uid -> raison
    lot: dict | None = None  # {"id", "etapes": {uid: etape}, "cout_max": dollars}, plus annonce tant que id est vide
    depenses: dict[str, float] = field(default_factory=dict)  # "2026-12" -> dollars
    depenses_jour: dict[str, float] = field(default_factory=dict)  # "2026-12-27" -> dollars, le dernier jour seulement
    date_activation: str | None = None  # premier jour de vote traité
    publies: dict[str, dict] = field(default_factory=dict)  # uid -> {loi_id, loi_titre, date, fichier, categorie}
    groupes: dict[str, dict] = field(default_factory=dict)  # ref -> {nom, sigle, couleur}, jamais effacés
    groupes_publies: list[str] = field(default_factory=list)  # refs citées par les fiches publiées
    fichier_groupes: str | None = None  # dernier fichier des groupes déposé
    alerte: dict | None = None  # {"type": "credits", "plafond" ou "plafond_jour", "depuis": jour}, telle que l'application la connaît
    maintenance: dict | None = None  # site de l'Assemblée fermé : {"depuis", "signalee"}, heures UTC ; signalee : dernière erreur, ou début
    remarques: dict[str, list[str]] = field(default_factory=dict)  # uid publié « à vérifier » -> défauts restants


def charger(chemin: Path) -> Etat:
    """État enregistré, ou état vide si le fichier manque.

    Un fichier abîmé ou incomplet lève ValueError : repartir de zéro ferait repayer des fiches et
    oublier les dépenses du mois.
    """
    try:
        contenu = chemin.read_text(encoding="utf-8")
    except FileNotFoundError:
        return Etat()
    donnees = json.loads(contenu)  # JSONDecodeError est une ValueError
    if not isinstance(donnees, dict) or set(donnees) != {f.name for f in fields(Etat)}:
        raise ValueError(f"État illisible : {chemin}")
    return Etat(**donnees)


def enregistrer(etat: Etat, chemin: Path) -> None:
    """Écriture atomique : une coupure laisse l'ancien fichier intact."""
    contenu = json.dumps(asdict(etat), ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    chemin.parent.mkdir(parents=True, exist_ok=True)
    provisoire = chemin.with_name(chemin.name + ".tmp")
    with open(provisoire, "w", encoding="utf-8", newline="\n") as f:
        f.write(contenu)
        f.flush()
        os.fsync(f.fileno())
    os.replace(provisoire, chemin)
