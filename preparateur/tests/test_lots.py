import copy
import json
import logging
import re
from datetime import datetime, timedelta

import anthropic
import httpx2
import pytest
from anthropic.types import MessageTokensCount
from anthropic.types import Message
from anthropic.types.messages import MessageBatch, MessageBatchIndividualResponse

from siege578.budget import cout
from siege578.etat import Etat, charger, enregistrer
from siege578.fiches import SCHEMA_FICHE, SCHEMA_RELECTURE
from siege578.lots import avancer, pretes

FICHE = {
    "titre_simple": "Supprimer l'article 2",
    "situation": "Imaginez une commune qui paie son eau.",
    "contexte": "Les députés discutent d'une loi sur l'eau.",
    "aujourdhui": "L'article 2 n'existe pas encore.",
    "si_pour": "L'article 2 disparaît.",
    "si_contre": "L'article 2 reste.",
    "categorie": "environnement",
    "en_chiffres": "",
    "arguments_pour": [{"accroche": "Une raison", "texte": "Ses partisans le jugent cher.", "groupes": ["RN"]}],
    "arguments_contre_fond": [{"accroche": "Une raison", "texte": "Ses opposants le jugent utile.", "groupes": []}],
    "arguments_contre_insuffisant": [],
}
CORRIGEE = {**FICHE, "titre_simple": "Retirer l'article 2"}
NOMMEE = {**FICHE, "situation": "Le RN défend cet article."}
OUI = {"conforme": True, "motifs": []}
NON = {"conforme": False, "motifs": ["situation : parti pris."]}
DEBUT = datetime(2026, 12, 18, 6, 0)
MAXIMUM = cout(1000, 8000)  # une requête dans ces tests


class Coupure(BaseException):
    """Arrêt brutal du programme."""


def reussi(contenu, stop="end_turn", entree=1000, sortie=500, **usage):
    if isinstance(contenu, dict) and "titre_simple" in contenu:
        contenu = {"explique": True, **contenu}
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
        self.tris, self.noter = [], lambda numero: (4, 4, f"sujet {numero}", "Des gens sont concernés.")
        self.a_l_envers = False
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

    def create(self, *, requests=None, **tri):
        if requests is None:
            return self._trier(tri)
        requests = list(requests)
        assert all(re.fullmatch(r"[a-zA-Z0-9_-]{1,64}", r["custom_id"]) for r in requests)
        self.crees.append(requests)
        id_lot = f"msgbatch_{len(self.lots) + 1}"
        self.lots[id_lot] = {
            "reste": self.consultations,
            "resultats": [(r["custom_id"], self.reponses[r["custom_id"]].pop(0)) for r in requests],
        }
        return self._lot(id_lot, "in_progress")

    def _trier(self, params):
        """Tri d'une journée : `noter(numero)` donne vie, concret, sujet et raison, ou None pour oublier le vote."""
        self.tris.append(params)
        notes = [(n, self.noter(n)) for n in range(1, params["messages"][0]["content"].count("<vote ") + 1)]
        cles = ("vie", "concret", "sujet", "raison")
        intitules = re.findall(r"^Intitulé : (.*)$", params["messages"][0]["content"], re.MULTILINE)
        votes = [{"numero": n, "amendement": intitules[n - 1], "doublon_de": 0, "deja_explique": False, **dict(zip(cles, note)), **(note[4] if len(note) > 4 else {})} for n, note in notes if note]
        return Message.model_validate(reussi({"votes": votes})["message"])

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

    @staticmethod
    def preparer(uid, entree):
        schema = SCHEMA_RELECTURE if entree["etape"].startswith("a_relire") else SCHEMA_FICHE
        return f"système {entree['etape']}", f"{uid} {entree['etape']} {entree['motifs']}", schema

    def avancer(self):
        return avancer(
            self.client, self.etat, self.preparer, self.controler, self.noms_cites, self.sauver,
            lambda: self.heure, self.attendre, self.delai,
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


def etapes(client):
    """Étapes demandées dans chaque lot."""
    return [{r["custom_id"]: r["params"]["system"].split()[1] for r in lot} for lot in client.crees]


# --- Parcours d'une fiche ---------------------------------------------------


def test_chemin_ideal_en_deux_lots(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": [reussi(CORRIGEE), reussi(OUI)]})
    assert b.avancer() == {
        "V1": {"fiche": FICHE, "a_verifier": False},
        "V2": {"fiche": CORRIGEE, "a_verifier": False},
    }
    assert etapes(b.client) == [{"V1": "a_rediger", "V2": "a_rediger"}, {"V1": "a_relire", "V2": "a_relire"}]
    assert b.depense == pytest.approx(4 * cout(1000, 500))
    assert b.etat.lot is None
    # Publier et déplacer dans `terminees` revient à l'appelant.
    assert b.etat.en_cours["V1"]["etape"] == "prete" and b.etat.terminees == []


def test_correction_demandee_par_les_controles(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE), reussi(OUI)]})
    b.controler = lambda fiche: ["trop long"] if fiche == FICHE else []
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_corriger"}, {"V1": "a_relire_2"}]
    assert "trop long" in b.client.crees[1][0]["params"]["messages"][0]["content"]


