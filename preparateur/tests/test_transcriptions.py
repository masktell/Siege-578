from dataclasses import replace
from datetime import date

import pytest

from siege578.modeles import Acteurs, Depute, Groupe, Parole
from siege578.pages import paragraphes
from siege578.transcriptions import Annuaire, alleger, debats_du_texte, en_lignes, reunions, sans_resultat
from tests.test_fiches import SCRUTIN

RN = Groupe("PO1", "Rassemblement National", "RN", "#313567")
ACTEURS = Acteurs({"PO1": RN}, {"PA1": "PO1"})
ANNUAIRE = Annuaire({"PA1": Depute("Jean Dupont", "PO1", 1, date(2024, 7, 1))}, ACTEURS.groupes)
RAPPORT = """<p>Lors de sa réunion du 5 novembre 2026, la commission entend la rapporteure.</p>
<p><b>Mme Anne Durand, rapporteure.</b> Il faut agir.</p><p>Vite.</p>
<p>Lors de sa réunion du 12 novembre 2025, la commission examine le texte.</p>
<p><b>Article 1<sup>er</sup></b></p><p><i>Amendement AS7 de Mme Durand.</i></p>
<p><b>M. Jean Dupont (RN).</b> Je suis contre.</p><p><i>La commission rejette l'amendement.</i></p>
<p>Annexe : liste</p><p>Rien à voir.</p>"""


def titre(texte):
    return Parole(None, "", texte, True, 1)


def parole(texte, orateur="M. Jean Dupont", acteur="PA1"):
    return Parole(acteur, orateur, texte, False, None)


def test_reunions_d_un_rapport():
    une, deux = reunions(paragraphes(RAPPORT), ANNUAIRE, date(2026, 11, 20), date(2026, 10, 1))
    assert une.jour == date(2026, 11, 5)
    assert [p.orateur for p in une.paroles] == ["", *["Mme Anne Durand, rapporteure"] * 2]
    assert deux.jour == date(2026, 11, 12)  # l'année imprimée est antérieure au dépôt du texte
    assert [(p.titre, p.niveau) for p in deux.paroles[1:3]] == [(True, 2), (True, 3)]
    assert (deux.paroles[3].acteur_ref, deux.paroles[3].texte) == ("PA1", "Je suis contre.")
    assert deux.paroles[-1].texte == "La commission rejette l'amendement." and not deux.paroles[-1].orateur


def test_un_rapport_sans_debat():
    assert reunions(paragraphes("<p>Rien.</p>"), ANNUAIRE, date(2026, 11, 20)) == []


SEANCE = [
    titre("Questions au gouvernement"), parole("Le texte n° 12 viendra."),
    titre("Mieux partager l'eau"), parole("Le texte (nos 12, 15) est utile."),
    titre("Un autre texte"), parole("Le texte n° 99."),
    titre("Mieux partager l'eau (suite)"), parole("Nous reprenons."),
]


def test_seuls_les_debats_du_texte_sont_gardes():
    assert debats_du_texte(SEANCE, {"15"}, ["L'eau"]) == [*SEANCE[2:4], *SEANCE[6:]]


def test_a_defaut_de_numero_le_titre_le_plus_proche():
    assert debats_du_texte(SEANCE, {"7"}, ["Loi pour mieux partager l'eau potable"])[0] == SEANCE[2]
    assert debats_du_texte(SEANCE, {"7"}, ["Agriculture"]) == []


def test_le_resultat_est_retire():
    paroles = (
        parole("Voici le résultat du scrutin : Nombre de votants 10 Pour l'adoption 9 Contre 1"), parole("On continue."),
        parole("Je vote pour."), parole("Merci. Voici le résultat du scrutin : Nombre de votants 50 Pour l'adoption 48 Contre 2"),
        parole("Bravo, adoptée !"),
    )
    gardees = sans_resultat(SCRUTIN, paroles)
    assert [p.texte for p in gardees[1:]] == ["On continue.", "Je vote pour.", "Merci."]
    with pytest.raises(ValueError):
        sans_resultat(SCRUTIN, (parole("Rien."),))


def test_lignes_pour_l_ia():
    paroles = [titre("Article 1er"), parole("Un.", "M. Jean Dupont (Rass. Nat.)"), parole("Deux.", "M. Jean Dupont (Rass. Nat.)"), parole("Non.", "Mme X", None)]
    assert en_lignes(paroles, ACTEURS) == "## Article 1er\nM. Jean Dupont (RN) : Un.\nDeux.\nMme X : Non."


def test_un_debat_trop_long_garde_debut_fin_et_passages_les_plus_debattus():
    parties = ["## Début\nA", "## Court\nB", "## Long\n" + "C\n" * 30, "## Encore\n" + "D\n" * 20, "## Fin\nE"]
    texte = "\n".join(parties)
    assert alleger(texte, len(texte)) == texte
    court = alleger(texte, 130)
    assert len(court) <= 130 + 20 and "## Début" in court and "## Fin" in court and "C\nC" in court and "[…]" in court


def test_annuaire():
    assert ANNUAIRE.acteur("M. Jean Dupont") == "PA1"
    assert ANNUAIRE.groupe("Mme Ancienne Élue (RN)") == "PO1" and ANNUAIRE.groupe("Mme Inconnue") is None
