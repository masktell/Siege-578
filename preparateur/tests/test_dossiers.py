import json
from dataclasses import replace
from datetime import date

import pytest

from siege578.dossiers import (
    ATTENTE, DEFINITIF, ETAPE, Acte, DossierLegislatif, adresse_petite_loi, jusqu_au_vote, lire_dossiers, porte_sur_tout_le_texte,
    sort_du_texte,
)
from tests.test_fiches import SCRUTIN
from tests.test_sources import zip_de

JOUR = SCRUTIN.date
AVANT, APRES = date(2026, 6, 1), date(2026, 12, 17)


def dossier(*actes):
    return DossierLegislatif("D1", "L'eau", "Proposition de loi ordinaire", "https://www.senat.fr/d.html", tuple(actes))


def dec(code, jour, conclusion, *votes):
    return Acte(f"{code}-DEC", jour, conclusion, votes=votes)


def sort(d, titre=SCRUTIN.titre, resultat="adopté", senat=False):
    return sort_du_texte(replace(SCRUTIN, titre=titre, sort=resultat), d, lambda _: senat)


CMP = "l'ensemble de la proposition de loi sur l'eau (texte de la commission mixte paritaire)"
PROJET = "l'ensemble du projet de loi sur l'eau"
AN1, SN1, AN2 = "AN1-DEBATS", "SN1-DEBATS", "AN2-DEBATS"


@pytest.mark.parametrize("titre, attendu", [
    ("l'ensemble de la proposition de loi sur l'eau (première lecture)", True),
    ("L’ensemble du projet de loi sur l'eau", True),
    ("l'article unique du projet de loi autorisant un accord", True),
    ("la proposition de résolution sur l'eau (article 34-1 de la Constitution)", True),
    ("l'article 2 du projet de loi sur l'eau", False),
    ("l'ensemble de la première partie du budget", False),
    ("l'amendement n° 3 à l'article unique de la proposition de loi", False),
    ("la motion de rejet préalable du projet de loi sur l'eau", False),
])
def test_vote_sur_tout_le_texte(titre, attendu):
    assert porte_sur_tout_le_texte(replace(SCRUTIN, titre=titre)) is attendu


@pytest.mark.parametrize("actes, attendu", [
    ([dec(AN1, JOUR, "adoptée")], ETAPE),
    ([dec(SN1, AVANT, "adoptée"), dec(AN1, JOUR, "modifiée")], ETAPE),
    ([dec(SN1, AVANT, "adoptée"), dec(AN1, JOUR, "adoptée sans modification")], DEFINITIF),
    ([dec(AN1, AVANT, "adoptée"), dec(SN1, AVANT, "modifiée"), dec(AN2, JOUR, "adoptée sans modification")], DEFINITIF),
    ([dec(AN1, JOUR, "adoptée"), dec(SN1, APRES, "adoptée sans modification")], DEFINITIF),
    ([dec(AN1, JOUR, "adoptée"), dec(SN1, APRES, "modifiée")], ETAPE),
    ([dec("ANLDEF-DEBATS", JOUR, "adoptée")], DEFINITIF),
    ([], ATTENTE),
    ([dec(AN1, JOUR, "")], ATTENTE),
])
def test_sort_d_un_texte_adopte(actes, attendu):
    assert sort(dossier(*actes)) == attendu


def test_texte_commun_seulement_si_le_senat_l_a_vote():
    debut = [dec(AN1, AVANT, "adoptée"), Acte("CMP-DEC", AVANT, "Accord")]
    an, sn = dec("CMP-DEBATS-AN", JOUR, "adoptée, dans les conditions"), dec("CMP-DEBATS-SN", APRES, "adoptée, dans les conditions")
    assert sort(dossier(*debut, an, sn), CMP) == DEFINITIF
    assert sort(dossier(*debut, an, replace(sn, conclusion="rejetée")), CMP) == ETAPE
    assert sort(dossier(*debut), CMP) == ATTENTE
    assert sort(dossier(*debut), CMP, senat=True) == DEFINITIF
    assert sort(dossier(*debut, an), CMP, "rejeté", senat=True) == ETAPE


def test_refus_definitif():
    assert sort(dossier(dec(AN1, JOUR, "rejetée")), resultat="rejeté") == DEFINITIF
    assert sort(dossier(dec(AN1, JOUR, "rejeté")), PROJET, "rejeté") == ETAPE
    assert sort(dossier(dec(SN1, AVANT, "adoptée"), dec(AN1, JOUR, "rejetée")), resultat="rejeté") == ETAPE
    assert sort(dossier(), "la proposition de résolution sur l'eau", "rejeté") == DEFINITIF


def test_la_decision_est_celle_du_vote():
    autre = dec(AN1, JOUR, "adoptée sans modification", "V0")
    assert sort(dossier(autre, dec(AN2, JOUR, "adoptée", SCRUTIN.uid))) == ETAPE


def test_lecture_d_un_dossier(tmp_path):
    def acte(code, **reste):
        return {"codeActe": code, "dateActe": "2026-12-09T00:00:00.000+01:00", **reste}

    brut = {"dossierParlementaire": {
        "titreDossier": {"titre": "L'eau", "senatChemin": "http://www.senat.fr/d.html"},
        "procedureParlementaire": {"libelle": "Proposition de loi ordinaire"},
        "actesLegislatifs": {"acteLegislatif": {"codeActe": "AN1", "dateActe": None, "actesLegislatifs": {"acteLegislatif": [
            acte("AN1-DEPOT", texteAssocie="PIONANR5L17B0001"),
            acte("AN1-DEBATS-DEC", statutConclusion={"libelle": "adoptée"}, reunionRef="S1", voteRefs={"voteRef": "V1"},
                 textesAssocies={"texteAssocie": [{"typeTexte": "TAP", "refTexteAssocie": "X"}, {"typeTexte": "BTA", "refTexteAssocie": "PIONANR5L17BTA0001"}]}),
        ]}}},
    }}
    z = zip_de(tmp_path / "d.zip", {"json/D1.json": json.dumps(brut), "json/D2.json": "{}"})
    d = lire_dossiers(z, {"D1"})["D1"]
    assert (d.titre, d.senat) == ("L'eau", "https://www.senat.fr/d.html")
    assert [a.code for a in d.actes] == ["AN1", "AN1-DEPOT", "AN1-DEBATS-DEC"]
    assert d.actes[2] == Acte("AN1-DEBATS-DEC", JOUR, "adoptée", None, "PIONANR5L17BTA0001", "S1", ("V1",))
    assert jusqu_au_vote(replace(SCRUTIN, date=AVANT), d).actes == (Acte("AN1", None),)


def test_adresse_du_texte_vote_par_le_senat():
    lien = '<a href="/petite-loi-ameli/2026-2027/{}.html">'
    page = lien.format(13) + "<h3>Commission mixte paritaire (accord)</h3>" + lien.format(234)
    assert adresse_petite_loi(page) == "https://www.senat.fr/petite-loi-ameli/2026-2027/234.html"
    assert adresse_petite_loi(lien.format(13)) is None
    assert adresse_petite_loi("Commission mixte paritaire (accord)") is None
