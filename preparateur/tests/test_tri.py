from dataclasses import replace
from datetime import date

import pytest

from siege578.modeles import Scrutin
from siege578.tri import EXTRAIT, TOTAL, d_office, limiter, message_tri, raison_d_office

LOI = "de la proposition de loi sur l'eau (première lecture)."


def scrutin(uid, titre, votants=100, type_code="SPO", jour=8, dossier="D1"):
    return Scrutin(
        uid=uid, numero=1, date=date(2026, 12, jour), type_code=type_code, type_libelle="", titre=titre,
        sort="adopté", seance_ref="S1", dossier_ref=dossier, dossier_libelle=None,
        votants=votants, pour=61, contre=39, abstentions=0, groupes=(),
    )


@pytest.mark.parametrize(
    ("titre", "office"),
    [
        (f"l'ensemble {LOI}", True),
        ("la première partie du projet de loi de finances pour 2027.", True),
        (f"la motion de rejet préalable, déposée par Mme A B, {LOI}", True),
        (f"l'article premier {LOI}", False),
        (f"l'amendement n° 4 de M. A et l'ensemble des amendements identiques à l'article 2 {LOI}", False),
    ],
)
def test_votes_pris_d_office(titre, office):
    assert (raison_d_office(scrutin("V1", titre)) is not None) is office


def test_une_seule_motion_par_sujet():
    votes = [
        scrutin("V1", "la motion de censure", 90, "MOC", dossier=None), scrutin("V2", "la motion de censure", 180, "MOC", dossier=None),
        scrutin("V3", "la motion de rejet préalable", 50), scrutin("V4", "la motion de renvoi", 70),
        scrutin("V5", "la motion de rejet préalable", 50, dossier="D2"),
        scrutin("V6", "la motion de censure", 90, "MOC", jour=9, dossier=None),
        scrutin("V7", f"l'ensemble {LOI}"), scrutin("V8", f"l'article 2 {LOI}"),
    ]
    assert sorted(d_office(votes)) == ["V2", "V5", "V6", "V7"]  # la loi passe avant les motions qui voulaient l'écarter


def test_une_question_deja_posee_n_est_pas_reprise():
    def censure(uid, jour, etape, texte="projet de loi de financement de la sécurité sociale pour 2027"):
        return replace(scrutin(uid, "la motion de censure", 90, "MOC", jour, uid), dossier_libelle=f"Engagement sur {etape} du {texte}")

    premiere = censure("V1", 8, "la première partie")
    assert d_office([censure("V2", 11, "l'ensemble"), censure("V3", 11, "l'ensemble", "projet de loi de finances pour 2027")], [premiere]).keys() == {"V3"}
    assert d_office([replace(censure("V2", 11, "l'ensemble"), date=date(2027, 3, 8))], [premiere])
    loi, motion = scrutin("V4", f"l'ensemble {LOI}", jour=9), scrutin("V5", "la motion de rejet préalable")
    assert d_office([loi], [motion]) and not d_office([motion], [loi]) and not d_office([replace(loi, uid="V6")], [loi])


@pytest.mark.parametrize(
    ("titre", "attendu"),
    [
        (f"l'amendement n° 12 de Mme Anne-Lise Durand et les amendements identiques suivants à l'article 2 {LOI}",
         f"l'amendement n° 12 et les amendements identiques suivants à l'article 2 {LOI}"),
        (f"le sous-amendement n° 61 de M. Le Fur à l'amendement n° 2 de M. Roux après l'article 3 {LOI}",
         f"le sous-amendement n° 61 à l'amendement n° 2 après l'article 3 {LOI}"),
        (f"l'amendement n° 7 du Gouvernement à l'article 2 {LOI}", f"l'amendement n° 7 à l'article 2 {LOI}"),
    ],
)
def test_l_ia_ne_voit_ni_auteur_ni_groupe_ni_resultat(titre, attendu):
    debat = "M. Jean Dupont (RN) : Il faut agir : vite.\nMme la présidente : Je mets aux voix. (L'amendement n° 3 est rejeté.)"
    message = message_tri([scrutin("V1", titre)], {"V1": "L'eau"}, {"V1": debat})
    assert f"Intitulé : {attendu}\n" in message
    assert "– Il faut agir : vite.\n– Je mets aux voix." in message
    for secret in ("Dupont", "RN", "rejeté", "61\n", "adopté", "V1"):
        assert secret not in message


def test_les_extraits_restent_sous_la_limite():
    votes = [scrutin(f"V{i}", f"l'article {i} {LOI}") for i in range(200)]
    lois, debats = {s.uid: "L'eau" for s in votes}, {s.uid: "a" * 9_000 + "fin" for s in votes}
    assert message_tri(votes, lois, debats).count("a") < TOTAL * 1.1
    un = message_tri(votes[:1], lois, debats)
    assert EXTRAIT * 0.9 < un.count("a") < EXTRAIT * 1.1 and "fin\n" in un


def test_une_loi_ne_prend_pas_toute_la_journee():
    raisons = dict.fromkeys(("A1", "A2", "A3", "A4", "B1", "A5", "C1", "D1"), "x")
    assert list(limiter(raisons, {u: u[0] for u in raisons})) == ["A1", "A2", "A3", "B1", "C1"]


def test_l_extrait_commence_a_la_presentation_de_l_amendement_vote():
    debat = (
        "Mme la présidente : Sur les amendements nos 7 et 9, scrutin public. La parole est à M. A, pour soutenir l'amendement no 7.\n"
        "M. A : Les primes.\nMme la présidente : La parole est à M. A, pour soutenir l'amendement no 9.\nM. A : Les diplômes."
    )
    message = message_tri([scrutin("V1", f"l'amendement n° 9 de M. A à l'article 2 {LOI}")], {"V1": "L'eau"}, {"V1": debat})
    assert "Les diplômes" in message and "Les primes" not in message
