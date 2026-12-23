"""Enchaînement complet : tirage, débats, fiches de Claude, dépôt sur pCloud."""
from __future__ import annotations

import argparse
import logging
import os
import sys
import time
import traceback
from collections.abc import Callable, Iterable
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from functools import partial
from pathlib import Path

import anthropic

from . import tri
from .budget import mois, plafond
from .debats import Passage, bornes, extraire_passage
from .etat import Etat, charger, enregistrer
from .fiches import (
    SCHEMA_FICHE,
    SCHEMA_RELECTURE,
    controler,
    noms_cites,
    noms_dans,
    prompt_correction,
    prompt_redaction,
    prompt_relecture,
)
from .lois import rattacher
from .lots import Requete, avancer, pretes
from .modeles import Acteurs, Groupe, Parole, Scrutin
from .pcloud import Depot, DepotPcloud, ErreurDepot
from .publication import (
    en_json,
    fichier_groupes,
    fichier_index,
    fichier_scrutin,
    fichier_seance,
    fichier_votes,
    horodatage,
    lignes_votes,
)
from .selection import SelectionAleatoire, periodes_normales, periodes_test
from .sources import ARCHIVES, ErreurSource, date_archive, lire_acteurs, lire_comptes_rendus, lire_deputes, lire_scrutins, lire_votes, telecharger

PAR_SEMAINE_TEST = 1
MAXIMUM_TEST = 5  # scrutins tirés en mode test, toutes exécutions confondues
ATTENTE_COMPTE_RENDU = timedelta(days=7)
# Un lot plus long est repris à l'exécution suivante.
DELAIS = {"test": timedelta(hours=5), "normal": timedelta(hours=5)}
DEBUT_PASSAGE = 300  # caractères montrés par l'essai à blanc
RACINE = Path(__file__).resolve().parents[2]

journal = logging.getLogger(__name__)


class ErreurConfiguration(Exception):
    """Un secret manque ou est inutilisable."""


class ErreurPreparation(Exception):
    """Au moins un scrutin n'a pas pu être préparé ; les autres ont été traités."""


@dataclass(frozen=True)
class Dossier:
    """Tout ce qu'il faut pour rédiger puis publier la fiche d'un scrutin."""

    scrutin: Scrutin
    loi: tuple[str, str]
    passage: Passage


@dataclass
class Preparation:
    """Dossiers utilisables dans cette exécution, et fiches laissées de côté à leur étape."""

    dossiers: dict[str, Dossier] = field(default_factory=dict)
    absents: list[str] = field(default_factory=list)  # scrutins qui manquent dans les archives
    erreurs: list[str] = field(default_factory=list)

    def ecarter(self, uid: str, erreur: Exception) -> None:
        journal.error(
            "Scrutin %s écarté, préparation impossible (%s : %s).\n%s",
            uid, type(erreur).__name__, erreur, "".join(traceback.format_tb(erreur.__traceback__)),
        )
        self.dossiers.pop(uid, None)
        self.erreurs.append(uid)


# --- Enchaînement -----------------------------------------------------------


