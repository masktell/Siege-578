import io
import json
import zipfile
from datetime import date

import pytest

from siege578 import amendements
from siege578.amendements import Amendement, lire_amendements
from siege578.dossiers import Acte, DossierLegislatif
from siege578.historique import Pages, _amendements, texte_final
from siege578.pages import URL_TEXTE
from siege578.sources import ErreurSource
from tests.test_transcriptions import ACTEURS

JOUR = date(2026, 1, 1)


def article(numero, texte):
    return f"<p>Article {numero}</p><p>{texte}</p>"


def dossier(*actes, senat=None):
    return DossierLegislatif("D1", "L'eau", "Projet de loi ordinaire", senat, tuple(actes))


def pages(site):
    return Pages(lambda url: site.get(url, ""))


def test_texte_final_complete_par_la_version_precedente():
    d = dossier(Acte("AN1-DEPOT", JOUR, texte="PRJLANR5L17B0001"), Acte("AN1-DEBATS-DEC", JOUR, "adopté", adopte="PRJLANR5L17BTA0002"),
                Acte("ANNLEC-DEBATS-DEC", JOUR, "adopté", adopte="PRJLANR5L17BTA0003"))
    site = {URL_TEXTE.format("PRJLANR5L17B0001"): article(1, "Vieux.") + article(2, "Deux."),
            URL_TEXTE.format("PRJLANR5L17BTA0002"): article(1, "Un."),
            URL_TEXTE.format("PRJLANR5L17BTA0003"): "<p>……………</p>" + article(2, "Deux, final.")}
    blocs, reference = texte_final(d, pages(site))
    assert reference == "PRJLANR5L17BTA0003"
    assert blocs == [("article", "Article 1"), ("alinea", "Un."), ("article", "Article 2"), ("alinea", "Deux, final.")]


def test_texte_final_introuvable():
    with pytest.raises(ValueError, match="D1"):
        texte_final(dossier(), pages({}))


def test_un_gros_rapport_est_lu_en_tomes():
    site = {URL_TEXTE.format("R-tI"): "<p>Un</p>", URL_TEXTE.format("R-tII"): "<p>Deux</p>"}
    assert [p.texte for p in pages(site).rapport("R")] == ["Un", "Deux"]


@pytest.mark.parametrize("page, attendu", [("<p>Délibéré en séance publique, à Paris</p>", True), ("<p>Texte de la commission</p>", False)])
def test_vote_du_senat(page, attendu):
    senat = '<h3>Commission mixte paritaire (accord)</h3><a href="/petite-loi-ameli/2026-2027/234.html">'
    site = {"https://senat/d": senat, "https://www.senat.fr/petite-loi-ameli/2026-2027/234.html": page}
    assert pages(site).senat_a_adopte(dossier(senat="https://senat/d")) is attendu
    assert not pages(site).senat_a_adopte(dossier())


def test_amendements_debattus_seulement_les_adoptes_d_abord_si_la_place_manque():
    def un(numero, sort):
        return Amendement("T", numero, "Mme X", "RN", "article 1", sort, "c" * 2000, "m" * 2000)

    d = dossier(Acte("AN1-DEPOT", JOUR, texte="T"))
    texte = _amendements([un("1", "Rejeté"), un("2", "Irrecevable"), un("3", "Non soutenu"), un("4", "Adopté")], d)
    assert "n° 1 (commission, première lecture) — auteur : Mme X (RN)" in texte and "n° 4" in texte
    assert "n° 2" not in texte and "n° 3" not in texte
    beaucoup = [un(str(i), "Rejeté") for i in range(1000)] + [un("9999", "Adopté")]
    assert "n° 9999" in _amendements(beaucoup, d) and len(_amendements(beaucoup, d)) < 260_000


def archive():
    brut = {"amendement": {
        "texteLegislatifRef": "T", "identification": {"numeroLong": "7"},
        "signataires": {"auteur": {"acteurRef": "PA1", "groupePolitiqueRef": "PO1"}, "libelle": "M. Dupont"},
        "pointeurFragmentTexte": {"division": {"articleDesignation": "Article 1"}},
        "corps": {"contenuAuteur": {"dispositif": "<p>Baisser&#160;le prix.</p>", "exposeSommaire": "<p>Trop cher.</p>"}},
        "cycleDeVie": {"sort": "Rejeté", "etatDesTraitements": {"etat": {"libelle": "Discuté"}}},
    }}
    f = io.BytesIO()
    with zipfile.ZipFile(f, "w") as z:
        z.writestr("json/D1/T/a.json", json.dumps(brut))
        z.writestr("json/D2/T/b.json", "illisible")
    return f.getvalue()


def test_lecture_a_distance_des_seuls_amendements_voulus(monkeypatch):
    contenu = archive()

    class Reponse(io.BytesIO):
        status = 206

        def __init__(self, donnees):
            super().__init__(donnees)
            self.headers = {"Content-Length": str(len(contenu))}

    def ouvrir(requete, timeout=None):
        if requete.get_method() == "HEAD":
            return Reponse(b"")
        debut, _, fin = requete.get_header("Range").removeprefix("bytes=").partition("-")
        return Reponse(contenu[int(debut) : int(fin) + 1])

    monkeypatch.setattr(amendements.urllib.request, "urlopen", ouvrir)
    [a] = lire_amendements({"D1"}, ACTEURS)["D1"]
    assert (a.texte_ref, a.numero, a.sigle, a.sort, a.contenu, a.motif) == ("T", "7", "RN", "Rejeté", "Baisser le prix.", "Trop cher.")
    assert lire_amendements(set(), ACTEURS) == {}


def test_un_site_qui_ne_repond_plus_est_une_erreur(monkeypatch):
    def panne(requete, timeout=None):
        raise OSError("panne")

    monkeypatch.setattr(amendements.urllib.request, "urlopen", panne)
    monkeypatch.setattr("time.sleep", lambda _: None)
    with pytest.raises((ErreurSource, OSError)):
        lire_amendements({"D1"}, ACTEURS)
