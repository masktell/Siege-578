import hashlib
import json
from dataclasses import replace
from datetime import date, datetime, timezone

import pytest

from siege578.modeles import Groupe, PositionGroupe, Scrutin
from siege578.publication import fichier_groupes, fichier_index, fichier_scrutin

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
    _, contenu = fichier_scrutin(s, LOI, FICHE, True, False)
    return json.loads(contenu)["groupes"][0]["position"]


def test_fichier_d_un_scrutin():
    fiche = {**FICHE, "titre_simple": "Baisser l'impôt : cœur du débat"}
    nom, contenu = fichier_scrutin(SCRUTIN, LOI, fiche, True, False)
    assert nom == f"2026-11-30_baisser-l-impot-coeur-du-debat_VTANR5L17V10191-{empreinte(contenu)}.json"
    assert json.loads(contenu) == {
        "uid": "VTANR5L17V10191", "date": "2026-11-30", "type": "scrutin public ordinaire",
        "titre_officiel": "l'amendement n° 12 de M. X.",
        "loi": {"id": "DLR5L17N55071", "titre": "Le logement"},
        "fiche": fiche, "debat_trouve": True, "a_verifier": False, "raison": "",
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
    nom, _ = fichier_scrutin(SCRUTIN, LOI, {**FICHE, "titre_simple": titre}, True, False)
    assert nom.split("_")[1] == attendu


def test_json_en_utf8_et_cles_triees():
    _, contenu = fichier_scrutin(SCRUTIN, LOI, FICHE, False, True)
    assert "à l'été" in contenu.decode("utf-8")
    donnees = json.loads(contenu)
    assert list(donnees) == sorted(donnees)
    assert (donnees["debat_trouve"], donnees["a_verifier"]) == (False, True)


def test_le_nom_ne_change_qu_avec_le_contenu():
    nom = fichier_scrutin(SCRUTIN, LOI, {"a": 1, "b": 2}, True, False)[0]
    assert fichier_scrutin(SCRUTIN, LOI, {"b": 2, "a": 1}, True, False)[0] == nom
    assert fichier_scrutin(SCRUTIN, LOI, {"a": 1, "b": 3}, True, False)[0] != nom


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
    nom, contenu = fichier_groupes([autre, RN], {"PO845401", "PO0"})
    assert nom == f"groupes-{empreinte(contenu)}.json"
    assert json.loads(contenu) == {
        "PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"},
        "PO0": {"nom": "Ancien groupe", "sigle": "?", "couleur": "#8D949A"},
    }
    assert fichier_groupes([RN, autre], {"PO0", "PO845401"})[0] == nom


def publie(loi, titre, jour, fichier):
    return {"loi_id": loi, "loi_titre": titre, "date": jour, "fichier": fichier}


def test_fichier_index():
    publies = {
        "V1": publie("D1", "Ancien libellé", "2026-11-20", "V1-a.json"),
        "V2": publie("D2", "L'eau", "2026-11-25", "V2-b.json"),
        "V3": publie("D1", "Le logement", "2026-11-30", "V3-c.json"),
    }
    nom, contenu = fichier_index(publies, "groupes-0123456789ab.json", MAINTENANT)
    assert nom == "index-20261218T060000Z.json"
    assert json.loads(contenu) == {
        "version": 2, "genere_le": "2026-12-18T06:00:00Z", "groupes": "groupes-0123456789ab.json",
        "lois": [
            {"id": "D1", "titre": "Le logement", "dernier_vote": "2026-11-30",
             "scrutins": [{"uid": "V3", "date": "2026-11-30", "fichier": "V3-c.json"}, {"uid": "V1", "date": "2026-11-20", "fichier": "V1-a.json"}]},
            {"id": "D2", "titre": "L'eau", "dernier_vote": "2026-11-25",
             "scrutins": [{"uid": "V2", "date": "2026-11-25", "fichier": "V2-b.json"}]},
        ],
    }


def test_l_heure_de_l_index_est_en_utc():
    paris = datetime.fromisoformat("2026-12-18T07:00:00+01:00")
    assert fichier_index({}, "g.json", paris)[0] == "index-20261218T060000Z.json"