def executer(
    options: argparse.Namespace,
    creer_client: Callable[[], anthropic.Anthropic],
    creer_depot: Callable[[], Depot],
    maintenant: Callable[[], datetime],
    attendre: Callable[[float], None],
    archives: Callable[[], Path],
) -> None:
    """Une exécution complète. `maintenant` donne l'heure en UTC."""
    if options.mode == "essai-pcloud":
        _essayer_pcloud(creer_depot(), maintenant())
        return
    chemin = options.racine / "donnees" / "etat.json"
    etat = charger(chemin)
    depot = None if options.a_blanc else creer_depot()  # un lien inutilisable arrête tout avant la dépense

    dossier = archives()
    tous = lire_scrutins(dossier / "scrutins.zip")
    if not tous:
        raise ErreurSource("L'archive des scrutins est vide.")
    complements = partial(_complements, dossier, tous)
    votes = partial(_votes_deputes, dossier)
    if options.mode == "details":
        _publier(etat, Preparation(), depot, maintenant, partial(enregistrer, etat, chemin), complements, votes)
        return
    acteurs = lire_acteurs(dossier / "amo.zip")
    aujourdhui = maintenant().date()
    # Jusqu'à l'avant-veille, et si l'archive est plus récente : les votes d'un soir seraient sinon oubliés.
    complete = min(aujourdhui - timedelta(days=2), date_archive(dossier / "scrutins.zip") - timedelta(days=1))
    periodes = _tirer(options, etat, tous, aujourdhui, complete)
    voulus = {s.uid: s for choisis in periodes.values() for s in choisis}
    if not options.a_blanc:
        voulus |= {s.uid: s for s in tous if s.uid in etat.en_cours}
    comptes_rendus = lire_comptes_rendus(dossier / "cr.zip", {s.seance_ref for s in voulus.values()})
    periodes = _reporter(periodes, comptes_rendus, aujourdhui)
    preparer_dossier = partial(_dossier, tous=tous, comptes_rendus=comptes_rendus, acteurs=acteurs)

    if options.a_blanc:
        if options.mode == "normal":
            periodes = _montrer_tri(periodes)
        _montrer(periodes, preparer_dossier)
        return

    sauver = partial(enregistrer, etat, chemin)
    abandons, depense = len(etat.abandons), sum(etat.depenses.values())
    erreur_tri = None
    if options.mode == "normal":
        connus = {*etat.en_cours, *etat.terminees, *etat.abandons}
        periodes, erreur_tri = _trier(periodes, connus, etat, tous, preparer_dossier, acteurs, creer_client, sauver, maintenant)
    nouveaux = _inscrire(periodes, etat)
    etat.groupes |= {
        g.organe_ref: {"nom": g.nom, "sigle": g.sigle, "couleur": g.couleur} for g in acteurs.groupes.values()
    }
    sauver()
    preparation = _preparer(etat, voulus, preparer_dossier)
    trouves = sum(preparation.dossiers[uid].passage.trouve for uid in nouveaux if uid in preparation.dossiers)
    publiees: dict[str, dict] = {}
    try:
        erreur = _rediger(etat, preparation, acteurs, creer_client, sauver, maintenant, attendre, DELAIS[options.mode])
        publiees = _publier(etat, preparation, depot, maintenant, sauver, complements, votes)
        if erreur is not None:
            raise erreur
        if erreur_tri is not None:
            raise erreur_tri
        if preparation.erreurs:
            raise ErreurPreparation(f"Scrutin(s) à examiner : {', '.join(preparation.erreurs)}.")
    finally:
        journal.info(
            "Bilan : %d scrutin(s) choisi(s), %d débat(s) trouvé(s), %d fiche(s) déposée(s) dont %d à vérifier, "
            "%d fiche(s) en attente d'un scrutin absent, %d erreur(s) de préparation, %d abandon(s), "
            "coût %.4f $, cumul du mois %.4f $ sur %.2f $.",
            len(nouveaux),
            trouves,
            len(publiees),
            sum(f["a_verifier"] for f in publiees.values()),
            len(preparation.absents),
            len(preparation.erreurs),
            len(etat.abandons) - abandons,
            sum(etat.depenses.values()) - depense,
            etat.depenses.get(mois(maintenant()), 0.0),
            plafond(mois(maintenant())),
        )


def _essayer_pcloud(depot: Depot, instant: datetime) -> None:
    nom = f"essai-{horodatage(instant)}.json"
    depot.deposer(nom, en_json({"message": "Essai de dépôt réussi."}))
    journal.info("Fichier %s déposé sur pCloud.", nom)


# --- Tirage -----------------------------------------------------------------


