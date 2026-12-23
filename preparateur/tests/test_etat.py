import json
import os

import pytest

from siege578.etat import Etat, charger, enregistrer


def _etat():
    return Etat(
        periodes={"2026-12-07": ["V2", "V1"]},
        en_cours={"V1": {"etape": "a_relire", "fiche": {"situation": "Été"}, "motifs": [], "echecs": 1}},
        terminees=["V0"],
        abandons={"V3": "refus"},
        lot={"id": "msgbatch_1", "etapes": {"V1": "a_relire"}, "cout_max": 0.1 + 0.02},
        depenses={"2026-12": 0.1 + 0.2},
        date_activation="2026-12-18",
        publies={"V0": {"loi_id": "D1", "loi_titre": "L'eau", "date": "2026-12-01", "fichier": "V0-a.json"}},
        groupes={"PO1": {"nom": "Écologistes", "sigle": "E", "couleur": "#00FF00"}},
        groupes_publies=["PO0", "PO1"],
        fichier_groupes="groupes-0123456789ab.json",
    )


def test_etat_vide_si_le_fichier_manque(tmp_path):
    etat = charger(tmp_path / "etat.json")
    assert etat == Etat()
    assert (etat.periodes, etat.en_cours, etat.terminees, etat.abandons) == ({}, {}, [], {})
    assert (etat.lot, etat.depenses, etat.date_activation) == (None, {}, None)
    assert (etat.publies, etat.groupes, etat.groupes_publies, etat.fichier_groupes) == ({}, {}, [], None)


def test_etat_identique_apres_enregistrement_et_relecture(tmp_path):
    chemin = tmp_path / "donnees" / "etat.json"
    enregistrer(_etat(), chemin)
    assert charger(chemin) == _etat()


def test_fichier_en_utf8_et_cles_triees(tmp_path):
    chemin = tmp_path / "etat.json"
    enregistrer(_etat(), chemin)
    contenu = chemin.read_bytes().decode("utf-8")
    assert "Été" in contenu and "\r" not in contenu
    assert list(json.loads(contenu)) == sorted(json.loads(contenu))


def test_ecriture_interrompue_laisse_l_ancien_etat(tmp_path, monkeypatch):
    chemin = tmp_path / "etat.json"
    enregistrer(_etat(), chemin)

    def coupure(*_):
        raise OSError("coupure")

    monkeypatch.setattr(os, "replace", coupure)
    with pytest.raises(OSError):
        enregistrer(Etat(), chemin)
    assert charger(chemin) == _etat()


@pytest.mark.parametrize("contenu", ["", "{", "[]", "{}", '{"periodes": {}}'])
def test_etat_abime_n_est_jamais_pris_pour_un_etat_vide(tmp_path, contenu):
    """Repartir de zéro ferait repayer les fiches et oublier les dépenses du mois."""
    chemin = tmp_path / "etat.json"
    chemin.write_text(contenu, encoding="utf-8")
    with pytest.raises(ValueError):
        charger(chemin)
