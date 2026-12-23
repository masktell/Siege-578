from datetime import datetime

from siege578 import budget
from siege578.budget import PLAFOND, cout, mois, plafond


def test_cout_au_tarif_batch():
    assert cout(1_000_000, 100_000) == 1.5
    assert cout(0, 0) == 0.0


def test_plafond_mensuel():
    assert PLAFOND == 5.00


def test_un_mois_peut_avoir_son_propre_plafond(monkeypatch):
    monkeypatch.setattr(budget, "PLAFONDS_DU_MOIS", {"2026-12": 7.00})
    assert (plafond("2026-12"), plafond("2027-01")) == (7.00, 5.00)


def test_mois_civil():
    assert mois(datetime(2026, 12, 31, 23, 59)) == "2026-12"
    assert mois(datetime(2027, 1, 1)) == "2027-01"
