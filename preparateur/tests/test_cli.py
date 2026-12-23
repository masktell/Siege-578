import json
import logging
from datetime import date, datetime, timedelta, timezone

import pytest

from siege578 import cli, sources
from siege578 import tri
from siege578.budget import cout, cout_tri
from siege578.cli import ErreurConfiguration, ErreurPreparation, executer, lire_options, main
from siege578.etat import Etat, charger, enregistrer
from siege578.pcloud import ErreurDepot
from tests.test_lots import CORRIGEE, ERREUR, FICHE, NON, OUI, FauxClient, entree, reussi
from tests.test_sources import (
    acteur_json,
    compte_rendu,
    organe_json,
    paragraphe,
    scrutin_json,
    vote_groupe,
    zip_de,
)

MAINTENANT = datetime(2026, 12, 18, 6, 0, tzinfo=timezone.utc)
CODE = "kZsecretXYZ"
LIEN = f"https://u.pcloud.link/#page=puplink&code={CODE}"
DEBAT = (
    '<point nivpoint="1"><texte>Projet de loi logement</texte>'
    + paragraphe("PA1", "M. Jean Dupont", "L'amendement n° 12 est défendu.")
    + paragraphe("PA2", "Mme la présidente", "Voici le résultat du scrutin : Nombre de votants 56 "
                 "Pour l'adoption 22 Contre 30")
    + "</point>"
)
SANS_DEBAT = object()


def sujet(nom):
    """« V1 » pour « 2026-12-01_titre_V1-0123456789ab.json », « index » pour « index-….json »."""
    return nom.rpartition("_")[2].split("-")[0]


class FauxDepot:
    def __init__(self):
        self.fichiers = []
        self.refuser = None  # début du nom d'un fichier refusé
        self.a_chaque_depot = lambda: None

    def deposer(self, nom, contenu):
        self.a_chaque_depot()
        if self.refuser is not None and sujet(nom).startswith(self.refuser.rstrip("-")):
            raise ErreurDepot("pCloud ne répond pas.")
        self.fichiers.append((nom, contenu))

    @property
    def noms(self):
        return [nom for nom, _ in self.fichiers]

    def deposer_lot(self, fichiers):
        for nom, contenu in fichiers:
            self.deposer(nom, contenu)

    def contenu(self, debut):
        return json.loads([c for nom, c in self.fichiers if sujet(nom) == debut.rstrip("-")][-1])


class Monde:
    """Archives miniatures, faux client, faux dépôt et état sur disque."""

    def __init__(self, racine):
        self.racine = racine
        self.chemin = racine / "donnees" / "etat.json"
        self.scrutins, self.seances = {}, {}
        self.organes = {"PO845401": organe_json("PO845401")}
        self.depot = FauxDepot()
        self.client = FauxClient({})
        self.clients = self.depots = 0
        self.maintenant = MAINTENANT

    def scrutin(self, numero, jour, debat=DEBAT, groupes=None):
        uid, seance = f"V{numero}", f"S{numero}"
        brut = scrutin_json(uid, str(numero), groupes)
        brut["scrutin"] |= {"dateScrutin": jour, "seanceRef": seance}
        self.scrutins[uid] = brut
        if debat is not SANS_DEBAT:
            self.seances[seance] = compte_rendu(seance, debat)
        return uid

    def reponses(self, *uids, suite=None):
        self.client.reponses |= {uid: list(suite or [reussi(FICHE), reussi(OUI)]) for uid in uids}

    def archives(self):
        dossier = self.racine / "archives"
        dossier.mkdir(exist_ok=True)
        zip_de(dossier / "scrutins.zip", {f"json/{u}.json": json.dumps(b) for u, b in self.scrutins.items()})
        zip_de(dossier / "cr.zip", {f"xml/{s}.xml": x for s, x in self.seances.items()})
        mandat = {"typeOrgane": "GP", "dateFin": None, "organes": {"organeRef": "PO845401"}}
        zip_de(dossier / "amo.zip", {
            "json/acteur/PA1.json": acteur_json("PA1", mandat),
            **{f"json/organe/{ref}.json": organe for ref, organe in self.organes.items()},
        })
        return dossier

    def creer_client(self):
        self.clients += 1
        return self.client

    def creer_depot(self):
        self.depots += 1
        return self.depot

    def attendre(self, secondes):
        self.maintenant += timedelta(seconds=secondes)

    def lancer(self, *arguments, mode="test", **remplacements):
        outils = {
            "creer_client": self.creer_client, "creer_depot": self.creer_depot,
            "maintenant": lambda: self.maintenant, "attendre": self.attendre, "archives": self.archives,
        } | remplacements
        executer(lire_options(["--mode", mode, "--racine", str(self.racine), *arguments]), **outils)

    @property
    def etat(self):
        return charger(self.chemin)

    def partir_de(self, **champs):
        enregistrer(Etat(**champs), self.chemin)


