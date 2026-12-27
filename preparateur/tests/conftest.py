import pytest

from siege578 import budget


@pytest.fixture(autouse=True)
def plafond_habituel(monkeypatch):
    """Les montants des tests sont calculés pour un plafond de 5 $ par mois."""
    monkeypatch.setattr(budget, "PLAFOND", 5.00)
