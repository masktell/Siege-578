import logging
from datetime import date

import pytest

from siege578.lois import rattacher
from siege578.modeles import Scrutin


def scrutin(numero, titre, ref=None, libelle=None, seance="S1"):
    return Scrutin(
        uid=f"V{numero}", numero=numero, date=date(2026, 12, 1), type_code="SPO", type_libelle="",
        titre=titre, sort="adopté", seance_ref=seance, dossier_ref=ref, dossier_libelle=libelle,
        votants=0, pour=0, contre=0, abstentions=0, groupes=(),
    )


def test_le_dossier_du_scrutin_est_utilise(caplog):
    s = scrutin(1, "l'ensemble du projet de loi de finances pour 2027.", "D1", "Projet de loi de finances pour 2027")
    with caplog.at_level(logging.WARNING):
        assert rattacher(s, [s]) == ("D1", "Projet de loi de finances pour 2027")
    assert not caplog.records


def test_dossier_sans_libelle_prend_le_nom_du_texte():
    s = scrutin(1, "l'ensemble du projet de loi sur l’eau (première lecture).", "D1")
    assert rattacher(s, [s]) == ("D1", "projet de loi sur l’eau")


@pytest.mark.parametrize(
    "titre",
    [
        "l'amendement n° 3 de M. X à l'article 2 de la proposition de loi pour l'accès à l'État (première lecture).",
        "l'ensemble de la Proposition de loi pour l’accès  à l’Etat (texte de la commission mixte paritaire).",
        "l'article 1 de la proposition de loi pour l'accès à l'État (seconde délibération) (première lecture).",
        "l'article 1 de la proposition de loi pour l'accès à l'État) ( première lecture)",
    ],
)
def test_rattachement_par_le_nom_du_texte(titre):
    avec = scrutin(1, "l'ensemble de la proposition de loi pour l'accès à l'État (deuxième lecture).", "D1", "Accès", "S0")
    autre = scrutin(2, "l'ensemble de la proposition de loi pour l'accès à l'eau.", "D2", "Eau")
    s = scrutin(3, titre)
    assert rattacher(s, [avec, autre, s]) == ("D1", "Accès")


def test_une_loi_organique_n_est_pas_la_loi_ordinaire():
    avec = scrutin(1, "l'ensemble de la proposition de loi relative aux maires.", "D1", "Maires")
    s = scrutin(2, "l'ensemble de la proposition de loi organique relative aux maires.")
    assert rattacher(s, [avec, s])[0] == "autres"


def test_la_meme_seance_passe_d_abord_puis_le_dossier_le_plus_frequent(caplog):
    titre = "l'ensemble du projet de loi sur l'eau."
    tous = [
        scrutin(1, titre, "D1", "Un", "S0"),
        scrutin(2, titre, "D2", "Deux", "S0"),
        scrutin(3, titre, "D2", "Deux", "S0"),
        scrutin(4, titre, "D2", "Deux", "S0"),
        scrutin(5, titre, "D1", "Un", "S1"),
    ]
    with caplog.at_level(logging.WARNING):
        assert rattacher(scrutin(6, titre, seance="S1"), tous) == ("D1", "Un")
        assert not caplog.records
        assert rattacher(scrutin(7, titre, seance="S9"), tous) == ("D2", "Deux")
    assert "V7" in caplog.text


@pytest.mark.parametrize(
    "titre", ["la motion de censure déposée par M. X.", "l'ensemble du projet de loi inconnu."]
)
def test_autres_votes_avec_un_avertissement(titre, caplog):
    avec = scrutin(1, "la déclaration du Gouvernement.", "D1", "Déclaration")
    s = scrutin(2, titre)
    with caplog.at_level(logging.WARNING):
        assert rattacher(s, [avec, s]) == ("autres", "Autres votes")
    assert "V2" in caplog.text


