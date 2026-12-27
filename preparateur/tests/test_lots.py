import copy
import json
import logging
import re
from datetime import datetime, timedelta, timezone

import anthropic
import httpx2
import pytest
from anthropic.types import MessageTokensCount
from anthropic.types.messages import MessageBatch, MessageBatchIndividualResponse

from siege578.budget import cout
from siege578.etat import Etat, charger, enregistrer
from siege578.fiches import SCHEMA_FICHE
from siege578.lots import CreditsEpuises, avancer, manque_de_credits, pretes

FICHE = {
    "titre_simple": "Mieux partager l'eau",
    "resume": "La loi fixe un prix de l'eau. Il dépend de la quantité.",
    "contexte": "Le texte vient du Sénat.",
    "en_chiffres": "",
    "aujourdhui": "Le prix est libre.",
    "si_pour": "Le prix change.",
    "si_contre": "Rien ne change.",
    "categorie": "environnement",
    "articles": [{"accroche": "Un prix fixé", "texte": "Chaque ville fixe un prix."}],
    "modifications": [{
        "accroche": "Un prix plus bas", "texte": "Baisser le prix de moitié.", "sort": "refusée", "raison": "Trop cher.",
        "auteurs": [{"nom": "Mme X", "groupe": "RN"}],
    }],
    "questions": [{
        "question": "Est-ce utile ?", "oui": {"texte": "L'eau manque.", "groupes": ["RN"]},
        "non": {"texte": "Les villes le font déjà.", "groupes": []},
    }],
}
CORRIGEE = {**FICHE, "titre_simple": "Mieux payer l'eau"}
NOMMEE = {**FICHE, "contexte": "Le RN défend cet article."}
DEBUT = datetime(2026, 12, 18, 6, 0, tzinfo=timezone.utc)
MAXIMUM = cout(1000, 16_000)  # une requête dans ces tests


class Coupure(BaseException):
    """Arrêt brutal du programme."""


def reussi(contenu, stop="end_turn", entree=1000, sortie=500, **usage):
    texte = contenu if isinstance(contenu, str) else json.dumps(contenu, ensure_ascii=False)
    return {
        "type": "succeeded",
        "message": {
            "id": "msg_1", "type": "message", "role": "assistant", "model": "claude-sonnet-5-6",
            "content": [
                {"type": "thinking", "thinking": "", "signature": "s"},
                {"type": "text", "text": texte},
            ],
            "stop_reason": stop, "stop_sequence": None,
            "usage": {"input_tokens": entree, "output_tokens": sortie, **usage},
        },
    }


ERREUR = {
    "type": "errored",
    "error": {"type": "error", "request_id": None, "error": {"type": "api_error", "message": "panne"}},
}
SANS_CREDITS = {
    "type": "errored",
    "error": {"type": "error", "request_id": None, "error": {"type": "billing_error", "message": "refus"}},
}
EXPIRE = {"type": "expired"}
ANNULE = {"type": "canceled"}
SANS_TEXTE = reussi("")
SANS_TEXTE["message"]["content"] = []


def erreur_http(code, classe):
    requete = httpx2.Request("GET", "https://exemple.invalid")
    return classe("erreur", response=httpx2.Response(code, request=requete), body=None)


