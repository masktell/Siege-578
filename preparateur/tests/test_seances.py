"""Compte rendu des séances : fichier déposé, place de chaque débat et partage entre scrutins."""
import json
from datetime import date

from siege578.debats import bornes
from siege578.modeles import Acteurs, Parole
from siege578.publication import fichier_seance
from tests.test_cli import SANS_DEBAT, interdit, monde  # noqa: F401
from tests.test_debats import amendement, parole, resultat, titre


def test_bornes_de_la_presentation_au_resultat():
    paroles = [
        titre("Article 2", 2),
        parole("Autre débat."),
        parole("La parole est à M. X, pour soutenir l'amendement n° 10."),
        parole("Avis défavorable.", "Mme Y"),
        resultat(50, 30, 20),
        parole("(L'amendement n° 10 est adopté.)", ""),
        parole("La parole est à M. Z."),
    ]
    assert bornes(amendement(10), paroles, [amendement(10)]) == (2, 6)
    assert bornes(amendement(10), paroles[:5], [amendement(10)]) == (2, 5)
    assert bornes(amendement(10), paroles[:4], [amendement(10)]) is None


def test_fichier_d_une_seance():
    acteurs = Acteurs(groupes={}, groupe_par_acteur={"PA1": "PO1", "PA2": "PO2"})
    paroles = [
        titre("Article 1er", 2),
        parole("La séance est ouverte.", "Mme la présidente", "PA2"),
        parole("Bonjour.", "M. Jean Dupont (RN)", "PA1"),
        parole("(Applaudissements.)", ""),
        parole("Merci.", "Mme la présidente", "PA2"),
        Parole(None, "", "Annexe", True, None),
        parole("Je réponds.", "M. Paul, ministre", "PA3"),
    ]
    nom, contenu = fichier_seance("RUANR5L17S1", date(2026, 12, 1), paroles, acteurs)
    assert nom.startswith("2026-12-01_seance-RUANR5L17S1-") and nom.endswith(".json")
    assert json.loads(contenu) == {
        "seance": "RUANR5L17S1",
        "orateurs": [
            {"nom": "Mme la présidente", "id": "PA2"},  # préside : pas de groupe
            {"nom": "M. Jean Dupont", "id": "PA1", "groupe": "PO1"},
            {"nom": "M. Paul, ministre", "id": "PA3"},
        ],
        "paroles": [
            {"titre": 2, "texte": "Article 1er"},
            {"orateur": 0, "texte": "La séance est ouverte."},
            {"orateur": 1, "texte": "Bonjour."},
            {"texte": "(Applaudissements.)"},
            {"orateur": 0, "texte": "Merci."},
            {"titre": 1, "texte": "Annexe"},
            {"orateur": 2, "texte": "Je réponds."},
        ],
    }


def publie(uid):
    return {"loi_id": "L", "loi_titre": "Loi", "date": "2026-12-01", "fichier": f"{uid}-0123456789ab.json", "votes": "v.json"}


def partir(monde, *uids):  # noqa: F811
    monde.partir_de(publies={u: publie(u) for u in uids}, terminees=list(uids), groupes_publies=["PO845401"],
                    fichier_groupes="groupes-0123456789ab.json")


def test_une_seance_n_est_deposee_qu_une_fois(monde):  # noqa: F811
    for n in (1, 2):
        monde.scrutin(n, "2026-12-01")
    monde.scrutins["V2"]["scrutin"]["seanceRef"] = "S1"
    partir(monde, "V1")
    monde.lancer(mode="details", creer_client=interdit)
    seance = monde.etat.publies["V1"]["seance"]
    assert monde.depot.noms[0] == seance and len(monde.depot.noms) == 2

    etat = monde.etat
    monde.partir_de(publies={**etat.publies, "V2": publie("V2")}, terminees=["V1", "V2"],
                    groupes_publies=etat.groupes_publies, fichier_groupes=etat.fichier_groupes)
    monde.depot.fichiers.clear()
    monde.lancer(mode="details", creer_client=interdit)
    assert [n.split("-")[0] for n in monde.depot.noms] == ["index"]
    assert monde.etat.publies["V2"]["seance"] == seance


def test_un_compte_rendu_absent_est_attendu(monde):  # noqa: F811
    monde.scrutin(1, "2026-12-01", debat=SANS_DEBAT)
    partir(monde, "V1")
    monde.lancer(mode="details", creer_client=interdit)
    assert monde.depot.noms == []
    assert "seance" not in monde.etat.publies["V1"]


def test_un_compte_rendu_illisible_ne_bloque_pas_les_votes(monde, monkeypatch, caplog):  # noqa: F811
    monde.scrutin(1, "2026-12-01")
    partir(monde, "V1")

    def panne(*_):
        raise KeyError("format inattendu")

    monkeypatch.setattr("siege578.cli.fichier_seance", panne)
    monde.lancer(mode="details", creer_client=interdit)
    assert monde.depot.noms == []
    assert "comptes rendus des séances" in caplog.text