def test_correction_demandee_par_le_relecteur(banc):
    b = banc({"V1": [reussi(FICHE), reussi(NON), reussi(CORRIGEE), reussi(OUI)]})
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}
    assert [e["V1"] for e in etapes(b.client)] == ["a_rediger", "a_relire", "a_corriger", "a_relire_2"]
    assert "situation : parti pris." in b.client.crees[2][0]["params"]["messages"][0]["content"]


def test_second_refus_du_relecteur(banc):
    b = banc({"V1": [reussi(FICHE), reussi(NON), reussi(CORRIGEE), reussi(NON)]})
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}


def test_correction_refusee_par_les_controles(banc):
    b = banc({"V1": [reussi(FICHE), reussi(CORRIGEE)]})
    b.controler = lambda fiche: ["trop long"]
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}


@pytest.mark.parametrize(
    "avis", [{"conforme": True, "motifs": ["situation : parti pris."]}, {"conforme": False, "motifs": []}]
)
def test_avis_contradictoire_jamais_pris_pour_un_accord(banc, avis):
    b = banc({"V1": [reussi(FICHE), reussi(avis), reussi(CORRIGEE), reussi(OUI)]})
    b.avancer()
    assert etapes(b.client)[2] == {"V1": "a_corriger"}
    assert not b.client.crees[2][0]["params"]["messages"][0]["content"].endswith("[]")


def test_un_lot_melange_les_etapes(banc):
    b = banc(
        {"V1": [reussi(FICHE), reussi(OUI)], "V2": [reussi(OUI)], "V3": [reussi(CORRIGEE), reussi(OUI)]},
        en_cours={
            "V1": entree(),
            "V2": entree("a_relire", FICHE),
            "V3": entree("a_corriger", FICHE, ["m"]),
        },
    )
    assert set(b.avancer()) == {"V1", "V2", "V3"}
    assert etapes(b.client) == [
        {"V1": "a_rediger", "V2": "a_relire", "V3": "a_corriger"},
        {"V1": "a_relire", "V3": "a_relire_2"},
    ]


def test_resultats_dans_le_desordre(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": [reussi(CORRIGEE), reussi(OUI)]})
    b.client.a_l_envers = True
    resultat = b.avancer()
    assert resultat["V1"]["fiche"] == FICHE and resultat["V2"]["fiche"] == CORRIGEE


# --- Requêtes ---------------------------------------------------------------


def test_parametres_exacts_et_comptage_identique(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]})
    b.avancer()
    for lot, compte, schema in zip(b.client.crees, b.client.comptes, (SCHEMA_FICHE, SCHEMA_RELECTURE), strict=True):
        params = lot[0]["params"]
        assert set(params) == {"model", "max_tokens", "system", "messages", "output_config"}
        assert params["model"] == "claude-sonnet-5-6" and params["max_tokens"] == 8000
        effort = "low" if schema is SCHEMA_RELECTURE else "medium"
        assert params["output_config"] == {"effort": effort, "format": {"type": "json_schema", "schema": schema}}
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
    "clé manquante": reussi({c: v for c, v in FICHE.items() if c != "situation"}),
    "clé en trop": reussi({**FICHE, "avis": "pour"}),
    "type faux": reussi({**FICHE, "situation": 3}),
    "argument mal formé": reussi({**FICHE, "arguments_pour": [{"texte": "Oui.", "groupes": []}]}),
    "groupes mal formés": reussi({**FICHE, "arguments_pour": [{"accroche": "Une raison", "texte": "Oui.", "groupes": [1]}]}),
    "caractère impossible à écrire": reussi(json.dumps({**FICHE, "situation": "\ud800"})),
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
    b = banc({"V1": [echec, reussi(CORRIGEE), reussi(OUI)]})
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}


