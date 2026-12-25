import hashlib
import json
from dataclasses import replace
from datetime import date, datetime, timezone

import pytest

from siege578.modeles import Groupe, PositionGroupe, Scrutin
from siege578.modeles import Acteurs, Depute, Parole, Voix, VotesDeputes
from siege578.publication import fichier_debat, fichier_groupes, fichier_index, fichier_scrutin, fichier_texte, lignes_votes
from siege578.transcriptions import Annuaire, Transcription

RN = Groupe("PO845401", "Rassemblement National", "RN", "#313567")
SCRUTIN = Scrutin(
    uid="VTANR5L17V10191", numero=10191, date=date(2026, 11, 30), type_code="SPO",
    type_libelle="scrutin public ordinaire", titre="l'amendement n° 12 de M. X.", sort="rejeté",
    seance_ref="S1", dossier_ref="DLR5L17N55071", dossier_libelle="Le logement",
    votants=56, pour=22, contre=30, abstentions=4,
    groupes=(PositionGroupe("PO845401", "pour", 20, 0, 0),),
)
LOI = ("DLR5L17N55071", "Le logement")
FICHE = {"titre_simple": "Aider les locataires à l'été"}
MAINTENANT = datetime(2026, 12, 18, 6, 0, tzinfo=timezone.utc)


def empreinte(contenu):
    return hashlib.sha256(contenu).hexdigest()[:12]


def position(pour, contre, abstentions, annoncee="pour"):
    s = replace(SCRUTIN, groupes=(PositionGroupe("PO1", annoncee, pour, contre, abstentions),))
    _, contenu = fichier_scrutin(s, LOI, FICHE, False, "t.json", [], [])
    return json.loads(contenu)["groupes"][0]["position"]


def test_fichier_d_un_scrutin():
    fiche = {**FICHE, "titre_simple": "Baisser l'impôt : cœur du débat"}
    nom, contenu = fichier_scrutin(SCRUTIN, LOI, fiche, False, "t.json", [{"titre": "Vote final", "date": "2026-11-30", "fichier": "d.json"}], [{"id": "PA1"}])
    assert nom == f"2026-11-30_baisser-l-impot-coeur-du-debat_VTANR5L17V10191-{empreinte(contenu)}.json"
    assert json.loads(contenu) == {
        "uid": "VTANR5L17V10191", "date": "2026-11-30", "type": "scrutin public ordinaire",
        "titre_officiel": "l'amendement n° 12 de M. X.",
        "loi": {"id": "DLR5L17N55071", "titre": "Le logement"},
        "fiche": fiche, "a_verifier": False, "texte": "t.json",
        "debats": [{"titre": "Vote final", "date": "2026-11-30", "fichier": "d.json"}], "deputes": [{"id": "PA1"}],
        "resultat": {"sort": "rejeté", "votants": 56, "pour": 22, "contre": 30, "abstentions": 4},
        "groupes": [{"organe_ref": "PO845401", "position": "pour", "pour": 20, "contre": 0, "abstentions": 0}],
    }


@pytest.mark.parametrize(
    ("titre", "attendu"),
    [
        ("Garder dix ans au lieu de cinq la licence d'une pharmacie rurale fermée",
         "garder-dix-ans-au-lieu-de-cinq-la-licence-d-une-pharmacie"),
        ("a" * 80, "a" * 60),
        ("« … »", "vote"),
    ],
)
def test_le_titre_dans_le_nom_est_court_et_sans_accent(titre, attendu):
    nom, _ = fichier_scrutin(SCRUTIN, LOI, {**FICHE, "titre_simple": titre}, False, "t.json", [], [])
    assert nom.split("_")[1] == attendu


def test_json_en_utf8_et_cles_triees():
    _, contenu = fichier_scrutin(SCRUTIN, LOI, FICHE, True, "t.json", [], [])
    assert "à l'été" in contenu.decode("utf-8")
    donnees = json.loads(contenu)
    assert list(donnees) == sorted(donnees)
    assert donnees["a_verifier"] is True


