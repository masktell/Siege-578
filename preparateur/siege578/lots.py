"""Lots Claude : étapes des fiches, plafond mensuel et reprise après une coupure.

Règles qui évitent de payer deux fois :
- un seul lot à la fois, enregistré dans l'état dès sa création ;
- un lot enregistré est toujours attendu avant d'en créer un autre ;
- les résultats d'un lot, leur coût et la fin du lot sont enregistrés ensemble ;
- un lot perdu compte pour son coût maximal et met fin à l'exécution.
"""
from __future__ import annotations

import json
import logging
from collections.abc import Callable
from datetime import datetime, timedelta
from typing import Any

import anthropic

from .budget import cout, mois, plafond
from .etat import Etat
from .fiches import SCHEMA_FICHE, SCHEMA_RELECTURE

MODELE = "claude-sonnet-5-6"
MAX_TOKENS = 8000
EFFORT = "medium"
EFFORT_RELECTURE = "low"  # suffit pour repérer les erreurs, pour un coût moindre
PAUSE = 60  # secondes entre deux consultations d'un lot
ESSAIS = 2  # par étape
ABSENCES = 5  # consultations de suite en 404 avant de déclarer un lot perdu

Requete = tuple[str, str, dict]  # (système, message, schéma)

_SCHEMAS = {
    "a_rediger": SCHEMA_FICHE,
    "a_relire": SCHEMA_RELECTURE,
    "a_corriger": SCHEMA_FICHE,
    "a_relire_2": SCHEMA_RELECTURE,
}
_TYPES = {"object": dict, "array": list, "string": str, "boolean": bool, "integer": int}

journal = logging.getLogger(__name__)


class _LotPerdu(Exception):
    """Le lot n'est plus consultable."""


class _EchecTechnique(Exception):
    """Réponse absente ou inutilisable ; le message donne la raison."""


def pretes(etat: Etat) -> dict[str, dict]:
    """Fiches finies qui attendent d'être publiées : {uid: {"fiche", "a_verifier"}}."""
    return {
        uid: {"fiche": e["fiche"], "a_verifier": e["a_verifier"]}
        for uid, e in etat.en_cours.items()
        if e["etape"] == "prete"
    }


def avancer(
    client: anthropic.Anthropic,
    etat: Etat,
    preparer: Callable[[str, dict], Requete | None],
    controler: Callable[[dict], list[str]],
    noms_cites: Callable[[dict], list[str]],
    sauver: Callable[[], None],
    maintenant: Callable[[], datetime],
    attendre: Callable[[float], None],
    delai: timedelta,
) -> dict[str, dict]:
    """Fait avancer les fiches en cours, lot après lot, et renvoie toutes les fiches prêtes.

    S'arrête quand tout est prêt, au plafond du mois, après `delai` (pour l'ensemble des lots) ou si un lot
    est perdu. Une erreur de l'API (clé refusée, comptage ou création impossible) est propagée : l'état
    enregistré permet la reprise, et `pretes(etat)` donne les fiches déjà finies.

    `preparer` renvoie None pour laisser une fiche de côté : elle garde son étape.
    `controler` donne tous les défauts d'une fiche ; `noms_cites`, ceux qui interdisent de la publier.
    """
    limite = maintenant() + delai
    while True:
        if etat.lot is None and not _envoyer(client, etat, preparer, sauver, maintenant, limite):
            break
        try:
            resultats = _attendre_resultats(client, etat.lot["id"], maintenant, attendre, limite)
        except _LotPerdu:
            _compter_lot_perdu(etat, mois(maintenant()))
            sauver()
            break  # un nouveau lot pourrait se perdre aussi : l'exécution suivante retentera
        if resultats is None:
            break
        _appliquer(etat, resultats, controler, noms_cites, mois(maintenant()))
        sauver()
    return pretes(etat)


# --- Envoi ------------------------------------------------------------------


def _envoyer(client, etat: Etat, preparer, sauver, maintenant, limite: datetime) -> bool:
    """Crée et enregistre un lot sous le plafond ; faux s'il n'y a rien à envoyer."""
    demandes = [(uid, preparer(uid, e)) for uid, e in etat.en_cours.items() if e["etape"] != "prete"]
    restantes = [(uid, demande) for uid, demande in demandes if demande is not None]
    if not restantes:
        return False
    if maintenant() >= limite:
        journal.warning("Délai d'attente atteint : %d fiche(s) à reprendre plus tard.", len(restantes))
        return False

    cle = mois(maintenant())
    depense, maximum = etat.depenses.get(cle, 0.0), plafond(cle)
    cout_max = 0.0
    requetes = []
    for uid, demande in restantes:
        params = _params(*demande)
        comptees = {cle: valeur for cle, valeur in params.items() if cle != "max_tokens"}
        tokens = client.messages.count_tokens(**comptees).input_tokens
        cout_requete = cout(tokens, MAX_TOKENS)
        if depense + cout_max + cout_requete > maximum:  # cette demande et les suivantes attendront
            break
        cout_max += cout_requete
        requetes.append({"custom_id": uid, "params": params})
    if len(requetes) < len(restantes):
        journal.warning(
            "Plafond de %.2f $ par mois : %d demande(s) sur %d reportée(s).",
            maximum, len(restantes) - len(requetes), len(restantes),
        )
    if not requetes:
        return False

    # Sans relance automatique : après une réponse perdue, elle créerait, donc ferait payer, un second lot.
    lot = client.with_options(max_retries=0).messages.batches.create(requests=requetes)
    journal.info("Lot %s créé : %d demande(s).", lot.id, len(requetes))
    etat.lot = {
        "id": lot.id,
        "etapes": {r["custom_id"]: etat.en_cours[r["custom_id"]]["etape"] for r in requetes},
        "cout_max": cout_max,
    }
    sauver()
    return True