@pytest.mark.parametrize("etape", ["a_relire", "a_relire_2", "a_corriger"])
@pytest.mark.parametrize("stop", ["max_tokens", "refusal"])
def test_deux_echecs_gardent_la_fiche_existante_a_verifier(banc, etape, stop):
    contenu = CORRIGEE if etape == "a_corriger" else OUI
    b = banc({"V1": [reussi(contenu, stop=stop)] * 2}, en_cours={"V1": entree(etape, FICHE, ["m"])})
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


@pytest.mark.parametrize("etape", ["a_corriger", "a_relire", "a_relire_2"])
def test_deux_echecs_abandonnent_une_fiche_qui_nomme_un_parti(banc, etape):
    b = banc({"V1": [ERREUR, ERREUR]}, en_cours={"V1": entree(etape, NOMMEE, ["trop long"])})
    nommer(b)
    assert abandonnee(b)


@pytest.mark.parametrize(("etape", "avis"), [("a_relire", OUI), ("a_relire_2", OUI), ("a_relire_2", NON)])
def test_une_relecture_ne_publie_pas_une_fiche_qui_nomme_un_parti(banc, etape, avis):
    b = banc({"V1": [reussi(avis)]}, en_cours={"V1": entree(etape, NOMMEE)})
    nommer(b)
    assert abandonnee(b)


def test_un_nom_retire_par_la_correction_n_empeche_pas_la_publication(banc):
    b = banc({"V1": [reussi(NOMMEE), reussi(CORRIGEE)]})
    nommer(b)
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}  # seulement trop longue
    assert b.etat.abandons == {}


def test_seconde_relecture_defavorable_sans_nom_reste_publiable(banc):
    b = banc({"V1": [reussi({"conforme": False, "motifs": ["situation : nomme le groupe RN."]})]},
             en_cours={"V1": entree("a_relire_2", CORRIGEE)})
    nommer(b)
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": True}}
    assert b.etat.abandons == {}


@pytest.mark.parametrize("avis", [{"conforme": "true", "motifs": []}, {"conforme": 1, "motifs": []}, {"conforme": True}])
def test_avis_mal_forme_n_est_pas_un_accord(banc, avis):
    b = banc({"V1": [reussi(avis)] * 2}, en_cours={"V1": entree("a_relire", FICHE)})
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": True}}


def test_echecs_remis_a_zero_a_chaque_etape(banc):
    b = banc({"V1": [ERREUR, reussi(FICHE), ERREUR, reussi(NON), ERREUR, reussi(CORRIGEE), ERREUR, reussi(OUI)]})
    assert b.avancer() == {"V1": {"fiche": CORRIGEE, "a_verifier": False}}


# --- Reprise ----------------------------------------------------------------


def test_lot_enregistre_avant_toute_attente(banc):
    b = banc({"V1": [reussi(FICHE)]}, consultations=3)
    b.couper_a_l_attente = 1
    with pytest.raises(Coupure):
        b.avancer()
    assert charger(b.chemin).lot == {"id": "msgbatch_1", "etapes": {"V1": "a_rediger"}, "cout_max": MAXIMUM}


def test_coupure_apres_creation_puis_reprise_sans_nouveau_lot(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]})
    b.couper_apres_sauvegarde = 1
    with pytest.raises(Coupure):
        b.avancer()
    assert len(b.client.crees) == 1
    assert b.relancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_relire"}]
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_lot_existant_termine_sans_appel_a_create(banc):
    b = banc({"V1": []}, en_cours={"V1": entree("a_relire", FICHE)}, consultations=2,
             lot={"id": "msgbatch_9", "etapes": {"V1": "a_relire"}, "cout_max": MAXIMUM})
    b.client.lots["msgbatch_9"] = {"reste": 2, "resultats": [("V1", reussi(OUI))]}
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}
    assert b.client.crees == [] and b.client.comptes == []
    assert b.attentes == [60, 60]


