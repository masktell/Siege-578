"""Enchaînement complet : choix des lois, historique, page écrite par Claude, dépôt sur pCloud."""
from __future__ import annotations

import argparse
import logging
import os
import subprocess
import sys
import time
import traceback
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from functools import partial
from pathlib import Path

import anthropic

from .amendements import Amendement, lire_amendements
from .budget import PLAFOND, PLAFOND_JOUR, jour as cle_du_jour, mois
from .dossiers import ATTENTE, DEFINITIF, DossierLegislatif, lire_dossiers, porte_sur_tout_le_texte, sort_du_texte
from .etat import Etat, charger, enregistrer
from .fiches import controler, nettoyer, noms_cites, prompt_correction, prompt_redaction
from .historique import Historique, Pages, assembler, seances
from .lots import Requete, avancer, limite_de_depenses, manque_de_credits, pretes
from .modeles import Acteurs, Depute, Groupe, Scrutin
from .noms import normaliser
from .partis import successeurs
from .pcloud import Depot, DepotPcloud, ErreurDepot
from .publication import (
    en_json, fichier_debat, fichier_groupes, fichier_index, fichier_scrutin, fichier_texte, horodatage, lignes_votes,
)
from .sources import (
    ARCHIVES, ErreurSource, SiteEnMaintenance, lire_acteurs, lire_comptes_rendus, lire_deputes, lire_scrutins, lire_tous_les_votes, lire_votes,
    noms_des_comptes_rendus, telecharger,
)
from .transcriptions import COMMISSION, Annuaire
from .videos import adresses_videos

DELAI = timedelta(hours=5)  # un lot plus long est repris à l'exécution suivante
RAPPEL_MAINTENANCE = timedelta(hours=24)  # un site fermé plus longtemps met l'exécution en erreur, une fois par jour
RACINE = Path(__file__).resolve().parents[2]

journal = logging.getLogger(__name__)


class ErreurConfiguration(Exception):
    """Un secret manque ou est inutilisable."""


class ErreurPreparation(Exception):
    """Au moins un vote n'a pas pu être préparé ; les autres ont été traités."""


@dataclass(frozen=True)
class Dossier:
    """Tout ce qu'il faut pour écrire puis publier la page d'un vote."""

    scrutin: Scrutin
    loi: tuple[str, str]
    historique: Historique


@dataclass
class Preparation:
    """Dossiers utilisables dans cette exécution, et votes laissés de côté à leur étape."""

    dossiers: dict[str, Dossier] = field(default_factory=dict)
    erreurs: list[str] = field(default_factory=list)

    def ecarter(self, uid: str, erreur: Exception) -> None:
        journal.error(
            "Scrutin %s écarté, préparation impossible (%s : %s).\n%s",
            uid, type(erreur).__name__, erreur, "".join(traceback.format_tb(erreur.__traceback__)),
        )
        self.dossiers.pop(uid, None)
        self.erreurs.append(uid)


@dataclass(frozen=True)
class Personnes:
    acteurs: Acteurs
    deputes: dict[str, Depute]

    @property
    def groupes(self) -> list[Groupe]:
        return sorted(self.acteurs.groupes.values(), key=lambda g: g.sigle)

    @property
    def noms(self) -> frozenset[str]:
        return frozenset(normaliser(d.nom) for d in self.deputes.values())

    @property
    def annuaire(self) -> Annuaire:
        return Annuaire(self.deputes, self.acteurs.groupes)


# --- Enchaînement -----------------------------------------------------------