def _params(systeme: str, message: str, schema: dict) -> dict:
    return {
        "model": MODELE,
        "max_tokens": MAX_TOKENS,
        "system": systeme,
        "messages": [{"role": "user", "content": message}],
        "output_config": {"effort": EFFORT_RELECTURE if schema is SCHEMA_RELECTURE else EFFORT, "format": {"type": "json_schema", "schema": schema}},
    }


# --- Attente et lecture -----------------------------------------------------


def _attendre_resultats(client, id_lot: str, maintenant, attendre, limite: datetime) -> dict[str, Any] | None:
    """Résultats du lot terminé, par uid et lus en entier, ou None si le délai est écoulé."""
    absences = 0  # 404 de suite
    while True:
        try:
            lot = client.messages.batches.retrieve(id_lot)
            if lot.processing_status == "ended":
                if lot.archived_at is not None:  # résultats supprimés
                    raise _LotPerdu
                resultats = {r.custom_id: r.result for r in client.messages.batches.results(id_lot)}
                if lot.cancel_initiated_at is not None:
                    journal.warning("Lot %s annulé : ses demandes sans réponse sont retentées.", id_lot)
                return resultats
            absences = 0
        except anthropic.NotFoundError as e:
            absences += 1
            if absences == ABSENCES:
                raise _LotPerdu from e
            journal.warning("Lot %s introuvable (%d fois sur %d), nouvel essai.", id_lot, absences, ABSENCES)
        except anthropic.APIConnectionError as e:
            absences = 0
            journal.warning("Consultation du lot impossible (%s), nouvel essai.", type(e).__name__)
        except anthropic.APIStatusError as e:
            if e.status_code != 429 and e.status_code < 500:
                raise
            absences = 0
            journal.warning("Consultation du lot impossible (code %d), nouvel essai.", e.status_code)
        if maintenant() >= limite:
            journal.warning("Délai d'attente atteint : le lot %s sera repris à la prochaine exécution.", id_lot)
            return None
        attendre(PAUSE)


def _compter_lot_perdu(etat: Etat, mois_courant: str) -> None:
    """Abandonne le lot en comptant son coût maximal : il a pu être facturé. Ses étapes restent à faire."""
    lot = etat.lot
    journal.warning(
        "Lot %s perdu : son coût maximal (%.4f $) est compté, ses étapes seront retentées à la prochaine exécution.",
        lot["id"], lot["cout_max"],
    )
    etat.depenses[mois_courant] = etat.depenses.get(mois_courant, 0.0) + lot["cout_max"]
    etat.lot = None


# --- Application des résultats ----------------------------------------------


def _appliquer(etat: Etat, resultats: dict[str, Any], controler, noms_cites, mois_courant: str) -> None:
    """Reporte tous les résultats du lot dans l'état, ou aucun si une erreur survient."""
    depense = sum(_cout_reel(r) for r in resultats.values())
    nouvelles, abandons = {}, {}
    for uid, etape in etat.lot["etapes"].items():
        entree = etat.en_cours.get(uid)
        if entree is None or entree["etape"] != etape:
            continue
        resultat = resultats.get(uid)
        if resultat is not None and resultat.type == "canceled":
            continue  # jamais traitée : ni coût, ni échec
        try:
            reponse = _lire_reponse(resultat, _SCHEMAS[etape])
        except _EchecTechnique as e:
            journal.warning("%s, étape %s : %s.", uid, etape, e)
            suite, nouvelle_fiche = _apres_echec(entree), False
            if suite is None:
                abandons[uid] = f"{etape} : {e}"
                continue
        else:
            nouvelle_fiche = etape in ("a_rediger", "a_corriger")
            if nouvelle_fiche and not reponse.pop("explique"):
                abandons[uid] = f"{etape} : le débat n'explique pas ce que ce vote changerait"
                journal.info("%s écarté, %s.", uid, abandons[uid])
                continue
            suite = _apres_reponse(entree, reponse, controler)
        # Seul passage vers « prete » : aucune fiche qui nomme un parti ou un élu ne peut être publiée.
        if suite["etape"] == "prete" and (noms := noms_cites(suite["fiche"])):
            abandons[uid] = f"{etape} : la fiche nomme encore un parti, un groupe ou une personne ({' ; '.join(noms)})"
            journal.warning("%s abandonné, %s.", uid, abandons[uid])
            continue
        nouvelles[uid] = suite | _debat(entree, nouvelle_fiche=nouvelle_fiche)

    etat.en_cours.update(nouvelles)
    for uid in abandons:
        del etat.en_cours[uid]
    etat.abandons.update(abandons)
    etat.depenses[mois_courant] = etat.depenses.get(mois_courant, 0.0) + depense
    etat.lot = None
    journal.info("Lot terminé : %.4f $, %.4f $ ce mois-ci.", depense, etat.depenses[mois_courant])