def test_coupure_apres_application_des_resultats(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]})
    b.couper_apres_sauvegarde = 2
    with pytest.raises(Coupure):
        b.avancer()
    enregistre = charger(b.chemin)
    assert enregistre.lot is None and enregistre.en_cours["V1"]["etape"] == "a_relire"
    b.relancer()
    assert len(b.client.crees) == 2
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_coupure_pendant_l_application_des_resultats(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": [reussi(CORRIGEE), reussi(OUI)]})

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
    assert len(b.client.crees) == 2
    assert b.depense == pytest.approx(4 * cout(1000, 500))


def test_deux_sauvegardes_par_lot_jamais_d_etat_a_moitie_applique(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": [reussi(FICHE), reussi(OUI)]})
    b.avancer()
    assert [s.lot and s.lot["id"] for s in b.sauvegardes] == ["msgbatch_1", None, "msgbatch_2", None]
    assert [len({e["etape"] for e in s.en_cours.values()}) for s in b.sauvegardes] == [1, 1, 1, 1]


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
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]})
    b.client.pannes_consultation = [introuvable() for _ in range(4)]
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}
    assert len(b.client.crees) == 2 and b.attentes == [60] * 4
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_404_non_consecutifs_ne_perdent_pas_le_lot(banc):
    b = banc({"V1": [reussi(OUI)]}, en_cours={"V1": entree("a_relire", FICHE)})
    panne = erreur_http(500, anthropic.InternalServerError)
    b.client.pannes_consultation = [*(introuvable() for _ in range(4)), panne, *(introuvable() for _ in range(4))]
    assert set(b.avancer()) == {"V1"}
    assert len(b.client.crees) == 1


@pytest.mark.parametrize("nombre, crees, depense", [(4, 1, cout(1000, 500)), (1000, 1, MAXIMUM)])
def test_404_sur_les_resultats_d_un_lot_termine(banc, nombre, crees, depense):
    b = banc({"V1": [reussi(OUI)]}, en_cours={"V1": entree("a_relire", FICHE)})
    b.client.pannes_resultats = [introuvable() for _ in range(nombre)]
    b.avancer()
    assert len(b.client.crees) == crees and len(b.attentes) == 4
    assert b.depense == pytest.approx(depense) and b.etat.lot is None


@pytest.mark.parametrize("archive", [False, True])
def test_lot_herite_perdu(banc, caplog, archive):
    b = banc({"V1": [ERREUR, reussi(FICHE), reussi(OUI)]},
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
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]},
             lot={"id": "msgbatch_9", "etapes": {"V1": "a_rediger"}, "cout_max": 0.5})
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
        "cout_max": pytest.approx(cout(4000, 16_000)),
    }


def test_lot_annule_garde_les_reponses_payees(banc, caplog):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": [ANNULE, ERREUR, reussi(CORRIGEE), reussi(OUI)]},
             consultations=1)
    b.client.annule = True
    with caplog.at_level(logging.WARNING):
        resultat = b.avancer()
    assert set(resultat) == {"V1", "V2"} and not resultat["V2"]["a_verifier"]
    assert etapes(b.client)[1] == {"V1": "a_relire", "V2": "a_rediger"}
    assert "annul" in caplog.text


def test_fiche_prete_d_une_execution_precedente(banc):
    b = banc({}, en_cours={"V1": entree("prete", FICHE, a_verifier=True)})
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": True}}
    assert b.client.crees == [] and b.client.comptes == []
    assert pretes(b.etat) == {"V1": {"fiche": FICHE, "a_verifier": True}}


def test_arret_apres_cinq_heures(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]}, consultations=10_000,
             en_cours={"V0": entree("prete", FICHE, a_verifier=False), "V1": entree()})
    assert b.avancer() == {"V0": {"fiche": FICHE, "a_verifier": False}}
    assert set(b.attentes) == {60} and sum(b.attentes) == 5 * 3600
    assert charger(b.chemin).lot == {"id": "msgbatch_1", "etapes": {"V1": "a_rediger"}, "cout_max": MAXIMUM}
    b.client.lots["msgbatch_1"]["reste"] = b.client.consultations = 0
    assert set(b.relancer()) == {"V0", "V1"}
    assert len(b.client.crees) == 2


def test_cinq_heures_pour_l_ensemble_des_lots(banc):
    """GitHub coupe l'exécution à 350 minutes : le délai ne repart pas à chaque lot."""
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]}, consultations=200)
    assert b.avancer() == {}
    assert sum(b.attentes) == 5 * 3600
    assert b.etat.lot["id"] == "msgbatch_2"