def executer(
    options: argparse.Namespace,
    creer_client: Callable[[], anthropic.Anthropic],
    creer_depot: Callable[[], Depot],
    maintenant: Callable[[], datetime],
    attendre: Callable[[float], None],
    archives: Callable[[], Path],
    pages: Pages,
    amendements: Callable[[set[str], Acteurs], dict[str, list[Amendement]]] = lire_amendements,
    abriter: Callable[[], None] = lambda: None,
) -> None:
    """Une exécution complète. `maintenant` donne l'heure en UTC ; `abriter` envoie l'état sur GitHub."""
    if options.mode == "essai-pcloud":
        _essayer_pcloud(creer_depot(), maintenant())
        return
    chemin = options.racine / "donnees" / "etat.json"
    etat = charger(chemin)
    depot = None if options.a_blanc else creer_depot()  # un lien inutilisable arrête tout avant la dépense

    try:
        dossier = archives()
    except SiteEnMaintenance:
        if options.a_blanc or _maintenance_a_signaler(etat, chemin, maintenant()):
            raise
        return
    etat.maintenance = None
    tous = lire_scrutins(dossier / "scrutins.zip")
    if not tous:
        raise ErreurSource("L'archive des scrutins est vide.")
    if etat.date_activation is None:
        etat.date_activation = (options.depuis or maintenant().date()).isoformat()
    debut = options.depuis or date.fromisoformat(etat.date_activation)
    connus = {*etat.en_cours, *etat.publies, *etat.abandons}
    candidats = [s for s in tous if porte_sur_tout_le_texte(s) and s.date >= debut and s.uid not in connus and s.dossier_ref]
    reprises = [s for s in tous if s.uid in etat.en_cours]
    lois = lire_dossiers(dossier / "dossiers.zip", {s.dossier_ref for s in candidats + reprises if s.dossier_ref})

    retenus = _choisir(candidats, lois, pages)
    voulus = {s.uid: s for s in reprises + retenus}
    comptes_rendus = lire_comptes_rendus(
        dossier / "cr.zip", set().union(*(seances(s, lois[s.dossier_ref]) for s in voulus.values() if s.dossier_ref in lois))
    )
    for s in [s for s in retenus if not comptes_rendus.get(s.seance_ref)]:
        journal.info("Scrutin %s reporté : compte rendu de la séance pas encore publié.", s.uid)
        retenus.remove(s)
        del voulus[s.uid]
    personnes = Personnes(lire_acteurs(dossier / "amo.zip"), lire_deputes(dossier / "amo.zip"))
    if not options.a_blanc:
        for s in retenus:
            etat.en_cours[s.uid] = {"etape": "a_rediger", "fiche": None, "motifs": [], "echecs": 0}
        etat.groupes |= {g.organe_ref: {"nom": g.nom, "sigle": g.sigle, "couleur": g.couleur} for g in personnes.groupes}
    a_preparer = [voulus[uid] for uid in (voulus if options.a_blanc else etat.en_cours) if uid in voulus]
    preparation = _preparer(a_preparer, lois, comptes_rendus, personnes, pages, amendements)
    if options.a_blanc:
        _montrer(preparation)
        return

    sauver = partial(enregistrer, etat, chemin)
    abandons, depense = len(etat.abandons), sum(etat.depenses.values())
    sauver()
    publiees: dict[str, dict] = {}
    try:
        erreur, blocage = _rediger(etat, preparation, personnes, creer_client, sauver, maintenant, attendre, abriter)
        alerte = _alerte(etat, erreur, blocage, sum(etat.depenses.values()) > depense, maintenant().date())
        publiees = _publier(etat, preparation, personnes, dossier, depot, maintenant, sauver, pages, alerte)
        _signaler(etat, alerte, depot, maintenant, sauver)
        if erreur is not None:
            raise erreur
        if preparation.erreurs:
            raise ErreurPreparation(f"Scrutin(s) à examiner : {', '.join(preparation.erreurs)}.")
    finally:
        journal.info(
            "Bilan : %d loi(s) retenue(s), %d page(s) déposée(s) dont %d à vérifier, %d erreur(s) de préparation, %d abandon(s), "
            "coût %.4f $, cumul du jour %.4f $ sur %.2f $, cumul du mois %.4f $ sur %.2f $.",
            len(retenus),
            len(publiees),
            sum(f["a_verifier"] for f in publiees.values()),
            len(preparation.erreurs),
            len(etat.abandons) - abandons,
            sum(etat.depenses.values()) - depense,
            etat.depenses_jour.get(cle_du_jour(maintenant()), 0.0),
            PLAFOND_JOUR,
            etat.depenses.get(mois(maintenant()), 0.0),
            PLAFOND,
        )