def test_le_nom_ne_change_qu_avec_le_contenu():
    nom = fichier_scrutin(SCRUTIN, LOI, {**FICHE, "a": 1, "b": 2}, False, "t.json", [], [])[0]
    assert fichier_scrutin(SCRUTIN, LOI, {"b": 2, "a": 1, **FICHE}, False, "t.json", [], [])[0] == nom
    assert fichier_scrutin(SCRUTIN, LOI, {**FICHE, "a": 1, "b": 3}, False, "t.json", [], [])[0] != nom


@pytest.mark.parametrize("voix", [(3, 3, 0), (2, 2, 2), (0, 0, 0)])
def test_autant_de_pour_que_de_contre_ou_aucune_voix_donne_une_position_nulle(voix):
    assert position(*voix) is None


@pytest.mark.parametrize(
    ("voix", "attendue"), [((5, 2, 2), "pour"), ((0, 4, 1), "contre"), ((1, 1, 6), "abstention"), ((3, 1, 3), "pour"), ((0, 2, 2), "contre")]
)
@pytest.mark.parametrize("annoncee", ["pour", "contre", "abstention", None])
def test_la_position_est_le_choix_qui_a_le_plus_de_voix(voix, attendue, annoncee):
    assert position(*voix, annoncee) == attendue


def test_la_position_annoncee_par_la_source_est_ignoree():
    """Cas réel : VTANR5L17V10220, groupe PO845407, annoncé « pour »."""
    assert position(9, 28, 0, "pour") == "contre"


def test_fichier_des_groupes():
    autre = Groupe("PO2", "Autre", "A", "#000000")
    nom, contenu = fichier_groupes([autre, RN], {"PO845401", "PO0"}, {}, {"PO845401", "PO2"})
    assert nom == f"groupes-{empreinte(contenu)}.json"
    assert json.loads(contenu) == {
        "PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"},
        "PO0": {"nom": "Ancien groupe", "sigle": "?", "couleur": "#8D949A", "disparu": True},
    }
    assert fichier_groupes([RN, autre], {"PO0", "PO845401"}, {}, {"PO845401", "PO2"})[0] == nom