class FauxClient:
    """API Batch en mémoire. `reponses[uid]` : réponses successives ; None = réponse absente."""

    def __init__(self, reponses, tokens=1000, consultations=0):
        self.reponses = {uid: list(r) for uid, r in reponses.items()}
        self.tokens = tokens
        self.consultations = consultations  # nombre de « in_progress » avant la fin de chaque lot
        self.crees, self.comptes, self.lots = [], [], {}
        self.a_l_envers = False
        self.pannes_creation = []
        self.annule = False
        self.archive = False
        self.panne_comptage = None
        self.pannes_consultation = []
        self.pannes_resultats = []
        self.consultes = []
        self.options = {}
        self.messages = self.batches = self

    def with_options(self, **options):
        self.options = options
        return self

    def count_tokens(self, **params):
        self.comptes.append(params)
        if self.panne_comptage:
            raise self.panne_comptage
        uid = params["messages"][0]["content"].split()[0]
        n = self.tokens[uid] if isinstance(self.tokens, dict) else self.tokens
        return MessageTokensCount(input_tokens=n)

    def create(self, *, requests):
        requests = list(requests)
        assert all(re.fullmatch(r"[a-zA-Z0-9_-]{1,64}", r["custom_id"]) for r in requests)
        if self.pannes_creation:
            raise self.pannes_creation.pop(0)
        self.crees.append(requests)
        id_lot = f"msgbatch_{len(self.lots) + 1}"
        self.lots[id_lot] = {
            "reste": self.consultations,
            "resultats": [(r["custom_id"], self.reponses[r["custom_id"]].pop(0)) for r in requests],
        }
        return self._lot(id_lot, "in_progress")

    def list(self, *, limit):
        return [self._lot(id_lot, "ended") for id_lot in reversed(self.lots)][:limit]

    def retrieve(self, id_lot):
        self.consultes.append(id_lot)
        if self.pannes_consultation:
            raise self.pannes_consultation.pop(0)
        if id_lot not in self.lots:
            raise erreur_http(404, anthropic.NotFoundError)
        lot = self.lots[id_lot]
        if lot["reste"] > 0:
            lot["reste"] -= 1
            return self._lot(id_lot, "canceling" if self.annule else "in_progress")
        return self._lot(id_lot, "ended")

    def results(self, id_lot):
        if self.pannes_resultats:
            raise self.pannes_resultats.pop(0)
        resultats = self.lots[id_lot]["resultats"]
        for uid, resultat in reversed(resultats) if self.a_l_envers else resultats:
            if resultat is not None:
                yield MessageBatchIndividualResponse.model_validate({"custom_id": uid, "result": resultat})

    def _lot(self, id_lot, statut):
        fini = statut == "ended"
        return MessageBatch.model_validate(
            {
                "id": id_lot, "type": "message_batch", "processing_status": statut,
                "created_at": DEBUT, "expires_at": DEBUT + timedelta(days=1),
                "archived_at": DEBUT if self.archive else None,
                "cancel_initiated_at": DEBUT if self.annule else None,
                "results_url": "https://exemple.invalid" if fini and not self.archive else None,
                "request_counts": {"processing": 0, "succeeded": 0, "errored": 0, "canceled": 0, "expired": 0},
            }
        )


class Banc:
    """Un état sur disque, une horloge simulée et les appels à `avancer`."""

    def __init__(self, chemin, client, etat):
        self.chemin, self.client, self.etat = chemin, client, etat
        self.heure = DEBUT
        self.attentes = []
        self.sauvegardes = []
        self.controler = lambda fiche: []
        self.noms_cites = lambda fiche: []
        self.delai = timedelta(hours=5)
        self.abris = []  # identifiant du lot à chaque mise à l'abri
        self.pannes_abri = []
        self.couper_a_l_attente = self.couper_apres_sauvegarde = None
        enregistrer(etat, chemin)

    def sauver(self):
        enregistrer(self.etat, self.chemin)
        self.sauvegardes.append(copy.deepcopy(self.etat))
        if len(self.sauvegardes) == self.couper_apres_sauvegarde:
            raise Coupure

    def attendre(self, secondes):
        self.attentes.append(secondes)
        self.heure += timedelta(seconds=secondes)
        if len(self.attentes) == self.couper_a_l_attente:
            raise Coupure

    def abriter(self):
        if self.pannes_abri and (panne := self.pannes_abri.pop(0)):
            raise panne
        assert charger(self.chemin).lot == self.etat.lot  # c'est le fichier qui part
        self.abris.append((self.etat.lot["id"], len(getattr(self.client, "crees", []))))

    @staticmethod
    def preparer(uid, entree):
        return f"système {entree['etape']}", f"{uid} {entree['etape']} {entree['motifs']}"

    def avancer(self):
        return avancer(
            self.client, self.etat, self.preparer, self.controler, self.noms_cites, self.sauver,
            lambda: self.heure, self.attendre, self.delai, self.abriter,
        )

    def relancer(self):
        """Nouvelle exécution : seul le fichier d'état a survécu."""
        self.etat = charger(self.chemin)
        self.couper_a_l_attente = self.couper_apres_sauvegarde = None
        return self.avancer()

    @property
    def depense(self):
        return self.etat.depenses.get("2026-12", 0.0)


def entree(etape="a_rediger", fiche=None, motifs=(), echecs=0, **reste):
    return {"etape": etape, "fiche": fiche, "motifs": list(motifs), "echecs": echecs, **reste}


@pytest.fixture
def banc(tmp_path):
    def creer(reponses, en_cours=None, depenses=None, lot=None, **client):
        etat = Etat(
            en_cours=en_cours if en_cours is not None else {uid: entree() for uid in reponses},
            depenses=depenses or {},
            lot=lot,
        )
        return Banc(tmp_path / "etat.json", FauxClient(reponses, **client), etat)

    return creer