def _tirer(
    options: argparse.Namespace, etat: Etat, tous: list[Scrutin], aujourdhui: date, complete: date
) -> dict[str, list[Scrutin]]:
    """Scrutins de chaque période jamais traitée : tirés au hasard en mode test, tous ceux du jour sinon."""
    deja = set(etat.periodes)
    if options.mode == "test":
        periodes = periodes_test(tous, aujourdhui, deja)
        # Seules les clés de semaine (« 2026-S51 ») viennent du mode test. Les semaines récentes passent d'abord.
        reste = max(0, MAXIMUM_TEST - sum(len(uids) for cle, uids in etat.periodes.items() if "-S" in cle))
        periodes = {cle: periodes[cle] for cle in sorted(periodes, reverse=True)[:reste]}
    else:
        if etat.date_activation is None:
            etat.date_activation = (options.depuis or aujourdhui).isoformat()
        debut = options.depuis or date.fromisoformat(etat.date_activation)
        periodes = periodes_normales(tous, debut, complete, deja)
        return {cle: sorted(periodes[cle], key=lambda s: s.uid) for cle in sorted(periodes)}  # le tri vient ensuite
    strategie = SelectionAleatoire()
    return {cle: strategie.choisir(cle, periodes[cle], PAR_SEMAINE_TEST) for cle in sorted(periodes)}


def _reporter(
    periodes: dict[str, list[Scrutin]], comptes_rendus: dict[str, list[Parole]], aujourdhui: date
) -> dict[str, list[Scrutin]]:
    """Retire les périodes dont un compte rendu récent manque : il peut encore être publié."""
    gardees = {}
    for cle, choisis in periodes.items():
        attendus = [
            s.uid
            for s in choisis
            if not comptes_rendus.get(s.seance_ref) and aujourdhui - s.date < ATTENTE_COMPTE_RENDU
        ]
        if attendus:
            journal.info("Période %s reportée : compte rendu pas encore publié pour %s.", cle, ", ".join(attendus))
        else:
            gardees[cle] = choisis
    return gardees


def _montrer_tri(periodes: dict[str, list[Scrutin]]) -> dict[str, list[Scrutin]]:
    """Essai à blanc : seuls les votes pris d'office sont connus sans interroger l'IA."""
    gardees = {}
    for cle, scrutins in periodes.items():
        office = tri.d_office(scrutins)
        gardees[cle] = [s for s in scrutins if s.uid in office]
        journal.info("%s : %d vote(s) pris d'office, %d à noter.", cle, len(office), len(_a_noter(scrutins)))
    return gardees


def _a_noter(scrutins: list[Scrutin]) -> list[Scrutin]:
    return [s for s in scrutins if tri.raison_d_office(s) is None]


def _trier(
    periodes: dict[str, list[Scrutin]], connus: set[str], etat: Etat, tous: list[Scrutin], preparer_dossier: Callable[[Scrutin], Dossier],
    acteurs: Acteurs, creer_client, sauver, maintenant,
) -> tuple[dict[str, list[Scrutin]], Exception | None]:
    """Votes gardés de chaque journée. Une journée impossible à trier reste à faire, et l'erreur est renvoyée."""
    groupes = list(acteurs.groupes.values())
    gardees, erreur, client = {}, None, None
    retenus = [s for s in tous if s.uid in etat.publies or s.uid in etat.en_cours]

    def payer(montant: float) -> None:
        cle = mois(maintenant())
        etat.depenses[cle] = etat.depenses.get(cle, 0.0) + montant
        sauver()

    for cle, scrutins in periodes.items():
        try:
            prepares = {s.uid: preparer_dossier(s) for s in scrutins if s.uid not in connus}
            muets = {uid for uid, d in prepares.items() if not tri.explique(d.passage.texte)}
            if muets:
                journal.info("%s : %d vote(s) sans débat qui les explique, écarté(s) : %s.", cle, len(muets), ", ".join(sorted(muets)))
            expliques = [s for s in scrutins if s.uid not in muets]
            raisons = tri.d_office(expliques, retenus)
            a_noter = [s for s in _a_noter(expliques) if s.uid in prepares]
            dossiers = {s.uid: prepares[s.uid] for s in a_noter}
            if a_noter:
                lois = {uid: d.loi[1] for uid, d in dossiers.items()}
                debats = {uid: d.passage.texte for uid, d in dossiers.items()}
                deja = _deja_expliques(etat, dossiers.values())
                prevu = tri.cout_maximal(tri.message_tri(a_noter, lois, debats, deja))
                if etat.depenses.get(mois(maintenant()), 0.0) + prevu > plafond(mois(maintenant())):
                    journal.warning("Plafond de %.2f $ par mois : le tri du %s attendra.", plafond(mois(maintenant())), cle)
                    continue
                client = client or creer_client()
                raisons |= tri.trier(
                    client, a_noter, lois, debats, lambda texte: bool(noms_dans(texte, groupes)), payer, deja,
                )
        except Exception as e:
            journal.error("Tri du %s impossible, à reprendre plus tard (%s : %s).", cle, type(e).__name__, e)
            erreur = erreur or e
            continue
        raisons = tri.limiter(raisons, {uid: prepares[uid].loi[0] if uid in prepares else uid for uid in raisons})
        gardees[cle] = [s for s in scrutins if s.uid in raisons]
        retenus += gardees[cle]
        etat.raisons |= {uid: r for uid, r in raisons.items() if uid not in connus and r}
        journal.info("%s : %d vote(s) gardé(s) sur %d.", cle, len(gardees[cle]), len(scrutins))
    return gardees, erreur