def test_le_delai_est_celui_de_l_appelant(banc, caplog):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]}, consultations=10_000)
    b.delai = timedelta(minutes=25)
    with caplog.at_level(logging.WARNING):
        assert b.avancer() == {}
    assert sum(b.attentes) == 25 * 60
    assert "msgbatch_1" in caplog.text and "5 heures" not in caplog.text
    b.client.lots["msgbatch_1"]["reste"] = b.client.consultations = 0
    assert set(b.relancer()) == {"V1"}
    assert len(b.client.crees) == 2


def test_panne_passagere_pendant_l_attente(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]})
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


# --- Budget -----------------------------------------------------------------


def test_lot_reduit_par_la_fin_puis_arret_sans_appel(banc):
    # Place pour deux requêtes ; le coût réel du premier lot n'en laisse plus aucune.
    b = banc({"V1": [reussi(FICHE, sortie=8000)], "V2": [reussi(FICHE, sortie=8000)], "V3": []},
             depenses={"2026-12": 5.0 - 2.5 * MAXIMUM})
    assert b.avancer() == {}
    assert etapes(b.client) == [{"V1": "a_rediger", "V2": "a_rediger"}]
    assert b.depense <= 5.0
    assert [e["etape"] for e in b.etat.en_cours.values()] == ["a_relire", "a_relire", "a_rediger"]
    assert all(e["echecs"] == 0 for e in b.etat.en_cours.values())


def test_plafond_atteint_rend_les_fiches_pretes(banc):
    b = banc({"V1": [reussi(OUI, sortie=8000)], "V2": [reussi(FICHE, sortie=8000)]},
             en_cours={"V1": entree("a_relire", FICHE), "V2": entree()},
             depenses={"2026-12": 5.0 - 2.5 * MAXIMUM})
    assert b.avancer() == {"V1": {"fiche": FICHE, "a_verifier": False}}
    assert len(b.client.crees) == 1
    assert b.etat.en_cours["V2"]["etape"] == "a_relire"


def test_plafond_deja_atteint_aucun_lot(banc):
    b = banc({"V1": []}, depenses={"2026-12": 5.0 - 0.9 * MAXIMUM})
    assert b.avancer() == {}
    assert b.client.crees == [] and b.etat.lot is None


def test_les_tokens_comptes_entrent_dans_le_cout_maximal(banc):
    b = banc({"V1": []}, depenses={"2026-12": 5.0 - cout(0, 8000) - 0.01}, tokens=20_000)
    assert b.avancer() == {}
    assert b.client.crees == [] and len(b.client.comptes) == 1


def test_nouveau_mois_compteur_neuf(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]}, depenses={"2026-12": 5.0})
    assert b.avancer() == {}
    b.heure = datetime(2027, 1, 1)
    assert set(b.relancer()) == {"V1"}
    assert b.etat.depenses == {"2026-12": 5.0, "2027-01": pytest.approx(2 * cout(1000, 500))}


def test_cout_compte_au_mois_d_enregistrement(banc):
    b = banc({"V1": [reussi(FICHE), reussi(OUI)]}, consultations=2)
    b.heure = datetime(2026, 12, 31, 23, 59)
    b.avancer()
    assert b.etat.depenses == {"2027-01": pytest.approx(2 * cout(1000, 500))}


def test_reponses_rejetees_comptees(banc):
    b = banc({"V1": [reussi(FICHE, stop="refusal"), reussi("illisible")]})
    b.avancer()
    assert b.depense == pytest.approx(2 * cout(1000, 500))


def test_tokens_de_cache_comptes_en_entree(banc):
    b = banc({"V1": [reussi(OUI, cache_creation_input_tokens=300, cache_read_input_tokens=200)]},
             en_cours={"V1": entree("a_relire", FICHE)})
    b.avancer()
    assert b.depense == pytest.approx(cout(1500, 500))


def test_une_fiche_sans_demande_est_laissee_de_cote(banc):
    """`preparer` renvoie None quand la fiche ne peut pas avancer dans cette exécution."""
    b = banc({"V1": [reussi(FICHE), reussi(OUI)], "V2": []})
    preparer = b.preparer
    b.preparer = lambda uid, e: None if uid == "V2" else preparer(uid, e)
    assert list(b.avancer()) == ["V1"]
    assert etapes(b.client) == [{"V1": "a_rediger"}, {"V1": "a_relire"}]
    assert b.etat.en_cours["V2"] == entree()
    b.avancer()
    assert len(b.client.crees) == 2