def corriger_la_premiere(b):
    """Deux lots par fiche : FICHE a un défaut, CORRIGEE n'en a plus."""
    b.controler = lambda fiche: ["trop long"] if fiche == FICHE else []


def etapes(client):
    """Étapes demandées dans chaque lot."""
    return [{r["custom_id"]: r["params"]["system"].split()[1] for r in lot} for lot in client.crees]


# --- Parcours d'une fiche ---------------------------------------------------


def test_chemin_ideal_en_un_lot(banc):
    b = banc({"V1": [reussi(FICHE)], "V2": [reussi(CORRIGEE)]})
    assert b.avancer() == {
        "V1": {"fiche": FICHE, "a_verifier": False},
        "V2": {"fiche": CORRIGEE, "a_verifier": False},
    }
    assert etapes(b.client) == [{"V1": "a_rediger", "V2": "a_rediger"}]
    assert b.depense == pytest.approx(2 * cout(1000, 500))
    assert b.etat.lot is None
    assert b.etat.en_cours["V1"]["etape"] == "prete" and b.etat.publies == {}  # publier revient à l'appelant


def test_correction_demandee_par_les_controles(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    b.controler = lambda fiche: ["trop long"] if fiche == FICHE else []
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_corriger"}]
    assert "trop long" in b.client.crees[1][0]["params"]["messages"][0]["content"]


def test_correction_refusee_par_les_controles(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    b.controler = lambda fiche: ["trop long"]
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}


def test_resultats_dans_le_desordre(banc):
    b = banc({"V1": [reussi(FICHE)], "V2": [reussi(CORRIGEE)]})
    b.client.a_l_envers = True
    resultat = b.avancer()
    assert resultat["V1"]["fiche"] == FICHE and resultat["V2"]["fiche"] == CORRIGEE


# --- Requêtes ---------------------------------------------------------------


def test_parametres_exacts_et_comptage_identique(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.avancer()
    for lot, compte in zip(b.client.crees, b.client.comptes, strict=True):
        params = lot[0]["params"]
        assert set(params) == {"model", "max_tokens", "system", "messages", "output_config"}
        assert params["model"] == "claude-sonnet-5-6" and params["max_tokens"] == 16_000
        assert params["output_config"] == {"effort": "medium", "format": {"type": "json_schema", "schema": SCHEMA_FICHE}}
        assert [m["role"] for m in params["messages"]] == ["user"]
        assert compte == {c: v for c, v in params.items() if c != "max_tokens"}


def test_comptage_en_echec_empeche_l_envoi(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.client.panne_comptage = erreur_http(500, anthropic.InternalServerError)
    with pytest.raises(anthropic.InternalServerError):
        b.avancer()
    assert b.client.crees == [] and b.etat.lot is None


def test_creation_jamais_renvoyee_par_le_sdk(banc, tmp_path):
    """Après une erreur ambiguë, une relance automatique pourrait créer, donc payer, deux lots."""
    appels = []

    def repondre(requete):
        appels.append(requete.url.path)
        if requete.url.path.endswith("count_tokens"):
            return httpx2.Response(200, json={"input_tokens": 1000})
        return httpx2.Response(500, json={"type": "error", "error": {"type": "api_error", "message": "panne"}})

    b = banc({"V1": []})
    with anthropic.Anthropic(
        api_key="factice", http_client=httpx2.Client(transport=httpx2.MockTransport(repondre))
    ) as b.client:
        with pytest.raises(anthropic.InternalServerError):
            b.avancer()
    assert appels == ["/v1/messages/count_tokens", "/v1/messages/batches"]


# --- Lot annoncé avant d'être créé ------------------------------------------

COUPURE_RESEAU = anthropic.APIConnectionError(request=httpx2.Request("POST", "https://exemple.invalid"))


def test_etat_a_l_abri_avant_puis_apres_la_creation(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.avancer()
    assert b.abris == [(None, 0), ("msgbatch_1", 1)]


def test_sans_abri_aucune_depense(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.pannes_abri = [OSError("GitHub injoignable")]
    with pytest.raises(OSError):
        b.avancer()
    assert b.client.crees == [] and charger(b.chemin).lot is None
    assert set(b.relancer()) == {"V1"} and b.depense == pytest.approx(cout(1000, 500))


def test_abri_manque_apres_la_creation_le_lot_est_attendu(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.pannes_abri = [None, OSError("GitHub injoignable")]
    assert set(b.avancer()) == {"V1"} and len(b.client.crees) == 1


def test_creation_refusee_rien_a_compter(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.client.pannes_creation = [erreur_http(401, anthropic.AuthenticationError)]
    with pytest.raises(anthropic.AuthenticationError):
        b.avancer()
    assert charger(b.chemin).lot is None and b.etat.depenses == {}


def test_reponse_perdue_sans_lot_cree_rien_a_compter(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.client.pannes_creation = [COUPURE_RESEAU]
    with pytest.raises(anthropic.APIConnectionError):
        b.avancer()
    assert charger(b.chemin).lot["id"] is None
    assert set(b.relancer()) == {"V1"} and b.depense == pytest.approx(cout(1000, 500))


def test_arret_juste_apres_la_creation_compte_le_cout_maximal(banc):
    b = banc({"V1": [reussi(FICHE), reussi(FICHE)]})
    b.couper_apres_sauvegarde = 1
    with pytest.raises(Coupure):
        b.avancer()
    b.client.create(requests=[{"custom_id": "V1", "params": {}}])  # créé, mais l'identifiant n'a pas été gardé
    assert set(b.relancer()) == {"V1"}
    assert b.depense == pytest.approx(MAXIMUM + cout(1000, 500))


def test_arrets_repetes_bornes_par_le_plafond(banc):
    """Un passage par heure qui s'arrête toujours au pire moment ne dépasse pas le plafond."""
    b = banc({"V1": [reussi(FICHE)] * 200})
    for _ in range(200):
        b.etat = charger(b.chemin)
        b.sauvegardes = []
        annonce = b.etat.lot is not None
        b.couper_apres_sauvegarde = 2 if annonce else 1
        try:
            b.avancer()
        except Coupure:
            b.client.create(requests=[{"custom_id": "V1", "params": {}}])
    assert len(b.client.crees) * MAXIMUM <= 5.0


# --- Échecs techniques ------------------------------------------------------

ECHECS = {
    "errored": ERREUR,
    "expired": EXPIRE,
    "max_tokens": reussi(FICHE, stop="max_tokens"),
    "refusal": reussi(FICHE, stop="refusal"),
    "JSON illisible": reussi('{"titre_simple": "Supp'),
    "sans texte": SANS_TEXTE,
    "réponse absente": None,
    "liste": reussi([FICHE]),
    "clé manquante": reussi({c: v for c, v in FICHE.items() if c != "contexte"}),
    "clé en trop": reussi({**FICHE, "avis": "pour"}),
    "type faux": reussi({**FICHE, "contexte": 3}),
    "article mal formé": reussi({**FICHE, "articles": [{"texte": "Oui."}]}),
    "auteurs mal formés": reussi({**FICHE, "modifications": [{**FICHE["modifications"][0], "auteurs": [1]}]}),
    "caractère impossible à écrire": reussi(json.dumps({**FICHE, "contexte": "\ud800"})),
}


@pytest.mark.parametrize("echec", ECHECS.values(), ids=ECHECS)
def test_redaction_abandonnee_apres_deux_echecs(banc, echec):
    b = banc({"V1": [echec, echec]})
    assert b.avancer() == {}
    assert len(b.client.crees) == 2
    assert list(b.etat.abandons) == ["V1"] and b.etat.abandons["V1"]
    assert b.etat.en_cours == {}


@pytest.mark.parametrize("echec", ECHECS.values(), ids=ECHECS)
def test_un_seul_echec_est_rattrape(banc, echec):
    b = banc({"V1": [echec, reussi(CORRIGEE)]})
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}


@pytest.mark.parametrize("stop", ["max_tokens", "refusal"])
def test_deux_echecs_gardent_la_fiche_existante_a_verifier(banc, stop):
    b = banc({"V1": [reussi(CORRIGEE, stop=stop)] * 2}, en_cours={"V1": entree("a_corriger", FICHE, ["m"])})
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": True}}
    assert b.etat.abandons == {}


def nommer(b):
    """Contrôles qui trouvent un nom dans NOMMEE, en plus d'un défaut ordinaire dans toutes les fiches."""
    b.noms_cites = lambda fiche: ["situation : nom du RN"] if fiche == NOMMEE else []
    b.controler = lambda fiche: ["trop long", *b.noms_cites(fiche)]


def abandonnee(b):
    assert b.avancer() == {} and b.etat.en_cours == {} and b.etat.lot is None
    assert list(b.etat.abandons) == ["V1"]
    assert charger(b.chemin) == b.etat
    raison = b.etat.abandons["V1"]
    return "nomme" in raison and "situation : nom du RN" in raison and "trop long" not in raison


def test_correction_qui_nomme_encore_un_parti_abandonnee(banc, caplog):
    b = banc({"V1": [reussi(NOMMEE), reussi(NOMMEE, sortie=700)]})
    nommer(b)
    with caplog.at_level(logging.WARNING):
        assert abandonnee(b)
    assert "V1" in caplog.text
    assert b.depense == pytest.approx(cout(1000, 500) + cout(1000, 700))


def test_deux_echecs_abandonnent_une_fiche_qui_nomme_un_parti(banc):
    b = banc({"V1": [ERREUR, ERREUR]}, en_cours={"V1": entree("a_corriger", NOMMEE, ["trop long"])})
    nommer(b)
    assert abandonnee(b)


def test_un_nom_retire_par_la_correction_n_empeche_pas_la_publication(banc):
    b = banc({"V1": [reussi(NOMMEE), reussi(CORRIGEE)]})
    nommer(b)
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}  # seulement trop longue
    assert b.etat.abandons == {}


def test_echecs_remis_a_zero_a_chaque_etape(banc):
    b = banc({"V1": [ERREUR, reussi(FICHE), ERREUR, reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}


# --- Reprise ----------------------------------------------------------------


def test_lot_enregistre_avant_toute_attente(banc):
    b = banc({"V1": [reussi(FICHE)]}, consultations=3)
    b.couper_a_l_attente = 1
    with pytest.raises(Coupure):
        b.avancer()
    assert charger(b.chemin).lot == {"id": "msgbatch_1", "etapes": {"V1": "a_rediger"}, "cout_max": MAXIMUM}


def test_coupure_apres_creation_puis_reprise_sans_nouveau_lot(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    b.couper_apres_sauvegarde = 2
    with pytest.raises(Coupure):
        b.avancer()
    assert len(b.client.crees) == 1
    assert b.relancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_corriger"}]
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_lot_existant_termine_sans_appel_a_create(banc):
    b = banc({"V1": []}, en_cours={"V1": entree("a_corriger", NOMMEE)}, consultations=2,
             lot={"id": "msgbatch_9", "etapes": {"V1": "a_corriger"}, "cout_max": MAXIMUM})
    b.client.lots["msgbatch_9"] = {"reste": 2, "resultats": [("V1", reussi(FICHE))]}
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}
    assert b.client.crees == [] and b.client.comptes == []
    assert b.attentes == [60, 60]


def test_coupure_apres_application_des_resultats(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    b.couper_apres_sauvegarde = 3
    with pytest.raises(Coupure):
        b.avancer()
    enregistre = charger(b.chemin)
    assert enregistre.lot is None and enregistre.en_cours["V1"]["etape"] == "a_corriger"
    b.relancer()
    assert len(b.client.crees) == 2
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_coupure_pendant_l_application_des_resultats(banc):
    b = banc({"V1": [reussi(FICHE)], "V2": [reussi(CORRIGEE)]})

    def couper(fiche):
        if fiche == CORRIGEE:
            raise Coupure
        return []

    b.controler = couper
    with pytest.raises(Coupure):
        b.avancer()
    b.sauver()  # même si l'appelant enregistre l'état en sortant
    assert b.etat.depenses == {} and b.etat.lot is not None
    b.controler = lambda fiche: []
    assert set(b.relancer()) == {"V1", "V2"}
    assert len(b.client.crees) == 1
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_trois_sauvegardes_par_lot_jamais_d_etat_a_moitie_applique(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)], "V2": [reussi(FICHE), reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    b.avancer()
    assert [s.lot and s.lot["id"] for s in b.sauvegardes] == [None, "msgbatch_1", None, None, "msgbatch_2", None]
    assert [len({e["etape"] for e in s.en_cours.values()}) for s in b.sauvegardes] == [1] * 6


def introuvable():
    return erreur_http(404, anthropic.NotFoundError)


def test_404_permanent_un_seul_lot_et_cout_maximal_compte(banc, caplog):
    b = banc({"V1": [reussi(FICHE)], "V2": [reussi(FICHE)]}, depenses={"2026-12": 1.0},
             en_cours={"V0": entree("prete", FICHE, a_verifier=False), "V1": entree(), "V2": entree(echecs=1)})
    b.client.pannes_consultation = [introuvable() for _ in range(1000)]
    with caplog.at_level(logging.WARNING):
        assert b.avancer() == {"V0": {"fiche": FICHE, "a_verifier": False}}
    assert b.client.consultes == ["msgbatch_1"] * 5 and b.attentes == [60] * 4
    assert len(b.client.crees) == 1
    assert "msgbatch_1" in caplog.text
    enregistre = charger(b.chemin)
    assert enregistre == b.etat
    assert enregistre.lot is None and enregistre.depenses == {"2026-12": pytest.approx(1.0 + 2 * MAXIMUM)}
    assert enregistre.en_cours["V1"] == entree() and enregistre.en_cours["V2"] == entree(echecs=1)


def test_404_permanents_d_une_execution_a_l_autre_bornes_par_le_plafond(banc):
    b = banc({"V1": [reussi(FICHE)] * 10}, depenses={"2026-12": 5.0 - 2.5 * MAXIMUM})
    b.client.pannes_consultation = [introuvable() for _ in range(1000)]
    for _ in range(6):
        assert b.relancer() == {}
    assert len(b.client.crees) == 2 and b.depense <= 5.0


def test_404_passager_garde_le_lot(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    b.client.pannes_consultation = [introuvable() for _ in range(4)]
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert len(b.client.crees) == 2 and b.attentes == [60] * 4
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_404_non_consecutifs_ne_perdent_pas_le_lot(banc):
    b = banc({"V1": [reussi(CORRIGEE)]}, en_cours={"V1": entree("a_corriger", FICHE)})
    panne = erreur_http(500, anthropic.InternalServerError)
    b.client.pannes_consultation = [*(introuvable() for _ in range(4)), panne, *(introuvable() for _ in range(4))]
    assert set(b.avancer()) == {"V1"}
    assert len(b.client.crees) == 1


@pytest.mark.parametrize("nombre, crees, depense", [(4, 1, cout(1000, 500)), (1000, 1, MAXIMUM)])
def test_404_sur_les_resultats_d_un_lot_termine(banc, nombre, crees, depense):
    b = banc({"V1": [reussi(CORRIGEE)]}, en_cours={"V1": entree("a_corriger", FICHE)})
    b.client.pannes_resultats = [introuvable() for _ in range(nombre)]
    b.avancer()
    assert len(b.client.crees) == crees and len(b.attentes) == 4
    assert b.depense == pytest.approx(depense) and b.etat.lot is None


@pytest.mark.parametrize("archive", [False, True])
def test_lot_herite_perdu(banc, caplog, archive):
    b = banc({"V1": [ERREUR, reussi(FICHE)]},
             lot={"id": "msgbatch_9", "etapes": {"V1": "a_rediger"}, "cout_max": 0.5})
    if archive:  # terminé, mais ses résultats ont été supprimés
        b.client.lots["msgbatch_9"] = {"reste": 0, "resultats": []}
        b.client.archive = True
    with caplog.at_level(logging.WARNING):
        assert b.avancer() == {}
    assert "msgbatch_9" in caplog.text
    assert b.client.crees == [] and b.client.comptes == []
    assert b.etat.lot is None and b.etat.en_cours == {"V1": entree()} and b.etat.depenses == {"2026-12": 0.5}
    # L'exécution suivante retente, sans échec hérité de la perte.
    b.client.archive = False
    assert b.relancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}


def test_coupure_juste_apres_la_perte_sans_double_compte(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]},
             lot={"id": "msgbatch_9", "etapes": {"V1": "a_rediger"}, "cout_max": 0.5})
    corriger_la_premiere(b)
    b.couper_apres_sauvegarde = 1
    with pytest.raises(Coupure):
        b.avancer()
    assert set(b.relancer()) == {"V1"}
    assert b.depense == pytest.approx(0.5 + 2 * cout(1000, 500))
    assert "msgbatch_9" not in b.client.consultes[5:]


def test_cout_maximal_du_lot_enregistre_a_la_creation(banc):
    """Seules les demandes envoyées comptent, pas celles que le plafond écarte."""
    b = banc({"V1": [reussi(FICHE)], "V2": [reussi(FICHE)], "V3": []}, tokens={"V1": 1000, "V2": 3000, "V3": 1000},
             depenses={"2026-12": 5.0 - 2.5 * MAXIMUM}, consultations=1)
    b.couper_a_l_attente = 1
    with pytest.raises(Coupure):
        b.avancer()
    assert charger(b.chemin).lot == {
        "id": "msgbatch_1", "etapes": {"V1": "a_rediger", "V2": "a_rediger"},
        "cout_max": pytest.approx(cout(4000, 32_000)),
    }


def test_lot_annule_garde_les_reponses_payees(banc, caplog):
    b = banc({"V1": [reussi(FICHE)], "V2": [ANNULE, ERREUR, reussi(CORRIGEE)]},
             consultations=1)
    b.client.annule = True
    with caplog.at_level(logging.WARNING):
        resultat = b.avancer()
    assert set(resultat) == {"V1", "V2"} and not resultat["V2"]["a_verifier"]
    assert etapes(b.client)[1] == {"V2": "a_rediger"}
    assert "annul" in caplog.text


def test_fiche_prete_d_une_execution_precedente(banc):
    b = banc({}, en_cours={"V1": entree("prete", FICHE, a_verifier=True)})
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": True}}
    assert b.client.crees == [] and b.client.comptes == []
    assert pretes(b.etat) == {"V1": {"fiche": FICHE, "a_verifier": True}}


def test_arret_apres_cinq_heures(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]}, consultations=10_000,
             en_cours={"V0": entree("prete", FICHE, a_verifier=False), "V1": entree()})
    corriger_la_premiere(b)
    assert b.avancer() == {"V0": {"fiche": FICHE, "a_verifier": False}}
    assert set(b.attentes) == {60} and sum(b.attentes) == 5 * 3600
    assert charger(b.chemin).lot == {"id": "msgbatch_1", "etapes": {"V1": "a_rediger"}, "cout_max": MAXIMUM}
    b.client.lots["msgbatch_1"]["reste"] = b.client.consultations = 0
    assert set(b.relancer()) == {"V0", "V1"}
    assert len(b.client.crees) == 2


def test_cinq_heures_pour_l_ensemble_des_lots(banc):
    """GitHub coupe l'exécution à 350 minutes : le délai ne repart pas à chaque lot."""
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]}, consultations=200)
    corriger_la_premiere(b)
    assert b.avancer() == {}
    assert sum(b.attentes) == 5 * 3600
    assert b.etat.lot["id"] == "msgbatch_2"


def test_le_delai_est_celui_de_l_appelant(banc, caplog):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]}, consultations=10_000)
    corriger_la_premiere(b)
    b.delai = timedelta(minutes=25)
    with caplog.at_level(logging.WARNING):
        assert b.avancer() == {}
    assert sum(b.attentes) == 25 * 60
    assert "msgbatch_1" in caplog.text and "5 heures" not in caplog.text
    b.client.lots["msgbatch_1"]["reste"] = b.client.consultations = 0
    assert set(b.relancer()) == {"V1"}
    assert len(b.client.crees) == 2