def _deja_expliques(etat: Etat, dossiers: Iterable[Dossier]) -> dict[str, list[str]]:
    """Titres récents des mêmes lois, lus dans le nom de leurs fichiers, pour ne pas reposer la même question."""
    resultat: dict[str, list[str]] = {}
    for ref, titre, jour in sorted({(*d.loi, d.scrutin.date) for d in dossiers}):
        for uid, p in sorted(etat.publies.items()):
            nom = p["fichier"].split("_")
            if p["loi_id"] == ref and len(nom) == 3 and abs(jour - date.fromisoformat(p["date"])) < tri.REDITE:
                titres = resultat.setdefault(titre, [])
                if (lisible := nom[1].replace("-", " ")) not in titres:
                    titres.append(lisible)
    return resultat


def _inscrire(periodes: dict[str, list[Scrutin]], etat: Etat) -> list[str]:
    """Ajoute à l'état les périodes et les fiches à faire ; renvoie les uid réellement nouveaux."""
    connus = {*etat.en_cours, *etat.terminees, *etat.abandons}
    nouveaux = []
    for cle, choisis in periodes.items():
        etat.periodes[cle] = [s.uid for s in choisis]
        nouveaux += [s.uid for s in choisis if s.uid not in connus]
    for uid in nouveaux:
        etat.en_cours[uid] = {"etape": "a_rediger", "fiche": None, "motifs": [], "echecs": 0}
    return nouveaux


def _preparer(
    etat: Etat, voulus: dict[str, Scrutin], preparer_dossier: Callable[[Scrutin], Dossier]
) -> Preparation:
    """Prépare chaque fiche en cours ; celle dont le scrutin manque attend son retour dans les archives."""
    preparation = Preparation()
    for uid in etat.en_cours:
        if uid not in voulus:
            journal.warning("Scrutin %s absent des archives : sa fiche attend son retour.", uid)
            preparation.absents.append(uid)
            continue
        try:
            preparation.dossiers[uid] = preparer_dossier(voulus[uid])
        except Exception as e:
            preparation.ecarter(uid, e)
    return preparation


def _dossier(
    s: Scrutin, tous: list[Scrutin], comptes_rendus: dict[str, list[Parole]], acteurs: Acteurs
) -> Dossier:
    paroles = comptes_rendus.get(s.seance_ref)
    if paroles:
        passage = extraire_passage(s, paroles, [t for t in tous if t.seance_ref == s.seance_ref], acteurs)
    else:
        journal.warning("Scrutin %s : compte rendu introuvable, fiche sans débat.", s.uid)
        passage = Passage("", False)
    return Dossier(s, rattacher(s, tous), passage)