def test_un_groupe_renomme_mene_au_nouveau():
    contenu = json.loads(fichier_groupes([RN], {"PO1"}, {"PO1": "PO845401"}, {"PO845401"})[1])
    assert contenu["PO1"]["suite"] == "PO845401" and "disparu" not in contenu["PO1"]
    assert contenu["PO845401"] == {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"}


def publie(loi, titre, jour, fichier):
    return {"loi_id": loi, "loi_titre": titre, "date": jour, "fichier": fichier, "categorie": "logement"}


def test_fichier_index():
    publies = {
        "V1": publie("D1", "Ancien libellé", "2026-11-20", "V1-a.json"),
        "V2": publie("D2", "L'eau", "2026-11-25", "V2-b.json"),
        "V3": publie("D1", "Le logement", "2026-11-30", "V3-c.json"),
    }
    nom, contenu = fichier_index(publies, "groupes-0123456789ab.json", MAINTENANT)
    assert nom == "index-20261218T060000Z.json"
    assert json.loads(contenu) == {
        "version": 3, "genere_le": "2026-12-18T06:00:00Z", "groupes": "groupes-0123456789ab.json",
        "lois": [
            {"id": "D1", "titre": "Le logement", "dernier_vote": "2026-11-30",
             "scrutins": [{"uid": "V3", "date": "2026-11-30", "fichier": "V3-c.json", "categorie": "logement"}, {"uid": "V1", "date": "2026-11-20", "fichier": "V1-a.json", "categorie": "logement"}]},
            {"id": "D2", "titre": "L'eau", "dernier_vote": "2026-11-25",
             "scrutins": [{"uid": "V2", "date": "2026-11-25", "fichier": "V2-b.json", "categorie": "logement"}]},
        ],
    }


def test_l_index_porte_l_alerte_du_robot():
    alerte = {"type": "credits", "depuis": "2026-12-18"}
    assert json.loads(fichier_index({}, "g.json", MAINTENANT, alerte)[1])["alerte"] == alerte


def test_l_heure_de_l_index_est_en_utc():
    paris = datetime.fromisoformat("2026-12-18T07:00:00+01:00")
    assert fichier_index({}, "g.json", paris)[0] == "index-20261218T060000Z.json"


def test_fichier_du_texte():
    nom, contenu = fichier_texte("V1", date(2026, 12, 9), "L'eau", [("article", "Article 1er"), ("alinea", "Le prix est fixé.")])
    assert nom == f"2026-12-09_texte-V1-{empreinte(contenu)}.json"
    assert json.loads(contenu) == {
        "uid": "V1", "titre": "L'eau", "blocs": [{"t": "article", "x": "Article 1er"}, {"t": "alinea", "x": "Le prix est fixé."}],
    }


def test_fichier_d_un_debat():
    acteurs = Acteurs({RN.organe_ref: RN}, {"PA1": RN.organe_ref, "PA9": RN.organe_ref})
    annuaire = Annuaire({"PA1": Depute("Jean Dupont", RN.organe_ref, 1, date(2024, 7, 1))}, acteurs.groupes)
    paroles = (
        Parole(None, "", "Article 1er", True, 2),
        Parole("PA9", "Mme la présidente", "La parole est à M. Dupont.", False, None),
        Parole("PA9", "Mme Anne Durand, présidente", "Merci.", False, None),
        Parole("PA1", "M. Jean Dupont (RN)", "Je suis pour.", False, None),
        Parole(None, "Mme Ancienne Élue (RN)", "Moi aussi.", False, None),
        Parole(None, "", "La commission adopte l'article.", False, None),
    )
    nom, contenu = fichier_debat("V1", 2, Transcription("commission", "En commission", date(2026, 1, 21), "C1", paroles), acteurs, annuaire)
    lu = json.loads(contenu)
    assert nom.startswith("2026-01-21_debat-V1-02-") and (lu["titre"], lu["date"]) == ("En commission", "2026-01-21")
    assert lu["orateurs"] == [
        {"nom": "Mme la présidente", "id": "PA9"}, {"nom": "Mme Anne Durand, présidente", "id": "PA9"},
        {"nom": "M. Jean Dupont", "id": "PA1", "groupe": RN.organe_ref}, {"nom": "Mme Ancienne Élue", "groupe": RN.organe_ref},
    ]
    assert lu["paroles"][0] == {"texte": "Article 1er", "titre": 2} and lu["paroles"][3] == {"texte": "Je suis pour.", "orateur": 2}
    assert lu["paroles"][-1] == {"texte": "La commission adopte l'article."}


def test_votes_des_deputes():
    deputes = {
        "PA1": Depute("Jean Dupont", "PO1", 12, date(2024, 7, 1)), "PA2": Depute("Anne Durand", "PO1", 13, date(2024, 7, 1)),
        "PA3": Depute("Nouvel Élu", "PO1", 14, date(2027, 1, 1)),
    }
    votes = VotesDeputes({"PA1": Voix("PO1", "pour", True, 12)}, {"PA2": "PSE"})
    assert lignes_votes(date(2026, 12, 9), votes, deputes) == [
        {"id": "PA1", "nom": "Jean Dupont", "groupe": "PO1", "siege": 12, "vote": "pour", "delegation": True},
        {"id": "PA2", "nom": "Anne Durand", "groupe": "PO1", "siege": 13, "cause": "PSE"},
    ]


def test_debat_filme():
    paroles = (
        Parole(None, "", "Article 1er", True, 1), Parole("PA1", "M. Jean Dupont", "Oui.", False, None, 920),
        Parole("PA1", "M. Jean Dupont", "Et non.", False, None),
    )
    t = Transcription("séance", "En séance", date(2026, 1, 21), "S1", paroles)
    acteurs = Acteurs({}, {})
    filme = json.loads(fichier_debat("V1", 1, t, acteurs, Annuaire({}, {}), "https://v/master.m3u8")[1])
    assert (filme["video"], [p.get("debut") for p in filme["paroles"]]) == ("https://v/master.m3u8", [None, 920, None])
    sans = json.loads(fichier_debat("V1", 1, t, acteurs, Annuaire({}, {}))[1])
    assert "video" not in sans and not any("debut" in p for p in sans["paroles"])
    muet = replace(t, paroles=(paroles[0], paroles[2]))
    assert "video" not in json.loads(fichier_debat("V1", 1, muet, acteurs, Annuaire({}, {}), "https://v/master.m3u8")[1])
