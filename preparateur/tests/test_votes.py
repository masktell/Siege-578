"""Vote de chaque député : lecture, fichier déposé et complément des fiches déjà publiées."""
import json
from datetime import date

import pytest

from siege578.publication import fichier_votes
from siege578.sources import lire_deputes, lire_votes
from tests.test_cli import interdit, monde  # noqa: F401
from tests.test_sources import scrutin_json, zip_de


def votant(ref, siege, delegation="false", **autres):
    return {"acteurRef": ref, "numPlace": siege, "parDelegation": delegation, **autres}


def nominatif(organe, pours=None, contres=None, abstentions=None, non_votants=None):
    listes = {"pours": pours, "contres": contres, "abstentions": abstentions, "nonVotants": non_votants}
    return {
        "organeRef": organe,
        "vote": {
            "positionMajoritaire": "pour",
            "decompteVoix": {"pour": "1", "contre": "1", "abstentions": "0"},
            "decompteNominatif": {k: v and {"votant": v} for k, v in listes.items()},
        },
    }


GROUPES = [
    nominatif("PO1", pours=[votant("PA1", "010"), votant("PA2", "011", "true")], contres=votant("PA3", "012")),
    nominatif("PO2", abstentions=votant("PA4", "200"), non_votants=votant("PA5", "391", causePositionVote="PAN")),
]


def depute(ref, nom, groupe, siege, depuis="2024-07-07", fin=None):
    return json.dumps({"acteur": {
        "uid": {"#text": ref}, "etatCivil": {"ident": {"prenom": "Ana", "nom": nom}},
        "mandats": {"mandat": [
            {"typeOrgane": "GP", "dateFin": None, "organes": {"organeRef": groupe}},
            {"typeOrgane": "ASSEMBLEE", "dateDebut": depuis, "dateFin": fin, "mandature": {"placeHemicycle": siege}},
        ]},
    }})


def archive_deputes(chemin):
    return zip_de(chemin, {
        "json/acteur/PA1.json": depute("PA1", "Un", "PO1", "10"),
        "json/acteur/PA5.json": depute("PA5", "Cinq", "PO2", "391"),
        "json/acteur/PA6.json": depute("PA6", "Six", "PO2", "201"),
        "json/acteur/PA7.json": depute("PA7", "Sept", "PO2", "202"),
        "json/acteur/PA8.json": depute("PA8", "Nouveau", "PO2", "203", depuis="2026-12-10"),
        "json/acteur/PA9.json": depute("PA9", "Parti", "PO2", "204", fin="2025-01-01"),
    })


def test_lecture_des_votes_nominatifs(tmp_path):
    z = zip_de(tmp_path / "s.zip", {
        "json/V1.json": json.dumps(scrutin_json("V1", "1", GROUPES)),
        "json/V2.json": json.dumps(scrutin_json("V2", "2")),  # sans détail nominatif
        "json/V3.json": "illisible, mais pas demandé",
    })
    votes = lire_votes(z, {"V1", "V2"})
    assert votes["V2"].voix == {}
    v = votes["V1"]
    assert {ref: (x.organe_ref, x.choix, x.delegation, x.siege) for ref, x in v.voix.items()} == {
        "PA1": ("PO1", "pour", False, 10), "PA2": ("PO1", "pour", True, 11),
        "PA3": ("PO1", "contre", False, 12), "PA4": ("PO2", "abstention", False, 200),
    }
    assert v.causes == {"PA5": "PAN"}


def test_deputes_en_fonction(tmp_path):
    deputes = lire_deputes(archive_deputes(tmp_path / "amo.zip"))
    assert set(deputes) == {"PA1", "PA5", "PA6", "PA7", "PA8"}
    d = deputes["PA1"]
    assert (d.nom, d.organe_ref, d.siege, d.depuis) == ("Ana Un", "PO1", 10, date(2024, 7, 7))


