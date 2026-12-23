import pytest

from siege578 import budget


@pytest.fixture(autouse=True)
def plafond_habituel(monkeypatch):
    """Les tests se passent en décembre 2026, avec le plafond de tous les mois."""
    monkeypatch.setattr(budget, "PLAFONDS_DU_MOIS", {})