def test_une_motion_de_censure_ne_nomme_pas_ses_auteurs():
    # Cas réel : VTANR5L17V7979.
    libelle = "Motion de censure déposée en application de l'article 49, alinéa 2, par Mme X, M. Y et 56 de leurs collègues"
    tous = [
        scrutin(1, "la motion de censure déposée par Mme X.", "D1", libelle),
        scrutin(2, "la motion de censure déposée par M. Z.", "D2", libelle.replace("Mme X", "M. Z").upper()),
    ]
    assert [rattacher(s, tous) for s in tous] == [("D1", "Motion de censure"), ("D2", "Motion de censure")]


def test_un_engagement_de_responsabilite_garde_son_libelle():
    libelle = "Engagement de la responsabilité du Gouvernement sur le projet de loi de finances pour 2027"
    s = scrutin(1, "la motion de censure déposée par Mme X.", "D1", libelle)
    assert rattacher(s, [s]) == ("D1", libelle)


def test_dossier_sans_rapport_avec_le_titre_signale_au_journal(caplog):
    # Cas réel : les scrutins 10063 à 10080 portent le dossier d'une autre proposition de loi.
    s = scrutin(
        10080,
        "l'ensemble de la proposition de loi visant à lutter contre la vie chère outre-mer (première lecture).",
        "D1", "Exercer l’accès à l’emploi, étendre l’expérimentation Territoires zéro chômeur",
    )
    with caplog.at_level(logging.WARNING):
        assert rattacher(s, [s])[0] == "D1"
    assert "V10080" in caplog.text


VIE_CHERE = "l'ensemble de la proposition de loi visant à lutter contre la vie chère outre-mer (première lecture)."
CHOMEURS = "Étendre l’expérimentation Territoires zéro chômeur"


def test_dossier_contredit_par_le_titre_remplace_par_une_loi_tiree_du_titre(caplog):
    # Le même dossier est porté, à bon droit, par un autre texte : celui-ci est donc mal rattaché.
    juste = scrutin(1, "l'ensemble de la proposition de loi visant à étendre l'expérimentation des chômeurs.", "D1", CHOMEURS)
    faux = scrutin(2, VIE_CHERE, "D1", CHOMEURS)
    variante = scrutin(3, VIE_CHERE.replace("première", "deuxième").replace("l'", "l’").upper(), "D1", CHOMEURS)
    sans = scrutin(4, VIE_CHERE)
    tous = [juste, faux, variante, sans]
    with caplog.at_level(logging.WARNING):
        identifiant, titre = rattacher(faux, tous)
    assert "V2" in caplog.text
    assert identifiant.startswith("texte-")
    assert titre == "Proposition de loi visant à lutter contre la vie chère outre-mer"
    assert rattacher(variante, tous) == rattacher(sans, tous) == (identifiant, titre)
    assert rattacher(juste, tous) == ("D1", CHOMEURS)


def test_dossier_contredit_remplace_par_le_dossier_du_meme_texte(caplog):
    titre = "l'article 1 de la proposition de loi limitant la durée du RSA."
    faux = scrutin(1, titre, "D1", "Responsabilité pénale des mineurs")
    juste = scrutin(2, titre, "D2", "Limiter la durée du RSA")
    with caplog.at_level(logging.WARNING):
        assert rattacher(faux, [faux, juste]) == ("D2", "Limiter la durée du RSA")
    assert "V1" in caplog.text
    assert rattacher(scrutin(3, titre), [faux, juste]) == ("D2", "Limiter la durée du RSA")


def test_libelle_different_sans_autre_preuve_garde_le_dossier():
    titre = "l'ensemble de la proposition de loi relative au droit à l'aide à mourir (première lecture)."
    tous = [scrutin(1, titre, "D1", "Fin de vie"), scrutin(2, titre.replace("première", "nouvelle"), "D1", "Fin de vie")]
    assert rattacher(tous[0], tous) == ("D1", "Fin de vie")
    assert rattacher(scrutin(3, titre), tous) == ("D1", "Fin de vie")