def _essayer_pcloud(depot: Depot, instant: datetime) -> None:
    nom = f"essai-{horodatage(instant)}.json"
    depot.deposer(nom, en_json({"message": "Essai de dépôt réussi."}))
    journal.info("Fichier %s déposé sur pCloud.", nom)


# --- Choix ------------------------------------------------------------------


def _choisir(candidats: list[Scrutin], lois: dict[str, DossierLegislatif], pages: Pages) -> list[Scrutin]:
    """Votes qui ont fixé pour de bon le sort d'un texte, le dernier seulement pour chaque texte.

    Les autres sont revus à chaque exécution : leur sort peut être connu plus tard.
    """
    retenus: dict[str, Scrutin] = {}
    for s in sorted(candidats, key=lambda s: (s.date, s.numero)):
        d = lois.get(s.dossier_ref)
        if d is None:
            journal.info("Scrutin %s en attente : son dossier n'est pas encore publié.", s.uid)
            continue
        try:
            verdict = sort_du_texte(s, d, pages.senat_a_adopte)
        except Exception as e:  # une page illisible aujourd'hui le sera peut-être demain
            journal.warning("Scrutin %s : vérification impossible au Sénat (%s).", s.uid, type(e).__name__)
            verdict = ATTENTE
        if verdict == DEFINITIF:
            retenus[s.dossier_ref] = s
        elif verdict == ATTENTE:
            journal.info("Scrutin %s en attente, sort du texte pas encore connu : %s", s.uid, s.titre)
    return list(retenus.values())


def _preparer(
    scrutins: list[Scrutin], lois: dict[str, DossierLegislatif], comptes_rendus, personnes: Personnes, pages: Pages, amendements,
) -> Preparation:
    preparation = Preparation()
    if not scrutins:
        return preparation
    annuaire = personnes.annuaire
    deposes = amendements({s.dossier_ref for s in scrutins}, personnes.acteurs)
    for s in scrutins:
        try:
            d = lois[s.dossier_ref]
            historique = assembler(s, d, comptes_rendus, deposes[s.dossier_ref], personnes.acteurs, annuaire, pages)
            preparation.dossiers[s.uid] = Dossier(s, (d.ref, d.titre), historique)
            journal.info("%s : %d caractères, %d débat(s). %s", s.uid, len(historique.source), len(historique.transcriptions), d.titre)
        except Exception as e:
            preparation.ecarter(s.uid, e)
    return preparation


def _montrer(preparation: Preparation) -> None:
    """Essai à blanc : les votes retenus, et ce que l'IA lirait."""
    for d in preparation.dossiers.values():
        journal.info("%s | %s | %s", d.scrutin.uid, d.scrutin.date.isoformat(), d.scrutin.titre)
        for t in d.historique.transcriptions:
            journal.info("    %s | %s | %d paroles", t.jour.isoformat(), t.titre, len(t.paroles))
    journal.info(
        "Essai à blanc : %d loi(s), %d caractères à lire. Rien n'est envoyé ni enregistré.",
        len(preparation.dossiers), sum(len(d.historique.source) for d in preparation.dossiers.values()),
    )


# --- Rédaction et dépôt -----------------------------------------------------