def _montrer(periodes: dict[str, list[Scrutin]], preparer_dossier: Callable[[Scrutin], Dossier]) -> None:
    """Essai à blanc : affiche ce qui serait envoyé à Claude."""
    dossiers = [(cle, preparer_dossier(s)) for cle, choisis in periodes.items() for s in choisis]
    for cle, d in dossiers:
        s = d.scrutin
        journal.info("%s | %s | %s | %s", cle, s.uid, s.date.isoformat(), s.titre)
        journal.info("    Loi : %s (%s)", d.loi[1], d.loi[0])
        debut = " / ".join(d.passage.texte[:DEBUT_PASSAGE].splitlines())
        journal.info("    Débat, %d caractères : %s", len(d.passage.texte), debut or "non trouvé")
    journal.info(
        "Essai à blanc : %d scrutin(s) sur %d période(s), %d débat(s) trouvé(s). Rien n'est envoyé ni enregistré.",
        len(dossiers), len(periodes), sum(d.passage.trouve for _, d in dossiers),
    )


# --- Rédaction et dépôt -----------------------------------------------------


def _requete(d: Dossier, groupes: list[Groupe], entree: dict) -> Requete:
    """Demande à envoyer à Claude pour l'étape en cours d'une fiche."""
    etape = entree["etape"]
    if etape.startswith("a_relire"):
        return *prompt_relecture(d.scrutin, d.passage, entree["fiche"]), SCHEMA_RELECTURE
    if etape == "a_rediger":
        demande = prompt_redaction(d.scrutin, d.loi[1], d.passage, groupes)
    else:
        demande = prompt_correction(d.scrutin, d.loi[1], d.passage, groupes, entree["fiche"], entree["motifs"])
    entree["debat_envoye"] = d.passage.trouve  # les archives peuvent changer avant la réponse ou le dépôt
    return *demande, SCHEMA_FICHE


def _rediger(
    etat: Etat, preparation: Preparation, acteurs: Acteurs, creer_client, sauver, maintenant, attendre,
    delai: timedelta,
) -> Exception | None:
    """Fait avancer les fiches. Une erreur est renvoyée, pour déposer d'abord les fiches prêtes."""
    dossiers = preparation.dossiers
    if etat.lot is None and all(e["etape"] == "prete" or uid not in dossiers for uid, e in etat.en_cours.items()):
        return None  # rien à demander à Claude : la clé n'est pas exigée
    groupes = sorted(acteurs.groupes.values(), key=lambda g: g.sigle)

    def preparer(uid: str, entree: dict) -> Requete | None:
        if uid not in dossiers:
            return None
        try:
            return _requete(dossiers[uid], groupes, entree)
        except Exception as e:
            preparation.ecarter(uid, e)
            return None

    try:
        avancer(
            creer_client(), etat, preparer, partial(controler, groupes=groupes), partial(noms_cites, groupes=groupes),
            sauver, maintenant, attendre, delai,
        )
    except Exception as e:
        journal.error("Rédaction interrompue (%s : %s). Les fiches déjà prêtes sont déposées.", type(e).__name__, e)
        return e
    return None


@dataclass
class Complements:
    """Fichiers à déposer en plus des fiches, et ce que l'index doit en dire pour chaque scrutin."""

    fichiers: dict[str, bytes] = field(default_factory=dict)
    ajouts: dict[str, dict] = field(default_factory=dict)


def _complements(dossier: Path, tous: list[Scrutin], publies: dict[str, dict]) -> Complements:
    """Votes des députés et comptes rendus qui manquent aux scrutins publiés.

    En cas d'échec, les fiches partent sans eux et l'exécution suivante réessaie.
    """
    resultat = Complements()
    for nom, preparer in (("votes des députés", _ajouter_votes), ("comptes rendus des séances", _ajouter_seances)):
        partiel = Complements()
        try:
            preparer(partiel, dossier, tous, publies)
        except Exception as e:
            journal.error("Ajout impossible, à reprendre plus tard : %s (%s : %s).", nom, type(e).__name__, e)
            continue
        resultat.fichiers |= partiel.fichiers
        for uid, ajout in partiel.ajouts.items():
            resultat.ajouts.setdefault(uid, {}).update(ajout)
    return resultat