def test_panne_passagere_pendant_l_attente(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    corriger_la_premiere(b)
    requete = httpx2.Request("GET", "https://exemple.invalid")
    b.client.pannes_consultation = [
        anthropic.APIConnectionError(request=requete), erreur_http(529, anthropic.OverloadedError),
        erreur_http(429, anthropic.RateLimitError),
    ]
    assert set(b.avancer()) == {"V1"}
    assert b.attentes == [60, 60, 60] and len(b.client.crees) == 2


def test_cle_refusee_arrete_sans_perdre_le_lot(banc):
    b = banc({"V1": [reussi(FICHE)]})
    b.client.pannes_consultation = [erreur_http(401, anthropic.AuthenticationError)]
    with pytest.raises(anthropic.AuthenticationError):
        b.avancer()
    assert charger(b.chemin).lot["id"] == "msgbatch_1"


# --- Crédits épuisés ----------------------------------------------------------


def refus(code, genre, message, classe=anthropic.APIStatusError):
    """Erreur telle que le SDK la lève."""
    reponse = httpx2.Response(code, request=httpx2.Request("POST", "https://exemple.invalid"))
    return classe(message, response=reponse, body={"type": "error", "error": {"type": genre, "message": message}})


SOLDE = "Your credit balance is too low to access the Anthropic API. Please go to Plans & Billing."


@pytest.mark.parametrize(("erreur", "attendu"), [
    (refus(402, "billing_error", "refus"), True),
    (refus(400, "invalid_request_error", SOLDE, anthropic.BadRequestError), True),
    (CreditsEpuises("refus"), True),
    (refus(400, "invalid_request_error", "autre", anthropic.BadRequestError), False),
    (refus(429, "rate_limit_error", "trop vite", anthropic.RateLimitError), False),
    (RuntimeError("imprévu"), False),
    (None, False),
])
def test_reconnaitre_le_manque_de_credits(erreur, attendu):
    assert manque_de_credits(erreur) is attendu


def test_credits_epuises_au_milieu_d_un_lot_aucune_loi_perdue(banc):
    b = banc({"V1": [reussi(FICHE)], "V2": [SANS_CREDITS] * 3 + [reussi(CORRIGEE)]})
    for _ in range(3):  # plus de nuits que d'essais permis pour un vrai échec
        with pytest.raises(CreditsEpuises):
            b.relancer()
    assert b.etat.abandons == {} and b.etat.lot is None
    assert b.etat.en_cours["V1"]["etape"] == "prete" and b.etat.en_cours["V2"] == entree()
    assert set(b.relancer()) == {"V1", "V2"}
    assert b.depense == pytest.approx(2 * cout(1000, 500))


# --- Budget -----------------------------------------------------------------


def test_lot_reduit_par_la_fin_puis_arret_sans_appel(banc):
    # Place pour deux requêtes ; le coût réel du premier lot n'en laisse plus aucune.
    b = banc({"V1": [reussi(FICHE, sortie=16_000)], "V2": [reussi(FICHE, sortie=16_000)], "V3": []},
             depenses={"2026-12": 5.0 - 2.5 * MAXIMUM})
    corriger_la_premiere(b)
    assert b.avancer() == {}
    assert etapes(b.client) == [{"V1": "a_rediger", "V2": "a_rediger"}]
    assert b.depense <= 5.0
    assert [e["etape"] for e in b.etat.en_cours.values()] == ["a_corriger", "a_corriger", "a_rediger"]
    assert all(e["echecs"] == 0 for e in b.etat.en_cours.values())


def test_plafond_atteint_rend_les_fiches_pretes(banc):
    b = banc({"V1": [reussi(CORRIGEE, sortie=16_000)], "V2": [reussi(FICHE, sortie=16_000)]},
             en_cours={"V1": entree("a_corriger", FICHE), "V2": entree()},
             depenses={"2026-12": 5.0 - 2.5 * MAXIMUM})
    corriger_la_premiere(b)
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert len(b.client.crees) == 1
    assert b.etat.en_cours["V2"]["etape"] == "a_corriger"


def test_la_limite_du_jour_etale_les_demandes(banc):
    """Chaque jour sa part, et le lendemain le compteur du jour repart de zéro."""
    b = banc({f"V{i}": [reussi(FICHE, sortie=16_000)] for i in range(30)})
    for attendu in (12, 24, 30):  # 12 x 0,081 $ tiennent sous 1 $
        b.avancer()
        assert len(pretes(b.etat)) == attendu and sum(b.etat.depenses_jour.values()) <= 1.0
        b.avancer()  # le même jour : rien de plus
        assert len(pretes(b.etat)) == attendu
        b.heure += timedelta(days=1)
    assert b.depense == pytest.approx(30 * MAXIMUM)


def test_plafond_deja_atteint_aucun_lot(banc):
    b = banc({"V1": []}, depenses={"2026-12": 5.0 - 0.9 * MAXIMUM})
    assert b.avancer() == {}
    assert b.client.crees == [] and b.etat.lot is None


def test_les_tokens_comptes_entrent_dans_le_cout_maximal(banc):
    b = banc({"V1": []}, depenses={"2026-12": 5.0 - cout(0, 16_000) - 0.01}, tokens=20_000)
    assert b.avancer() == {}
    assert b.client.crees == [] and len(b.client.comptes) == 1


def test_nouveau_mois_compteur_neuf(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]}, depenses={"2026-12": 5.0})
    corriger_la_premiere(b)
    assert b.avancer() == {}
    b.heure = datetime(2027, 1, 1)
    assert set(b.relancer()) == {"V1"}
    assert b.etat.depenses == {"2026-12": 5.0, "2027-01": pytest.approx(2 * cout(1000, 500))}


