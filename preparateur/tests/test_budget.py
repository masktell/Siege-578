from datetime import datetime

from siege578.budget import PLAFOND, cout, mois


def test_cout_au_tarif_batch():
    assert cout(1_000_000, 100_000) == 1.5
    assert cout(0, 0) == 0.0


def test_plafond_mensuel():
    assert PLAFOND == 5.00


def test_mois_civil():
    assert mois(datetime(2026, 12, 31, 23, 59)) == "2026-12"
    assert mois(datetime(2027, 1, 1)) == "2027-01"