def _votes_deputes(dossier: Path, scrutins: list[Scrutin]) -> dict[str, list[dict]]:
    """Vote de chaque député, à joindre aux fiches. En cas d'échec, elles partent sans, et `_ajouter_votes` complète."""
    if not scrutins:
        return {}
    try:
        votes = lire_votes(dossier / "scrutins.zip", {s.uid for s in scrutins})
        deputes = lire_deputes(dossier / "amo.zip")
        return {s.uid: lignes_votes(s.date, votes[s.uid], deputes) for s in scrutins}
    except Exception as e:
        journal.error("Fiches déposées sans les votes des députés (%s : %s).", type(e).__name__, e)
        return {}


def _ajouter_votes(sortie: Complements, dossier: Path, tous: list[Scrutin], publies: dict[str, dict]) -> None:
    scrutins = [s for s in tous if s.uid in publies and "votes" not in publies[s.uid]]
    if not scrutins:
        return
    votes = lire_votes(dossier / "scrutins.zip", {s.uid for s in scrutins})
    deputes = lire_deputes(dossier / "amo.zip")
    for s in scrutins:
        nom, contenu = fichier_votes(s.uid, s.date, votes[s.uid], deputes)
        sortie.fichiers[nom] = contenu
        sortie.ajouts[s.uid] = {"votes": nom}


def _ajouter_seances(sortie: Complements, dossier: Path, tous: list[Scrutin], publies: dict[str, dict]) -> None:
    """Un fichier par séance, partagé par ses scrutins, et la place du débat de chacun."""
    scrutins = [s for s in tous if s.uid in publies and "seance" not in publies[s.uid]]
    if not scrutins:
        return
    comptes_rendus = lire_comptes_rendus(dossier / "cr.zip", {s.seance_ref for s in scrutins})
    acteurs = lire_acteurs(dossier / "amo.zip")
    for s in scrutins:
        paroles = comptes_rendus.get(s.seance_ref)
        if not paroles:
            continue  # pas encore publié
        nom, contenu = fichier_seance(s.seance_ref, s.date, paroles, acteurs)
        if nom not in {p.get("seance") for p in publies.values()}:
            sortie.fichiers[nom] = contenu
        debat = bornes(s, paroles, [t for t in tous if t.seance_ref == s.seance_ref])
        sortie.ajouts[s.uid] = {"seance": nom} | ({"debat": list(debat)} if debat else {})


def _publier(
    etat: Etat, preparation: Preparation, depot: Depot, maintenant, sauver, complements: Callable[[dict], Complements],
    votes: Callable[[list[Scrutin]], dict[str, list[dict]]],
) -> dict[str, dict]:
    """Dépose les fiches prêtes, les groupes s'ils ont changé, puis l'index ; renvoie les fiches déposées.

    L'état ne change qu'après le dépôt de l'index : en cas d'échec, tout repart à l'exécution suivante.
    """
    finies, fichiers = {}, []
    publies, refs = dict(etat.publies), set(etat.groupes_publies)
    a_deposer = pretes(etat)
    deputes = votes([preparation.dossiers[uid].scrutin for uid in a_deposer if uid in preparation.dossiers])
    for uid, f in a_deposer.items():
        d = preparation.dossiers.get(uid)
        if d is None:
            continue
        debat_trouve = etat.en_cours[uid].get("debat_trouve", d.passage.trouve)
        try:
            nom, contenu = fichier_scrutin(
                d.scrutin, d.loi, f["fiche"], debat_trouve, f["a_verifier"], etat.raisons.get(uid, ""), deputes.get(uid),
            )
        except Exception as e:
            preparation.ecarter(uid, e)
            continue
        finies[uid] = f
        fichiers.append((nom, contenu))
        refs |= {g.organe_ref for g in d.scrutin.groupes}
        publies[uid] = {
            "loi_id": d.loi[0], "loi_titre": d.loi[1], "date": d.scrutin.date.isoformat(), "fichier": nom,
            "categorie": f["fiche"]["categorie"],
        } | ({"votes": nom} if uid in deputes else {})
    ajoutes = complements(publies)
    if not finies and not ajoutes.ajouts:
        return {}
    fichiers += ajoutes.fichiers.items()
    publies |= {uid: {**publies[uid], **ajout} for uid, ajout in ajoutes.ajouts.items()}
    nom_groupes = etat.fichier_groupes
    if finies or nom_groupes is None:
        connus = [Groupe(organe_ref=ref, **g) for ref, g in etat.groupes.items()]
        nom_groupes, contenu = fichier_groupes(connus, refs)
        if nom_groupes != etat.fichier_groupes:
            fichiers.append((nom_groupes, contenu))
    depot.deposer_lot(fichiers)
    depot.deposer(*fichier_index(publies, nom_groupes, maintenant()))

    etat.publies, etat.groupes_publies, etat.fichier_groupes = publies, sorted(refs), nom_groupes
    for uid, f in finies.items():
        if f["a_verifier"]:
            etat.remarques[uid] = etat.en_cours[uid]["motifs"]
            journal.info("%s à vérifier : %s", uid, " | ".join(etat.remarques[uid]))
        del etat.en_cours[uid]
        etat.terminees.append(uid)
        etat.raisons.pop(uid, None)
    sauver()
    return finies