def test_cout_compte_au_mois_d_enregistrement(banc):
    b = banc({"V1": [reussi(FICHE)]}, consultations=2)
    b.heure = datetime(2026, 12, 31, 23, 59)
    b.avancer()
    assert b.etat.depenses == {"2027-01": pytest.approx(cout(1000, 500))}


def test_reponses_rejetees_comptees(banc):
    b = banc({"V1": [reussi(FICHE, stop="refusal"), reussi("illisible")]})
    b.avancer()
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_tokens_de_cache_comptes_en_entree(banc):
    b = banc({"V1": [reussi(CORRIGEE, cache_creation_input_tokens=300, cache_read_input_tokens=200)]},
             en_cours={"V1": entree("a_corriger", FICHE)})
    b.avancer()
    assert b.depense == pytest.approx(cout(1500, 500))


def test_une_fiche_sans_demande_est_laissee_de_cote(banc):
    """`preparer` renvoie None quand la fiche ne peut pas avancer dans cette exécution."""
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)], "V2": []})
    corriger_la_premiere(b)
    preparer = b.preparer
    b.preparer = lambda uid, e: None if uid == "V2" else preparer(uid, e)
    assert list(b.avancer()) == ["V1"]
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_corriger"}]
    assert b.etat.en_cours["V2"] == entree()
    b.avancer()
    assert len(b.client.crees) == 2