def _cout_reel(resultat) -> float:
    """Coût d'un résultat ; seules les réponses reçues sont facturées, même rejetées ensuite."""
    if resultat.type != "succeeded":
        return 0.0
    usage = resultat.message.usage
    entree = usage.input_tokens + (usage.cache_creation_input_tokens or 0) + (usage.cache_read_input_tokens or 0)
    return cout(entree, usage.output_tokens)


def _lire_reponse(resultat, schema: dict) -> dict:
    if resultat is None:
        raise _EchecTechnique("réponse absente des résultats")
    if resultat.type == "errored":
        raise _EchecTechnique(f"erreur {resultat.error.error.type}")
    if resultat.type != "succeeded":
        raise _EchecTechnique(f"résultat « {resultat.type} »")
    message = resultat.message
    if message.stop_reason != "end_turn":
        raise _EchecTechnique(f"réponse interrompue ({message.stop_reason})")
    texte = next((bloc.text for bloc in message.content if bloc.type == "text"), None)
    if texte is None:
        raise _EchecTechnique("réponse sans texte")
    try:
        reponse = json.loads(texte)
        json.dumps(reponse, ensure_ascii=False).encode("utf-8")  # sinon l'état ne pourrait pas être écrit
    except ValueError as e:
        raise _EchecTechnique("JSON illisible") from e
    if not _respecte(reponse, schema):
        raise _EchecTechnique("JSON différent du schéma")
    return reponse


def _respecte(valeur, schema: dict) -> bool:
    """Types et clés exacts, pour les seules formes de schéma employées dans `fiches`."""
    if type(valeur) is not _TYPES[schema["type"]]:
        return False
    if schema["type"] == "object":
        proprietes = schema["properties"]
        return valeur.keys() == proprietes.keys() and all(_respecte(valeur[c], s) for c, s in proprietes.items())
    if schema["type"] == "array":
        return all(_respecte(v, schema["items"]) for v in valeur)
    return True


# --- Étapes -----------------------------------------------------------------


def _entree(etape: str, fiche: dict, motifs: list[str] | None = None) -> dict:
    return {"etape": etape, "fiche": fiche, "motifs": motifs or [], "echecs": 0}


def _prete(fiche: dict, motifs: list[str] | None = None, *, a_verifier: bool) -> dict:
    return {**_entree("prete", fiche, motifs), "a_verifier": a_verifier}


def _debat(entree: dict, *, nouvelle_fiche: bool) -> dict:
    """Retient si le débat a servi à écrire la fiche gardée ; rien si l'appelant ne l'a pas noté."""
    cle = "debat_envoye" if nouvelle_fiche else "debat_trouve"
    return {"debat_trouve": entree[cle]} if cle in entree else {}


def _apres_reponse(entree: dict, reponse: dict, controler) -> dict:
    """Entrée suivante d'une fiche après une réponse exploitable."""
    etape = entree["etape"]
    if etape in ("a_rediger", "a_corriger"):
        fiche, motifs = reponse, controler(reponse)
        suivante = "a_relire" if etape == "a_rediger" else "a_relire_2"
        if not motifs:
            return _entree(suivante, fiche)
    else:
        fiche, motifs = entree["fiche"], reponse["motifs"]
        if reponse["conforme"] and not motifs:
            return _prete(fiche, a_verifier=False)
        motifs = motifs or ["La relecture a refusé la fiche sans donner de motif."]
    if etape in ("a_rediger", "a_relire"):
        return _entree("a_corriger", fiche, motifs)
    return _prete(fiche, motifs, a_verifier=True)


def _apres_echec(entree: dict) -> dict | None:
    """Nouvel essai, fiche existante à vérifier, ou None s'il n'y a pas encore de fiche."""
    echecs = entree["echecs"] + 1
    if echecs < ESSAIS:
        return {**entree, "echecs": echecs}
    if entree["etape"] == "a_rediger":
        return None
    return _prete(entree["fiche"], entree["motifs"], a_verifier=True)