@pytest.fixture
def monde(tmp_path, caplog, monkeypatch):
    monkeypatch.setattr(tri, "DEBAT_MIN", 0)  # les débats d'essai sont courts
    caplog.set_level(logging.INFO)
    return Monde(tmp_path)


# --- Parcours ---------------------------------------------------------------


def test_parcours_complet_en_mode_test(monde, caplog):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-12-08")
    monde.scrutin(3, "2026-10-01")  # hors des 30 jours
    monde.reponses("V1", "V2")
    monde.lancer()

    etat = monde.etat
    assert etat.periodes == {"2026-S49": ["V1"], "2026-S50": ["V2"]}
    assert (etat.en_cours, etat.lot, sorted(etat.terminees)) == ({}, None, ["V1", "V2"])
    assert [sujet(n) for n in monde.depot.noms] == ["V1", "V2", "seance", "seance", "groupes", "index"]
    v1, v2, seance1, seance2, groupes, _ = monde.depot.noms
    assert etat.publies == {
        "V1": {"loi_id": "DLR5L17N55071", "loi_titre": "Le logement", "date": "2026-12-01", "fichier": v1,
               "categorie": "environnement", "votes": v1,
               "seance": seance1, "debat": [1, 3]},
        "V2": {"loi_id": "DLR5L17N55071", "loi_titre": "Le logement", "date": "2026-12-08", "fichier": v2,
               "categorie": "environnement", "votes": v2,
               "seance": seance2, "debat": [1, 3]},
    }
    assert etat.fichier_groupes == groupes
    index = monde.depot.contenu("index-")
    assert index["groupes"] == groupes
    assert [s["fichier"] for loi in index["lois"] for s in loi["scrutins"]] == [v2, v1]
    fiche = monde.depot.contenu("V1-")
    assert (fiche["fiche"], fiche["debat_trouve"], fiche["a_verifier"]) == (FICHE, True, False)
    assert monde.depot.contenu("groupes-") == {
        "PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"},
        "PO800490": {"nom": "Ancien groupe", "sigle": "?", "couleur": "#8D949A"},
    }
    bilan = caplog.messages[-1]
    for attendu in (
        "2 scrutin(s) choisi(s)", "2 débat(s) trouvé(s)", "2 fiche(s) déposée(s)", "0 à vérifier", "0 abandon(s)",
        f"{etat.depenses['2026-12']:.4f} $",
    ):
        assert attendu in bilan