def _rediger(
    etat: Etat, preparation: Preparation, personnes: Personnes, creer_client, sauver, maintenant, attendre, abriter,
) -> tuple[Exception | None, str | None]:
    """Fait avancer les pages. Une erreur est renvoyée, pour déposer d'abord les pages prêtes.

    Le texte nomme le plafond qui fait attendre des pages : « plafond » (du mois) ou « plafond_jour ».
    """
    dossiers = preparation.dossiers
    if etat.lot is None and all(e["etape"] == "prete" or uid not in dossiers for uid, e in etat.en_cours.items()):
        return None, None  # rien à demander à Claude : la clé n'est pas exigée
    groupes, noms = personnes.groupes, personnes.noms
    blocages: list[str] = []

    def preparer(uid: str, entree: dict) -> Requete | None:
        d = dossiers.get(uid)
        if d is None:
            return None
        if entree["etape"] == "a_rediger":
            return prompt_redaction(d.scrutin, d.historique.source, groupes)
        return prompt_correction(d.scrutin, entree["fiche"], entree["motifs"])

    try:
        avancer(
            creer_client(), etat, preparer, partial(controler, groupes=groupes, deputes=noms),
            partial(noms_cites, groupes=groupes, deputes=noms), sauver, maintenant, attendre, DELAI, abriter,
            blocages.append,
        )
    except Exception as e:
        if limite_de_depenses(e):
            journal.warning("Limite de dépenses de la Console Claude atteinte : les lois en attente seront préparées dès qu'elle sera levée.")
            return None, "plafond"
        if manque_de_credits(e):
            journal.error("Crédits Claude épuisés : les lois en attente seront préparées à la première exécution après la recharge.")
        journal.error("Rédaction interrompue (%s : %s). Les pages déjà prêtes sont déposées.", type(e).__name__, e)
        return e, None
    return None, blocages[-1] if blocages else None


def _maintenance_a_signaler(etat: Etat, chemin: Path, heure: datetime) -> bool:
    """Note la maintenance du site de l'Assemblée. Vrai toutes les 24 heures : l'exécution finit alors en erreur."""
    if etat.maintenance is None:
        etat.maintenance = {"depuis": heure.isoformat(), "signalee": heure.isoformat()}
    signaler = heure - datetime.fromisoformat(etat.maintenance["signalee"]) >= RAPPEL_MAINTENANCE
    if signaler:
        etat.maintenance["signalee"] = heure.isoformat()
    enregistrer(etat, chemin)
    journal.warning("Site de l'Assemblée nationale en maintenance depuis le %s : nouvel essai au prochain passage.", etat.maintenance["depuis"])
    return signaler


def _alerte(etat: Etat, erreur: Exception | None, blocage: str | None, paye: bool, jour: date) -> dict | None:
    """Alerte à montrer dans l'application après cette exécution.

    Elle ne part que si Claude a de nouveau accepté du travail, ou si aucune loi n'attend plus. À un plafond,
    rien ne prouve que les crédits sont revenus : une alerte de crédits reste donc en place.
    """
    actuelle = etat.alerte["type"] if etat.alerte else None
    if manque_de_credits(erreur):
        return etat.alerte if actuelle == "credits" else {"type": "credits", "depuis": jour.isoformat()}
    if blocage and (paye or actuelle != "credits"):
        # L'application calcule la reprise depuis cette date : elle reste dans le mois, ou le jour, du blocage.
        if blocage == actuelle == "plafond" and etat.alerte["depuis"][:7] == f"{jour:%Y-%m}":
            return etat.alerte
        return {"type": blocage, "depuis": jour.isoformat()}
    en_attente = any(e["etape"] != "prete" for e in etat.en_cours.values())
    if erreur is None and (paye or etat.lot is not None or not en_attente):
        return None
    return etat.alerte


def _signaler(etat: Etat, alerte: dict | None, depot: Depot, maintenant, sauver) -> None:
    """Redépose l'index quand l'alerte a changé sans qu'aucune page ne soit publiée."""
    if alerte == etat.alerte or etat.fichier_groupes is None:  # sans groupes, l'application n'a encore rien à lire
        return
    depot.deposer(*fichier_index(etat.publies, etat.fichier_groupes, maintenant(), alerte))
    etat.alerte = alerte
    sauver()