def test_fichier_des_votes(tmp_path):
    v = lire_votes(zip_de(tmp_path / "s.zip", {"json/V1.json": json.dumps(scrutin_json("V1", "1", GROUPES))}), {"V1"})["V1"]
    nom, contenu = fichier_votes("V1", date(2026, 11, 30), v, lire_deputes(archive_deputes(tmp_path / "amo.zip")))
    assert nom.startswith("2026-11-30_votes-V1-") and nom.endswith(".json")
    assert json.loads(contenu) == {"uid": "V1", "deputes": [
        {"id": "PA1", "nom": "Ana Un", "groupe": "PO1", "siege": 10, "vote": "pour"},
        {"id": "PA2", "groupe": "PO1", "siege": 11, "vote": "pour", "delegation": True},
        {"id": "PA3", "groupe": "PO1", "siege": 12, "vote": "contre"},
        {"id": "PA4", "groupe": "PO2", "siege": 200, "vote": "abstention"},
        {"id": "PA5", "nom": "Ana Cinq", "groupe": "PO2", "siege": 391, "cause": "PAN"},
        {"id": "PA6", "nom": "Ana Six", "groupe": "PO2", "siege": 201},
        {"id": "PA7", "nom": "Ana Sept", "groupe": "PO2", "siege": 202},
    ]}  # PA8 n'était pas encore élue


PUBLIE = {"loi_id": "L", "loi_titre": "Loi", "date": "2026-12-01", "fichier": "V1-0123456789ab.json"}


def test_mode_details_complete_sans_claude_puis_ne_fait_plus_rien(monde):  # noqa: F811
    monde.scrutin(1, "2026-12-01", groupes=GROUPES)
    monde.partir_de(publies={"V1": PUBLIE, "V9": {**PUBLIE, "fichier": "V9-0123456789ab.json"}},
                    terminees=["V1", "V9"], groupes_publies=["PO845401"], fichier_groupes="groupes-0123456789ab.json")
    monde.lancer(mode="details", creer_client=interdit)
    votes, seance, index = monde.depot.noms
    assert "_votes-V1-" in votes
    assert len(json.loads(monde.depot.fichiers[0][1])["deputes"]) == 5
    scrutins = {s["uid"]: s for loi in monde.depot.contenu("index-")["lois"] for s in loi["scrutins"]}
    assert scrutins["V1"] == {"uid": "V1", "date": "2026-12-01", "fichier": "V1-0123456789ab.json", "votes": votes,
                              "seance": seance, "debat": [1, 3]}
    assert "votes" not in scrutins["V9"]  # absent des archives
    assert monde.etat.publies["V1"]["votes"] == votes
    monde.lancer(mode="details", creer_client=interdit)
    assert len(monde.depot.noms) == 3


def test_un_detail_illisible_ne_bloque_pas_la_fiche(monde, monkeypatch, caplog):  # noqa: F811
    monde.scrutin(1, "2026-12-01")
    monde.reponses("V1")

    def panne(*_):
        raise KeyError("format inattendu")

    monkeypatch.setattr("siege578.cli.lire_votes", panne)
    monde.lancer()
    assert monde.etat.terminees == ["V1"]
    assert "votes" not in monde.etat.publies["V1"]
    assert "votes des députés" in caplog.text


def test_details_refuse_a_blanc():
    from siege578.cli import lire_options

    with pytest.raises(SystemExit):
        lire_options(["--mode", "details", "--a-blanc"])


def test_les_premieres_fiches_recoivent_leur_categorie(monde):  # noqa: F811
    uid = "VTANR5L17V10145"
    monde.scrutin(1, "2026-12-01")
    monde.partir_de(publies={uid: {**PUBLIE, "votes": "v.json", "seance": "s.json"}}, terminees=[uid],
                    groupes_publies=["PO845401"], fichier_groupes="groupes-0123456789ab.json")
    monde.lancer(mode="details", creer_client=interdit)
    [loi] = monde.depot.contenu("index-")["lois"]
    assert loi["scrutins"][0]["categorie"] == "sante" == monde.etat.publies[uid]["categorie"]
    monde.lancer(mode="details", creer_client=interdit)
    assert len(monde.depot.noms) == 1
