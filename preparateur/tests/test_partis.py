from datetime import date

from siege578.modeles import Depute, Voix, VotesDeputes
from siege578.partis import successeurs


def scrutin(**groupes):
    """scrutin(A="123") : les députés 1, 2 et 3 votent dans le groupe A."""
    return VotesDeputes({a: Voix(g, "pour", False, None) for g, acteurs in groupes.items() for a in acteurs}, {})


def test_un_groupe_qui_change_de_nom_garde_ses_membres():
    assert successeurs([scrutin(A="1234", B="789"), scrutin(B="789"), scrutin(C="1235", B="789")], {}) == {"A": "C"}


def test_plusieurs_noms_de_suite_menent_au_dernier():
    assert successeurs([scrutin(A="123"), scrutin(B="123"), scrutin(C="123")], {}) == {"A": "C", "B": "C"}


def test_un_groupe_nouveau_n_a_pas_de_predecesseur():
    assert successeurs([scrutin(A="1234"), scrutin(C="1567")], {}) == {}
    assert successeurs([scrutin(A="1234"), scrutin(A="12", C="34")], {}) == {}  # scission : A existe encore
    assert successeurs([scrutin(A="12", B="34"), scrutin(C="1234")], {}) == {}  # fusion à parts égales


def test_les_membres_qui_n_ont_pas_encore_vote_comptent():
    votes = [scrutin(A="1234"), scrutin(C="1")]
    assert successeurs(votes, {}) == {}
    assert successeurs(votes, {a: Depute(a, "C", None, date(2026, 1, 1)) for a in "1234"}) == {"A": "C"}