def _publier(
    etat: Etat, preparation: Preparation, personnes: Personnes, dossier: Path, depot: Depot, maintenant, sauver, pages: Pages,
    alerte: dict | None,
) -> dict[str, dict]:
    """Dépose les pages prêtes avec le texte et les débats, les groupes s'ils ont changé, puis l'index.

    L'état ne change qu'après le dépôt de l'index : en cas d'échec, tout repart à l'exécution suivante.
    """
    a_deposer = {uid: f for uid, f in pretes(etat).items() if uid in preparation.dossiers}
    if not a_deposer:
        return {}
    votes = lire_votes(dossier / "scrutins.zip", set(a_deposer))
    annuaire = personnes.annuaire
    en_seance = {t.cle for uid in a_deposer for t in preparation.dossiers[uid].historique.transcriptions if t.genre != COMMISSION}
    videos = adresses_videos(noms_des_comptes_rendus(dossier / "cr.zip", en_seance), pages)
    finies, fichiers = {}, []
    publies, refs = dict(etat.publies), set(etat.groupes_publies)
    for uid, f in a_deposer.items():
        d = preparation.dossiers[uid]
        s, h = d.scrutin, d.historique
        try:
            texte = fichier_texte(uid, s.date, d.loi[1], h.texte)
            debats = [
                fichier_debat(uid, i, t, personnes.acteurs, annuaire, videos.get(t.cle)) for i, t in enumerate(h.transcriptions, 1)
            ]
            liste = [
                {"titre": t.titre, "date": t.jour.isoformat(), "fichier": nom} for t, (nom, _) in zip(h.transcriptions, debats)
            ]
            nom, contenu = fichier_scrutin(
                s, d.loi, nettoyer(f["fiche"], personnes.groupes), f["a_verifier"], texte[0], liste,
                lignes_votes(s.date, votes[uid], personnes.deputes),
            )
        except Exception as e:
            preparation.ecarter(uid, e)
            continue
        finies[uid] = f
        fichiers += [(nom, contenu), texte, *debats]
        refs |= {g.organe_ref for g in s.groupes}
        refs |= {ref for ref, g in personnes.acteurs.groupes.items() if g.sigle}
        publies[uid] = {
            "loi_id": d.loi[0], "loi_titre": d.loi[1], "date": s.date.isoformat(), "fichier": nom,
            "categorie": f["fiche"]["categorie"],
        }
    if not finies:
        return {}
    nom_groupes, contenu = fichier_groupes(
        [Groupe(organe_ref=ref, **g) for ref, g in etat.groupes.items()], refs,
        successeurs(lire_tous_les_votes(dossier / "scrutins.zip"), personnes.deputes), set(personnes.acteurs.groupes),
    )
    if nom_groupes != etat.fichier_groupes:
        fichiers.append((nom_groupes, contenu))
    depot.deposer_lot(fichiers)
    depot.deposer(*fichier_index(publies, nom_groupes, maintenant(), alerte))

    etat.publies, etat.groupes_publies, etat.fichier_groupes = publies, sorted(refs), nom_groupes
    etat.alerte = alerte
    for uid, f in finies.items():
        if f["a_verifier"]:
            etat.remarques[uid] = etat.en_cours[uid]["motifs"]
            journal.info("%s à vérifier : %s", uid, " | ".join(etat.remarques[uid]))
        del etat.en_cours[uid]
    sauver()
    return finies


# --- Ligne de commande ------------------------------------------------------


def _date(texte: str) -> date | None:
    return date.fromisoformat(texte) if texte else None


def lire_options(arguments: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(prog="siege578.cli", description="Prépare les fiches de votes.")
    parser.add_argument("--mode", required=True, choices=("normal", "essai-pcloud"))
    parser.add_argument("--depuis", type=_date, metavar="AAAA-MM-JJ", help="premier jour traité, en mode normal")
    parser.add_argument("--a-blanc", action="store_true", help="montre les votes retenus, sans appel ni écriture d'état")
    parser.add_argument("--racine", type=Path, default=RACINE, help="dossier qui contient donnees/ et archives/")
    parser.add_argument("--archives", type=Path, help="archives déjà téléchargées, pour un essai local")
    options = parser.parse_args(arguments)
    if options.a_blanc and options.mode == "essai-pcloud":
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


def _abriter() -> None:
    """Envoie l'état sur GitHub. Une erreur ici empêche toute dépense."""
    if not os.environ.get("GITHUB_ACTIONS"):
        return  # essai local
    subprocess.run(["bash", str(RACINE / "outils" / "enregistrer-etat.sh")], check=True, timeout=300)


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
            pages=Pages(),
            abriter=_abriter,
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