def test_le_passage_et_la_loi_sont_envoyes_a_claude(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1", suite=[reussi(FICHE), reussi(NON), reussi(FICHE), reussi(OUI)])
    monde.lancer()
    redaction, relecture, correction, relecture_2 = [
        lot[0]["params"]["messages"][0]["content"] for lot in monde.client.crees
    ]
    for message in (redaction, relecture, correction, relecture_2):
        assert "M. Jean Dupont (RN) : L'amendement n° 12 est défendu." in message
        assert "Nombre de votants" not in message
    assert "Loi : Le logement" in redaction and "- RN : Rassemblement National" in redaction
    assert "situation : parti pris." in correction
    assert "<fiche>" in relecture and "<fiche>" in relecture_2


def test_une_fiche_mal_notee_est_corrigee_puis_signalee(monde, caplog):
    monde.scrutin(1, "2026-12-01")
    trop = {**FICHE, "situation": "mot " * 450}  # le contrôle sans IA la refuse
    monde.reponses("V1", suite=[reussi(trop), reussi(FICHE), reussi(NON)])
    monde.lancer()
    assert monde.depot.contenu("V1-")["a_verifier"] is True
    assert monde.etat.remarques["V1"] and "V1 à vérifier : " in caplog.text
    assert "1 à vérifier" in caplog.messages[-1]


def test_relance_sans_nouveaute(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")
    monde.lancer()
    avant, fichiers = monde.chemin.read_bytes(), list(monde.depot.fichiers)

    def interdit():
        raise AssertionError("la clé Claude ne doit pas être demandée")

    monde.lancer(creer_client=interdit)
    assert monde.depot.fichiers == fichiers
    assert monde.chemin.read_bytes() == avant


def test_l_index_garde_les_anciennes_fiches_et_les_groupes_inchanges(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")
    monde.lancer()
    groupes = monde.etat.fichier_groupes
    monde.scrutin(2, "2026-12-08")
    monde.reponses("V2")
    monde.maintenant += timedelta(days=1)
    monde.lancer()
    assert [sujet(n) for n in monde.depot.noms[4:]] == ["V2", "seance", "index"]
    index = monde.depot.contenu("index-")
    assert index["groupes"] == groupes
    assert [s["uid"] for loi in index["lois"] for s in loi["scrutins"]] == ["V2", "V1"]


# --- Pannes et reprises -----------------------------------------------------


@pytest.mark.parametrize("refuse", ["V2", "seance", "groupes", "index"])
def test_echec_d_un_depot_puis_reprise_sans_claude(monde, refuse):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-12-08")
    monde.reponses("V1", "V2")
    monde.depot.refuser = refuse
    with pytest.raises(ErreurDepot):
        monde.lancer()
    etat = monde.etat
    assert {e["etape"] for e in etat.en_cours.values()} == {"prete"} and len(etat.en_cours) == 2
    assert (etat.terminees, etat.publies, etat.fichier_groupes) == ([], {}, None)

    monde.depot = FauxDepot()
    clients = monde.clients
    monde.lancer()
    assert monde.clients == clients
    assert [sujet(n) for n in monde.depot.noms] == ["V1", "V2", "seance", "seance", "groupes", "index"]
    assert (monde.etat.en_cours, sorted(monde.etat.terminees)) == ({}, ["V1", "V2"])


def test_une_fiche_n_est_terminee_qu_apres_l_index(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")
    vus = []
    monde.depot.a_chaque_depot = lambda: vus.append((monde.etat.en_cours["V1"]["etape"], monde.etat.terminees))
    monde.lancer()
    assert vus == [("prete", [])] * 4


def test_exception_de_claude_les_fiches_pretes_sont_deposees(monde):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-12-08")
    monde.partir_de(
        periodes={"2026-S49": ["V1"], "2026-S50": ["V2"]},
        en_cours={"V1": entree("prete", FICHE, a_verifier=False), "V2": entree()},
    )
    monde.client.panne_comptage = RuntimeError("imprévu")
    with pytest.raises(RuntimeError, match="imprévu"):
        monde.lancer()
    assert [sujet(n) for n in monde.depot.noms] == ["V1", "seance", "groupes", "index"]
    assert monde.etat.terminees == ["V1"]
    assert list(monde.etat.en_cours) == ["V2"]


def test_cle_absente_les_fiches_pretes_sont_deposees(monde):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-12-08")
    monde.partir_de(en_cours={"V1": entree("prete", FICHE, a_verifier=False)}, periodes={"2026-S49": ["V1"]})

    def sans_cle():
        raise ErreurConfiguration("ANTHROPIC_API_KEY manque.")

    with pytest.raises(ErreurConfiguration):
        monde.lancer(creer_client=sans_cle)
    assert monde.etat.terminees == ["V1"]


def test_lien_absent_aucun_appel_ni_tirage(monde):
    monde.scrutin(1, "2026-12-01")

    def sans_lien():
        raise ErreurConfiguration("PCLOUD_LIEN_DEPOT manque.")

    with pytest.raises(ErreurConfiguration):
        monde.lancer(creer_depot=sans_lien)
    assert monde.clients == 0 and not monde.client.crees
    assert not monde.chemin.exists()


def test_reprise_d_un_lot_en_cours(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")
    monde.client.consultations = 400  # plus de 5 heures
    monde.lancer()
    assert monde.etat.lot["id"] == "msgbatch_1" and not monde.depot.fichiers
    monde.client.lots["msgbatch_1"]["reste"] = monde.client.consultations = 0
    monde.lancer()
    assert len(monde.client.crees) == 2  # rédaction, puis relecture
    assert monde.etat.terminees == ["V1"]


@pytest.mark.parametrize(("mode", "minutes"), [("test", 300), ("normal", 300)])
def test_attente_selon_le_mode_puis_reprise(monde, mode, minutes):
    monde.scrutin(1, "2026-12-01")
    monde.partir_de(date_activation="2026-12-01")
    monde.reponses("V1")
    monde.client.consultations = 400
    monde.lancer(mode=mode)
    assert monde.maintenant - MAINTENANT == timedelta(minutes=minutes)
    assert monde.etat.lot["id"] == "msgbatch_1" and not monde.depot.fichiers
    monde.client.lots["msgbatch_1"]["reste"] = monde.client.consultations = 0
    monde.lancer(mode=mode)
    assert len(monde.client.crees) == 2 and monde.etat.terminees == ["V1"]


def test_une_fiche_qui_nomme_un_parti_n_est_pas_deposee(monde, caplog):
    for numero, jour in ((1, "2026-12-01"), (2, "2026-12-08")):
        monde.scrutin(numero, jour)
    nommee = {**FICHE, "situation": "Le Rassemblement National défend cet article."}
    monde.reponses("V1", suite=[reussi(nommee), reussi(nommee)])
    monde.reponses("V2")
    monde.lancer()
    assert list(monde.etat.abandons) == ["V1"] and monde.etat.terminees == ["V2"]
    assert [sujet(n) for n in monde.depot.noms] == ["V2", "seance", "groupes", "index"]
    assert "1 abandon(s)" in caplog.messages[-1]


def test_une_fiche_prete_attend_le_retour_de_son_scrutin(monde, caplog):
    monde.scrutin(1, "2026-10-01")
    monde.scrutin(2, "2026-10-02")
    fiches = {uid: entree("prete", FICHE, a_verifier=False) for uid in ("V1", "V2")}
    monde.partir_de(en_cours=fiches)
    absent = monde.scrutins.pop("V1")
    monde.lancer()
    etat = monde.etat
    assert (etat.en_cours, etat.abandons, etat.terminees) == ({"V1": fiches["V1"]}, {}, ["V2"])
    assert any(r.levelno == logging.WARNING and "V1" in r.message for r in caplog.records)
    assert "1 fiche(s) en attente d'un scrutin absent" in caplog.messages[-1]

    monde.scrutins["V1"] = absent
    monde.lancer()
    assert (monde.etat.en_cours, monde.etat.terminees, monde.clients) == ({}, ["V2", "V1"], 0)
    assert "0 fiche(s) en attente d'un scrutin absent" in caplog.messages[-1]


def test_une_fiche_a_rediger_absente_ne_bloque_pas_les_autres(monde):
    monde.scrutin(1, "2026-10-01")
    monde.partir_de(en_cours={"V9": entree(), "V1": entree()})
    monde.reponses("V1")
    monde.lancer()
    assert [[r["custom_id"] for r in lot] for lot in monde.client.crees] == [["V1"], ["V1"]]
    assert (monde.etat.en_cours, monde.etat.terminees) == ({"V9": entree()}, ["V1"])
    clients = monde.clients
    monde.lancer()  # il ne reste qu'elle : ni clé, ni lot, ni boucle
    assert monde.clients == clients and len(monde.client.crees) == 2
    monde.scrutin(9, "2026-10-02")
    monde.reponses("V9")
    monde.lancer()
    assert monde.etat.terminees == ["V1", "V9"]


def test_le_lot_d_un_scrutin_absent_est_applique(monde):
    monde.scrutin(1, "2026-10-01")
    monde.client.lots["msgbatch_1"] = {
        "reste": 0, "resultats": [("V9", reussi(FICHE)), ("V1", reussi(FICHE))],
    }
    lot = {"id": "msgbatch_1", "etapes": {"V9": "a_rediger", "V1": "a_rediger"}, "cout_max": 0.1}
    monde.partir_de(en_cours={"V9": entree(), "V1": entree()}, lot=lot)
    monde.reponses("V1", "V9", suite=[reussi(OUI)])
    monde.lancer()
    etat = monde.etat
    assert (etat.lot, etat.abandons, etat.terminees) == (None, {}, ["V1"])
    assert (etat.en_cours["V9"]["etape"], etat.en_cours["V9"]["fiche"]) == ("a_relire", FICHE)
    assert etat.depenses["2026-12"] == pytest.approx(3 * cout(1000, 500))
    monde.scrutin(9, "2026-10-02")
    monde.lancer()
    assert monde.etat.terminees == ["V1", "V9"]


@pytest.mark.parametrize("fonction", ["extraire_passage", "prompt_redaction"])
def test_une_preparation_impossible_n_empeche_pas_les_autres(monde, monkeypatch, caplog, fonction):
    for numero, jour in ((1, "2026-12-01"), (2, "2026-12-08"), (3, "2026-12-15")):
        monde.scrutin(numero, jour)
    monde.partir_de(en_cours={"V1": entree("prete", FICHE, a_verifier=False)}, periodes={"2026-S49": ["V1"]})
    monde.reponses("V2", "V3")
    vraie = getattr(cli, fonction)

    def casse(s, *reste):
        if s.uid == "V2":
            raise ValueError("titre imprévu")
        return vraie(s, *reste)

    with monkeypatch.context() as m:
        m.setattr(cli, fonction, casse)
        with pytest.raises(ErreurPreparation, match="V2"):
            monde.lancer()
    etat = monde.etat
    assert (etat.terminees, etat.en_cours, etat.abandons) == (["V1", "V3"], {"V2": entree()}, {})
    assert any(r.levelno == logging.ERROR and "V2" in r.message and "titre imprévu" in r.message for r in caplog.records)
    assert "1 erreur(s) de préparation" in caplog.messages[-1]
    monde.lancer()
    assert monde.etat.terminees == ["V1", "V3", "V2"]


# --- Débat employé pour la fiche --------------------------------------------


def test_debat_paru_entre_la_redaction_et_le_depot(monde):
    monde.scrutin(1, "2026-12-01", SANS_DEBAT)
    monde.reponses("V1")
    monde.depot.refuser = "index"
    with pytest.raises(ErreurDepot):
        monde.lancer()
    monde.seances["S1"] = compte_rendu("S1", DEBAT)
    monde.depot = FauxDepot()
    monde.lancer()
    assert monde.depot.contenu("V1-")["debat_trouve"] is False


def test_debat_paru_pendant_le_lot_de_redaction(monde):
    monde.scrutin(1, "2026-12-01", SANS_DEBAT)
    monde.reponses("V1")
    monde.client.consultations = 400  # plus de 5 heures
    monde.lancer()
    monde.seances["S1"] = compte_rendu("S1", DEBAT)
    monde.client.lots["msgbatch_1"]["reste"] = monde.client.consultations = 0
    monde.lancer()
    assert monde.depot.contenu("V1-")["debat_trouve"] is False


@pytest.mark.parametrize(
    ("reponses", "fiche", "debat"),
    [([reussi(CORRIGEE), reussi(OUI)], CORRIGEE, True), ([ERREUR, ERREUR], FICHE, False)],
)
def test_la_correction_relit_le_debat(monde, reponses, fiche, debat):
    """Le débat compte s'il a servi à la fiche publiée, donc pas si la correction a échoué."""
    monde.scrutin(1, "2026-12-01")
    monde.partir_de(
        en_cours={"V1": entree("a_corriger", FICHE, ["situation : vague."], debat_trouve=False)},
        periodes={"2026-S49": ["V1"]},
    )
    monde.reponses("V1", suite=reponses)
    monde.lancer()
    publie = monde.depot.contenu("V1-")
    assert (publie["fiche"], publie["debat_trouve"]) == (fiche, debat)


# --- Groupes ----------------------------------------------------------------


def test_un_groupe_disparu_garde_son_nom(monde):
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")
    monde.lancer()
    monde.organes = {"PO2": organe_json("PO2")}  # le groupe RN n'est plus dans l'annuaire
    del monde.scrutins["V1"]  # et sa fiche publiée n'est plus dans les archives
    monde.scrutin(2, "2026-12-08", groupes=[vote_groupe("PO2", "pour", 3, 0, 0), vote_groupe("PO0", "pour", 1, 0, 0)])
    monde.scrutin(3, "2026-10-01", groupes=[vote_groupe("PO3", "pour", 3, 0, 0)])  # jamais publié
    monde.reponses("V2")
    monde.lancer()
    groupes = monde.depot.contenu("groupes-")
    assert {ref: g["nom"] for ref, g in groupes.items()} == {
        "PO845401": "Rassemblement National", "PO2": "Rassemblement National",
        "PO800490": "Ancien groupe", "PO0": "Ancien groupe",
    }


def test_les_groupes_sont_retenus_meme_sans_fiche(monde):
    monde.scrutin(1, "2026-10-01")
    monde.lancer()
    monde.organes = {}
    monde.lancer()
    assert monde.etat.groupes == {
        "PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"}
    }


# --- Archives et tirage -----------------------------------------------------


def test_des_archives_vides_arretent_tout(monde):
    monde.partir_de(en_cours={"V9": entree()})
    avant = monde.chemin.read_bytes()
    with pytest.raises(sources.ErreurSource):
        monde.lancer()
    assert monde.chemin.read_bytes() == avant


def test_un_scrutin_deja_traite_n_est_pas_refait(monde):
    for numero, jour in ((1, "2026-12-01"), (2, "2026-12-08"), (3, "2026-12-09")):
        monde.scrutin(numero, jour)
    monde.partir_de(terminees=["V1"], abandons={"V2": "raison"}, date_activation="2026-12-01")
    monde.reponses("V3")
    monde.lancer(mode="normal")
    assert [[r["custom_id"] for r in lot] for lot in monde.client.crees] == [["V3"], ["V3"]]
    assert monde.etat.periodes == {"2026-12-01": [], "2026-12-08": [], "2026-12-09": ["V3"]}


def test_l_etat_est_enregistre_avant_le_premier_appel(monde):
    monde.scrutin(1, "2026-12-01")
    monde.client.panne_comptage = RuntimeError("imprévu")
    with pytest.raises(RuntimeError):
        monde.lancer()
    assert monde.etat.periodes == {"2026-S49": ["V1"]}
    assert monde.etat.en_cours == {"V1": entree()}


# --- Comptes rendus manquants -----------------------------------------------


def test_compte_rendu_manquant_reporte_puis_traite_au_septieme_jour(monde, caplog):
    monde.scrutin(1, "2026-12-14", SANS_DEBAT)
    monde.scrutin(2, "2026-12-14")  # même jour : toute la période attend
    monde.maintenant = datetime(2026, 12, 20, 23, 0, tzinfo=timezone.utc)
    monde.lancer("--depuis", "2026-12-14", mode="normal")
    assert (monde.etat.periodes, monde.etat.en_cours) == ({}, {})
    assert not monde.depot.fichiers and monde.clients == 0
    assert "Période 2026-12-14 reportée" in caplog.text

    monde.maintenant = datetime(2026, 12, 21, 6, 0, tzinfo=timezone.utc)
    sans = {**FICHE, "arguments_pour": [], "arguments_contre_fond": []}
    monde.reponses("V1", "V2", suite=[reussi(sans), reussi(OUI)])
    monde.lancer(mode="normal")
    assert sorted(monde.etat.periodes["2026-12-14"]) == ["V1", "V2"]
    assert monde.depot.contenu("V1-")["debat_trouve"] is False
    assert monde.depot.contenu("V2-")["debat_trouve"] is True
    assert "1 débat(s) trouvé(s)" in caplog.messages[-1]


def test_seules_les_seances_utiles_sont_lues(monde, monkeypatch):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-10-01")
    monde.scrutin(3, "2026-10-02")
    monde.partir_de(en_cours={"V3": entree("prete", FICHE, a_verifier=False)})
    monde.reponses("V1")
    lues = []
    lire = cli.lire_comptes_rendus
    monkeypatch.setattr(cli, "lire_comptes_rendus", lambda z, seances: lues.append(set(seances)) or lire(z, seances))
    monde.lancer()
    assert lues == [{"S1", "S3"}] * 2  # pour les fiches, puis pour les séances à déposer


# --- Mode normal ------------------------------------------------------------


@pytest.mark.parametrize(
    ("arguments", "activation", "jours"),
    [((), "2026-12-18", []), (("--depuis", "2026-12-08"), "2026-12-08", ["2026-12-08", "2026-12-09"])],
)
def test_premier_lancement_normal(monde, arguments, activation, jours):
    for numero, jour in ((1, "2026-12-01"), (2, "2026-12-08"), (3, "2026-12-09")):
        monde.scrutin(numero, jour)
    monde.reponses("V2", "V3")
    monde.lancer(*arguments, mode="normal")
    assert monde.etat.date_activation == activation
    assert sorted(monde.etat.periodes) == jours


def test_lancements_normaux_suivants(monde):
    for numero, jour in ((1, "2026-12-01"), (2, "2026-12-08"), (3, "2026-12-09")):
        monde.scrutin(numero, jour)
    monde.partir_de(date_activation="2026-12-09")
    monde.reponses("V1", "V2", "V3")
    monde.lancer(mode="normal")
    assert sorted(monde.etat.periodes) == ["2026-12-09"]
    monde.lancer("--depuis", "2026-12-08", mode="normal")  # rattrapage à la demande
    assert sorted(monde.etat.periodes) == ["2026-12-08", "2026-12-09"]
    assert monde.etat.date_activation == "2026-12-09"


def test_une_journee_attend_l_avant_veille_et_des_donnees_completes(monde, monkeypatch):
    for numero, jour in ((1, "2026-12-15"), (2, "2026-12-16"), (3, "2026-12-17")):
        monde.scrutin(numero, jour)
    monde.partir_de(date_activation="2026-12-15")
    monde.reponses("V1", "V2", "V3")
    fabriquee = [date(2026, 12, 16)]
    monkeypatch.setattr("siege578.cli.date_archive", lambda zip_: fabriquee[0])
    monde.lancer(mode="normal")
    assert sorted(monde.etat.periodes) == ["2026-12-15"]
    fabriquee[0] = date(2026, 12, 19)
    monde.lancer(mode="normal")
    assert sorted(monde.etat.periodes) == ["2026-12-15", "2026-12-16"]  # le 17 est la veille


def test_les_votes_assez_concrets_sont_gardes_sans_nombre_fixe(monde):
    """Notes : 1 trop faible, 2 et 3 sur la même question, 4 gardé ; le texte entier est pris d'office."""
    uids = [monde.scrutin(n, "2026-12-08") for n in range(1, 6)]
    monde.scrutins["V5"]["scrutin"]["titre"] = "l'ensemble de la proposition de loi sur l'eau."
    notes = {1: (4, 2, "a", "x"), 2: (3, 3, "durée", "x"), 3: (4, 3, "Durée", "Les locataires paient moins."), 4: (3, 4, "b", "x")}
    monde.client.noter = notes.get
    monde.reponses(*uids)
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.etat.periodes == {"2026-12-08": ["V3", "V4", "V5"]} and len(monde.client.tris) == 1
    assert monde.depot.contenu("V3-")["raison"] == "Les locataires paient moins."
    assert monde.depot.contenu("V5-")["raison"] == "Vote sur l'ensemble d'un texte."
    assert monde.etat.raisons == {}


def test_une_journee_garde_cinq_votes_au_plus_les_mieux_notes(monde):
    uids = [monde.scrutin(n, "2026-12-08") for n in range(1, 14)]
    monde.scrutins["V13"]["scrutin"]["titre"] = "l'ensemble de la proposition de loi sur l'eau."
    for uid in uids:  # chacun sa loi
        monde.scrutins[uid]["scrutin"]["objet"] = {"dossierLegislatif": {"libelle": f"Loi sur l'eau {uid}", "dossierRef": f"D{uid}"}}
    # Les votes sont numérotés dans l'ordre des uid : V1, V10, V11, V12, V2, V3, V4…
    monde.client.noter = lambda n: (4 if n in (1, 2, 5, 7) else 3, 3, f"sujet {n}", "x")
    monde.reponses(*uids)
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    gardes = monde.etat.periodes["2026-12-08"]
    assert set(gardes) == {"V13", "V1", "V10", "V2", "V4"}


def test_un_vote_que_le_debat_n_explique_pas_est_ecarte_meme_d_office(monde, monkeypatch, caplog):
    monde.scrutin(1, "2026-12-08")
    monde.scrutin(2, "2026-12-08", SANS_DEBAT)
    for uid in ("V1", "V2"):
        monde.scrutins[uid]["scrutin"]["titre"] = "l'ensemble de la proposition de loi sur l'eau."
    monkeypatch.setattr(tri, "DEBAT_MIN", 10)
    monde.reponses("V1")
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.etat.periodes == {"2026-12-08": ["V1"]} and monde.etat.terminees == ["V1"]
    assert "écarté(s) : V2" in caplog.text


def test_une_fiche_que_l_ia_dit_inexpliquee_n_est_ni_relue_ni_deposee(monde):
    monde.scrutin(1, "2026-12-08")
    monde.reponses("V1", suite=[reussi({**FICHE, "explique": False})])
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert "n'explique pas" in monde.etat.abandons["V1"] and not monde.etat.publies and len(monde.client.crees) == 1
    monde.lancer(mode="normal")
    assert len(monde.client.crees) == 1  # jamais repayée


def test_une_question_deja_expliquee_n_est_pas_reposee(monde):
    for n, jour in ((1, "2026-12-08"), (2, "2026-12-09"), (3, "2026-12-09"), (4, "2026-12-09")):
        monde.scrutin(n, jour)
    monde.reponses("V1", "V2", "V3", "V4")
    monde.maintenant = datetime(2026, 12, 10, 6, 0, tzinfo=timezone.utc)
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    monde.maintenant = datetime(2026, 12, 14, 6, 0, tzinfo=timezone.utc)
    notes = {1: (4, 4, "a", "x", {"deja_explique": True}), 2: (3, 3, "b", "x"), 3: (4, 4, "c", "x", {"doublon_de": 2})}
    monde.client.noter = notes.get
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.etat.periodes == {"2026-12-08": ["V1"], "2026-12-09": ["V4"]}
    assert ["<deja_expliques>" in t["messages"][0]["content"] for t in monde.client.tris] == [False, True]


def test_une_journee_sans_vote_concret_ne_donne_aucune_fiche(monde):
    monde.scrutin(1, "2026-12-08")
    monde.client.noter = lambda n: (2, 4, "a", "x")
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.etat.periodes == {"2026-12-08": []} and not monde.client.crees
    assert monde.etat.depenses["2026-12"] == pytest.approx(cout_tri(1000, 500))
    monde.lancer(mode="normal")
    assert len(monde.client.tris) == 1  # la journée n'est pas payée deux fois


def test_un_tri_inutilisable_est_paye_puis_refait_sans_bloquer_les_autres_jours(monde):
    monde.scrutin(1, "2026-12-08")
    monde.scrutin(2, "2026-12-09")
    monde.reponses("V1", "V2")
    notes = [None, (4, 4, "a", "x")]
    monde.client.noter = lambda n: notes.pop(0)
    with pytest.raises(ValueError, match="tri inutilisable"):
        monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert (monde.etat.periodes, monde.etat.terminees) == ({"2026-12-09": ["V2"]}, ["V2"])
    monde.client.noter = lambda n: (4, 4, "a", "x")
    monde.lancer(mode="normal")
    assert monde.etat.terminees == ["V2", "V1"] and len(monde.client.tris) == 3


def test_un_tri_qui_confond_deux_amendements_est_refuse(monde):
    monde.scrutin(1, "2026-12-08")
    monde.client.noter = lambda n: (4, 4, "a", "x", {"amendement": "99"})
    with pytest.raises(ValueError, match="confondu"):
        monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.etat.periodes == {}


def test_le_tri_attend_sous_le_plafond(monde, caplog):
    monde.scrutin(1, "2026-12-08")
    monde.partir_de(date_activation="2026-12-08", depenses={"2026-12": 4.999})
    monde.lancer(mode="normal")
    assert (monde.etat.periodes, monde.client.tris) == ({}, [])
    assert "le tri du 2026-12-08 attendra" in caplog.text


def test_une_raison_qui_nomme_un_parti_n_est_pas_montree(monde):
    monde.scrutin(1, "2026-12-08")
    monde.client.noter = lambda n: (4, 4, "a", "Le RN veut aider les locataires.")
    monde.reponses("V1")
    monde.lancer("--depuis", "2026-12-08", mode="normal")
    assert monde.depot.contenu("V1-")["raison"] == ""


def test_mode_test_un_scrutin_par_semaine_et_cinq_au_total(monde):
    # 30 jours à cheval sur six semaines, trois scrutins dans chacune.
    monde.maintenant = datetime(2026, 12, 21, 6, 0, tzinfo=timezone.utc)
    jours = ["2026-11-22", "2026-11-24", "2026-12-01", "2026-12-08", "2026-12-15", "2026-12-21"]
    uids = [monde.scrutin(10 * i + n, jour) for i, jour in enumerate(jours) for n in range(3)]
    monde.reponses(*uids)
    monde.lancer()
    tirees = {f"2026-S{n}" for n in range(48, 53)}  # la plus ancienne semaine est laissée
    assert set(monde.etat.periodes) == tirees
    assert len(monde.etat.terminees) == 5

    monde.reponses(monde.scrutin(99, "2026-12-29"))
    monde.maintenant = datetime(2026, 12, 30, 6, 0, tzinfo=timezone.utc)
    monde.lancer()
    assert set(monde.etat.periodes) == tirees


# --- Essai pCloud et essai à blanc ------------------------------------------


def interdit(*_):
    raise AssertionError("appel interdit")


def test_essai_pcloud_sans_claude_ni_archive(monde):
    monde.lancer(mode="essai-pcloud", creer_client=interdit, archives=interdit)
    assert monde.depot.noms == ["essai-20261218T060000Z.json"]
    assert json.loads(monde.depot.fichiers[0][1])
    assert not monde.chemin.exists()


def test_a_blanc_sans_secret_ni_ecriture(monde, caplog):
    monde.scrutin(1, "2026-12-01")
    monde.scrutin(2, "2026-12-17", SANS_DEBAT)
    monde.partir_de(en_cours={"V9": entree()})
    avant = monde.chemin.read_bytes()
    monde.lancer("--a-blanc", creer_client=interdit, creer_depot=interdit)
    assert monde.chemin.read_bytes() == avant
    for attendu in ("2026-S49", "V1", "Le logement", "l'amendement n° 12 de M. X.", "L'amendement n° 12 est défendu.",
                    "2026-S51"):
        assert attendu in caplog.text


# --- Ligne de commande ------------------------------------------------------


@pytest.fixture
def en_ligne(monde, monkeypatch):
    """`main` avec de vraies fabriques, sans réseau."""
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    monkeypatch.delenv("PCLOUD_LIEN_DEPOT", raising=False)
    monkeypatch.setattr("urllib.request.urlopen", interdit)

    def lancer(*arguments):
        return main(["--racine", str(monde.racine), *arguments])

    return lancer


def aujourdhui(jours=0):
    return (datetime.now(timezone.utc).date() - timedelta(days=jours)).isoformat()


def test_lien_absent_code_2(en_ligne, caplog):
    assert en_ligne("--mode", "essai-pcloud") == 2
    assert en_ligne("--mode", "test") == 2
    assert "PCLOUD_LIEN_DEPOT" in caplog.text


def test_lien_illisible_code_2(en_ligne, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", f"https://u.pcloud.link/{CODE}")
    assert en_ligne("--mode", "essai-pcloud") == 2
    assert CODE not in caplog.text


def test_cle_absente_code_2(en_ligne, monde, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", LIEN)
    monde.scrutin(1, aujourdhui(10))
    assert en_ligne("--mode", "test", "--archives", str(monde.archives())) == 2
    assert "ANTHROPIC_API_KEY" in caplog.text
    assert CODE not in caplog.text and CODE not in monde.chemin.read_text(encoding="utf-8")


def test_a_blanc_avec_des_archives_locales(en_ligne, monde, caplog):
    monde.scrutin(1, aujourdhui(10))
    assert en_ligne("--mode", "test", "--a-blanc", "--archives", str(monde.archives())) == 0
    assert "V1" in caplog.text and not monde.chemin.exists()


def test_archives_telechargees_par_defaut(en_ligne, monde, monkeypatch):
    monde.scrutin(1, aujourdhui(10))
    dossiers = []
    monkeypatch.setattr(cli, "telecharger", lambda dossier: dossiers.append(dossier) or monde.archives())
    monde.archives()
    assert en_ligne("--mode", "test", "--a-blanc") == 0
    assert dossiers == [monde.racine / "archives"]  # des archives anciennes sont remplacées


def test_erreur_de_l_execution_code_1_sans_secret(en_ligne, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", LIEN)
    monkeypatch.setattr("siege578.pcloud.time.sleep", lambda _: None)

    def panne(requete, timeout=None):
        raise OSError(requete.full_url)

    monkeypatch.setattr("urllib.request.urlopen", panne)
    assert en_ligne("--mode", "essai-pcloud") == 1
    assert "pCloud" in caplog.text and CODE not in caplog.text


@pytest.mark.parametrize(
    "arguments",
    [[], ["--mode", "autre"], ["--mode", "normal", "--depuis", "hier"], ["--mode", "essai-pcloud", "--a-blanc"]],
)
def test_arguments_refuses(arguments):
    with pytest.raises(SystemExit) as e:
        lire_options(arguments)
    assert e.value.code == 2


def test_depuis_vide_vaut_absent():
    """Le formulaire de GitHub transmet une chaîne vide."""
    assert lire_options(["--mode", "normal", "--depuis", ""]).depuis is None
    assert lire_options(["--mode", "normal", "--depuis", "2026-12-01"]).depuis == date(2026, 12, 1)