# --- Ligne de commande ------------------------------------------------------


def _date(texte: str) -> date | None:
    return date.fromisoformat(texte) if texte else None


def lire_options(arguments: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(prog="siege578.cli", description="Prépare les fiches de votes.")
    parser.add_argument("--mode", required=True, choices=("test", "normal", "details", "essai-pcloud"))
    parser.add_argument("--depuis", type=_date, metavar="AAAA-MM-JJ", help="premier jour traité, en mode normal")
    parser.add_argument("--a-blanc", action="store_true", help="montre le tirage, sans appel ni écriture d'état")
    parser.add_argument("--racine", type=Path, default=RACINE, help="dossier qui contient donnees/ et archives/")
    parser.add_argument("--archives", type=Path, help="archives déjà téléchargées, pour un essai local")
    options = parser.parse_args(arguments)
    if options.a_blanc and options.mode in ("essai-pcloud", "details"):
        parser.error(f"--a-blanc ne dépose rien : il ne va pas avec le mode {options.mode}.")
    return options


def _secret(nom: str) -> str:
    valeur = os.environ.get(nom, "").strip()
    if not valeur:
        raise ErreurConfiguration(f"Le secret {nom} manque dans les variables d'environnement.")
    return valeur


def _creer_client() -> anthropic.Anthropic:
    return anthropic.Anthropic(api_key=_secret("ANTHROPIC_API_KEY"))


def _creer_depot() -> Depot:
    lien = _secret("PCLOUD_LIEN_DEPOT")
    try:
        return DepotPcloud(lien)
    except ErreurDepot as e:
        raise ErreurConfiguration(f"Secret PCLOUD_LIEN_DEPOT inutilisable. {e}") from None


def _archives(options: argparse.Namespace) -> Path:
    """Dossier des archives, téléchargées sauf si `--archives` les fournit déjà."""
    dossier = options.archives or options.racine / "archives"
    if options.archives is None or not all((dossier / nom).is_file() for nom in ARCHIVES):
        journal.info("Téléchargement des archives de l'Assemblée nationale.")
        telecharger(dossier)
    return dossier


def main(arguments: list[str] | None = None) -> int:
    options = lire_options(arguments)
    logging.basicConfig(level=logging.INFO, stream=sys.stdout, format="%(levelname)s %(message)s")
    logging.getLogger("httpx2").setLevel(logging.WARNING)
    try:
        executer(
            options,
            creer_client=_creer_client,
            creer_depot=_creer_depot,
            maintenant=lambda: datetime.now(timezone.utc),
            attendre=time.sleep,
            archives=partial(_archives, options),
        )
    except ErreurConfiguration as e:
        journal.error("%s", e)
        return 2
    except Exception as e:
        # Lignes de code seulement : les exceptions enchaînées pourraient citer une requête.
        journal.error("%s : %s\n%s", type(e).__name__, e, "".join(traceback.format_tb(e.__traceback__)))
        return 1
    return 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
