from dataclasses import replace
from datetime import date, timedelta

import pytest

from siege578.modeles import Scrutin
from siege578.selection import (
    SelectionAleatoire,
    cle_semaine,
    periodes_normales,
    periodes_test,
)


def scrutin(uid: str, jour: date) -> Scrutin:
    return Scrutin(
        uid=uid, numero=1, date=jour, type_code="SPO", type_libelle="scrutin public ordinaire",
        titre="t", sort="adopté", seance_ref="S1", dossier_ref=None, dossier_libelle=None,
        votants=10, pour=6, contre=4, abstentions=0, groupes=(),
    )


def uids(liste):
    return [s.uid for s in liste]


def test_cle_semaine_iso():
    assert cle_semaine(date(2026, 11, 20)) == "2026-S47"


def test_semaine_appartient_a_l_annee_iso():
    assert cle_semaine(date(2026, 12, 31)) == "2026-S53"
    assert cle_semaine(date(2027, 1, 1)) == "2026-S53"


def test_choisir_deux_parmi_plusieurs():
    liste = [scrutin(f"U{i}", date(2026, 12, 1)) for i in range(5)]
    choix = SelectionAleatoire().choisir("2026-S49", liste, 2)
    assert len(choix) == 2
    assert len(set(uids(choix))) == 2
    assert set(uids(choix)) <= set(uids(liste))


def test_choisir_un_seul_si_un_seul_existe():
    liste = [scrutin("U1", date(2026, 12, 1))]
    assert uids(SelectionAleatoire().choisir("2026-S49", liste, 2)) == ["U1"]


def test_choisir_independant_de_l_ordre_d_entree():
    liste = [scrutin(f"U{i}", date(2026, 12, 1)) for i in range(20)]
    inverse = list(reversed(liste))
    a = SelectionAleatoire().choisir("2026-S49", liste, 2)
    b = SelectionAleatoire().choisir("2026-S49", inverse, 2)
    assert uids(a) == uids(b)


def test_choisir_valeur_fixe_entre_machines():
    liste = [scrutin(f"U{i:02d}", date(2026, 12, 1)) for i in range(20)]
    assert uids(SelectionAleatoire().choisir("2026-S49", liste, 2)) == ["U19", "U03"]


def test_periodes_test_deux_par_semaine_regroupees():
    fin = date(2026, 12, 18)  # vendredi, semaine 51
    liste = [scrutin(f"A{i}", date(2026, 12, 15)) for i in range(3)]
    liste += [scrutin(f"B{i}", date(2026, 12, 8)) for i in range(3)]
    groupes = periodes_test(liste, fin, set())
    assert set(groupes) == {"2026-S51", "2026-S50"}
    assert len(groupes["2026-S51"]) == 3


def test_periodes_test_fenetre_et_semaine_a_cheval():
    fin = date(2026, 12, 18)
    debut = fin - timedelta(days=30)  # 2026-11-18, mercredi, semaine 47
    liste = [
        scrutin("hors", debut - timedelta(days=1)),  # mardi 17, même semaine, hors fenêtre
        scrutin("dedans", debut),
        scrutin("fin", fin),
        scrutin("apres", fin + timedelta(days=1)),
    ]
    groupes = periodes_test(liste, fin, set())
    assert uids(groupes["2026-S47"]) == ["dedans"]
    assert uids(groupes["2026-S51"]) == ["fin"]
    assert set(groupes) == {"2026-S47", "2026-S51"}


def test_periodes_test_ecarte_deja_et_vides():
    fin = date(2026, 12, 18)
    liste = [scrutin("A", date(2026, 12, 15)), scrutin("B", date(2026, 12, 8))]
    groupes = periodes_test(liste, fin, {"2026-S51"})
    assert set(groupes) == {"2026-S50"}


def test_periodes_normales_par_jour_bornes_incluses():
    liste = [
        scrutin("avant", date(2026, 12, 14)),
        scrutin("a", date(2026, 12, 15)),
        scrutin("b", date(2026, 12, 16)),
        scrutin("c", date(2026, 12, 16)),
        scrutin("z", date(2026, 12, 17)),
        scrutin("apres", date(2026, 12, 18)),
    ]
    groupes = periodes_normales(liste, date(2026, 12, 15), date(2026, 12, 17), set())
    assert set(groupes) == {"2026-12-15", "2026-12-16", "2026-12-17"}
    assert uids(groupes["2026-12-16"]) == ["b", "c"]


def test_periodes_normales_ecarte_deja():
    liste = [scrutin("a", date(2026, 12, 15)), scrutin("b", date(2026, 12, 16))]
    groupes = periodes_normales(liste, date(2026, 12, 15), date(2026, 12, 16), {"2026-12-15"})
    assert set(groupes) == {"2026-12-16"}


def test_une_cle_deja_traitee_n_est_jamais_retiree():
    fin = date(2026, 12, 18)
    liste = [scrutin(f"U{i}", date(2026, 12, 15)) for i in range(5)]
    assert periodes_test(liste, fin, {"2026-S51"}) == {}


JOUR = date(2026, 12, 15)


def tirables(titre):
    """Scrutins gardés dans les deux modes pour un jour qui contient aussi un vote ordinaire."""
    liste = [scrutin("ordinaire", JOUR), replace(scrutin("cible", JOUR), titre=titre)]
    test = periodes_test(liste, JOUR, set())["2026-S51"]
    normal = periodes_normales(liste, JOUR, JOUR, set())["2026-12-15"]
    assert uids(test) == uids(normal)
    return uids(test)


@pytest.mark.parametrize(
    "titre",
    [
        "la demande de suspension de séance présentée par M. Lachaud (article 58 du Règlement de l'Assemblée nationale).",
        "la demande de suspension de séance formulée par M. Boyard en application de l'article 58 du Règlement de "
        "l'Assemblée nationale (proposition de loi visant à limiter à deux ans le versement du RSA) (première lecture).",
        "la proposition du Gouvernement de prolonger la séance en cours au-delà de vingt heures (proposition de loi "
        "organique visant à harmoniser le mode de scrutin aux élections municipales) (première lecture).",
    ],
)
def test_les_votes_de_procedure_ne_sont_pas_tirables(titre):
    assert tirables(titre) == ["ordinaire"]


@pytest.mark.parametrize(
    "titre",
    [
        "la motion de rejet préalable, déposée par Mme Panot, du projet de loi de finances pour 2027.",
        "la motion de censure déposée en application de l'article 49, alinéa 2, de la Constitution.",
        "la première partie du projet de loi de finances pour 2027.",
        "la proposition de résolution visant à suspendre toute nouvelle création d'instances administratives.",
        "l'ensemble de la proposition de loi visant à prolonger la dérogation d'usage des titres restaurant.",
        "l'amendement n° 3 de M. X à l'article 2 de la proposition de loi visant à suspendre les prestations sociales.",
        "la proposition de résolution tendant à encadrer la demande de suspension de séance.",
    ],
)
def test_les_autres_votes_restent_tirables(titre):
    assert tirables(titre) == ["ordinaire", "cible"]


def test_un_jour_de_seule_procedure_ne_donne_aucune_periode():
    s = replace(scrutin("a", JOUR), titre="la demande de suspension de séance présentée par M. X.")
    assert periodes_normales([s], JOUR, JOUR, set()) == {}
