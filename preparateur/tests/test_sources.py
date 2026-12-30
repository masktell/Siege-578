import io
import json
import urllib.request
import zipfile
from datetime import date

import pytest

from siege578 import sources
from siege578.sources import (
    ErreurSource,
    lire_acteurs,
    lire_comptes_rendus,
    noms_des_comptes_rendus,
    lire_scrutins,
    SiteEnMaintenance,
    telecharger,
)

NS = "http://schemas.assemblee-nationale.fr/referentiel"


def zip_de(chemin, fichiers):
    with zipfile.ZipFile(chemin, "w") as z:
        for nom, contenu in fichiers.items():
            z.writestr(nom, contenu)
    return chemin


def vote_groupe(ref, position, pour, contre, abst):
    return {
        "organeRef": ref,
        "nombreMembresGroupe": "10",
        "vote": {
            "positionMajoritaire": position,
            "decompteVoix": {
                "nonVotants": "0",
                "pour": str(pour),
                "contre": str(contre),
                "abstentions": str(abst),
                "nonVotantsVolontaires": "0",
            },
        },
    }


def scrutin_json(uid="VTANR5L17V10191", numero="10191", groupes=None, objet=None):
    if groupes is None:
        groupes = [
            vote_groupe("PO845401", "contre", 0, 20, 0),
            vote_groupe("PO800490", "pour", 22, 0, 4),
        ]
    if objet is None:
        objet = {
            "libelle": "l'amendement n° 12",
            "dossierLegislatif": {"libelle": "Le logement", "dossierRef": "DLR5L17N55071"},
        }
    return {
        "scrutin": {
            "uid": uid,
            "numero": numero,
            "seanceRef": "RUANR5L17S2027IDS31004",
            "dateScrutin": "2026-11-30",
            "typeVote": {"codeTypeVote": "SPO", "libelleTypeVote": "scrutin public ordinaire"},
            "sort": {"code": "rejeté", "libelle": "l'Assemblée nationale n'a pas adopté"},
            "titre": "l'amendement n° 12 de M. X.",
            "objet": objet,
            "syntheseVote": {
                "nombreVotants": "56",
                "decompte": {"pour": "22", "contre": "30", "abstentions": "4"},
            },
            "ventilationVotes": {"organe": {"groupes": {"groupe": groupes}}},
        }
    }


def test_scrutin_complet(tmp_path):
    z = zip_de(tmp_path / "s.zip", {"json/a.json": json.dumps(scrutin_json())})
    (s,) = lire_scrutins(z)
    assert (s.uid, s.numero, s.date) == ("VTANR5L17V10191", 10191, date(2026, 11, 30))
    assert (s.type_code, s.type_libelle) == ("SPO", "scrutin public ordinaire")
    assert s.sort == "rejeté"
    assert s.seance_ref == "RUANR5L17S2027IDS31004"
    assert (s.dossier_ref, s.dossier_libelle) == ("DLR5L17N55071", "Le logement")
    assert (s.votants, s.pour, s.contre, s.abstentions) == (56, 22, 30, 4)
    assert [(g.organe_ref, g.position, g.pour, g.contre, g.abstentions) for g in s.groupes] == [
        ("PO845401", "contre", 0, 20, 0),
        ("PO800490", "pour", 22, 0, 4),
    ]


def test_groupe_unique_en_objet(tmp_path):
    brut = scrutin_json(groupes=vote_groupe("PO845401", "contre", 0, 20, 0))
    z = zip_de(tmp_path / "s.zip", {"json/a.json": json.dumps(brut)})
    (s,) = lire_scrutins(z)
    assert [g.organe_ref for g in s.groupes] == ["PO845401"]


def test_scrutin_sans_dossier(tmp_path):
    brut = scrutin_json(objet={"libelle": "motion", "dossierLegislatif": None})
    z = zip_de(tmp_path / "s.zip", {"json/a.json": json.dumps(brut)})
    (s,) = lire_scrutins(z)
    assert s.dossier_ref is None and s.dossier_libelle is None


def test_scrutins_tries_par_numero(tmp_path):
    z = zip_de(
        tmp_path / "s.zip",
        {
            "json/b.json": json.dumps(scrutin_json("B", "9")),
            "json/a.json": json.dumps(scrutin_json("A", "10")),
        },
    )
    assert [s.numero for s in lire_scrutins(z)] == [9, 10]


def compte_rendu(seance, contenu):
    return (
        f'<?xml version="1.0" encoding="UTF-8"?><compteRendu xmlns="{NS}">'
        f"<uid>CR</uid><seanceRef>{seance}</seanceRef><contenu>{contenu}</contenu></compteRendu>"
    )


def paragraphe(acteur, nom, texte):
    return (
        f'<paragraphe id_acteur="{acteur}"><orateurs><orateur><nom>{nom}</nom><id>1</id>'
        f"</orateur></orateurs><texte>{texte}</texte></paragraphe>"
    )


CONTENU = (
    '<point nivpoint="1"><orateurs/><texte>Projet de loi logement</texte>'
    + paragraphe("PA1", "M. Jean Dupont", "Il faut\u00a0agir\u202fvite.")
    + '<point nivpoint="2"><orateurs/><texte>Article 1</texte>'
    + paragraphe("PA2", "Mme Claire Martin", "Je <italique>m\u2019oppose</italique> à cet article.")
    + "</point></point>"
    + '<point nivpoint="2"><orateurs/>' + paragraphe("PA3", "M. Sans Titre", "Ignoré ?") + "</point>"
)


def test_compte_rendu_ordre_et_titres(tmp_path):
    z = zip_de(tmp_path / "cr.zip", {"xml/cr1.xml": compte_rendu("S1", CONTENU)})
    paroles = lire_comptes_rendus(z, {"S1"})["S1"]
    assert [(p.titre, p.niveau, p.orateur, p.acteur_ref, p.texte) for p in paroles] == [
        (True, 1, "", None, "Projet de loi logement"),
        (False, None, "M. Jean Dupont", "PA1", "Il faut agir vite."),
        (True, 2, "", None, "Article 1"),
        (False, None, "Mme Claire Martin", "PA2", "Je m\u2019oppose à cet article."),
        # un point sans balise texte ne produit aucune Parole, ses paragraphes restent
        (False, None, "M. Sans Titre", "PA3", "Ignoré ?"),
    ]


def test_seules_les_seances_demandees(tmp_path):
    z = zip_de(
        tmp_path / "cr.zip",
        {
            "xml/a.xml": compte_rendu("S1", CONTENU),
            "xml/b.xml": compte_rendu("S2", CONTENU),
            "xml/lisez-moi.txt": "ignoré",
        },
    )
    assert set(lire_comptes_rendus(z, {"S2", "S9"})) == {"S2"}
    assert noms_des_comptes_rendus(z, {"S2", "S9"}) == {"S2": "b"}


def test_instant_de_chaque_parole(tmp_path):
    contenu = "".join(
        paragraphe("PA1", "M. Jean Dupont", "Oui.").replace("<texte>", f"<texte{s}>") for s in (' stime="920.67"', ' stime=""', "")
    )
    z = zip_de(tmp_path / "cr.zip", {"xml/a.xml": compte_rendu("S1", contenu)})
    assert [p.instant for p in lire_comptes_rendus(z, {"S1"})["S1"]] == [920, None, None]


def acteur_json(uid, mandats):
    return json.dumps({"acteur": {"uid": {"#text": uid}, "mandats": {"mandat": mandats}}})


def organe_json(ref, code="GP"):
    return json.dumps(
        {
            "organe": {
                "uid": ref,
                "codeType": code,
                "libelle": "Rassemblement National",
                "libelleAbrev": "RN",
                "couleurAssociee": "#313567",
            }
        }
    )


def test_groupe_actif_du_depute(tmp_path):
    ancien = {"typeOrgane": "GP", "dateFin": "2025-01-01", "organes": {"organeRef": "PO_ANCIEN"}}
    actuel = {"typeOrgane": "GP", "dateFin": None, "organes": {"organeRef": "PO845401"}}
    commission = {"typeOrgane": "COMPER", "dateFin": None, "organes": {"organeRef": "PO1"}}
    z = zip_de(
        tmp_path / "amo.zip",
        {
            "json/acteur/PA1.json": acteur_json("PA1", [ancien, actuel, commission]),
            "json/acteur/PA2.json": acteur_json("PA2", ancien),
            "json/acteur/PA3.json": acteur_json("PA3", actuel),
            "json/organe/PO845401.json": organe_json("PO845401"),
            "json/organe/PO1.json": organe_json("PO1", "COMPER"),
        },
    )
    acteurs = lire_acteurs(z)
    assert acteurs.groupe_par_acteur == {"PA1": "PO845401", "PA3": "PO845401"}
    assert list(acteurs.groupes) == ["PO845401"]
    g = acteurs.groupes["PO845401"]
    assert (g.nom, g.sigle, g.couleur) == ("Rassemblement National", "RN", "#313567")


def test_page_de_maintenance_reconnue(tmp_path, monkeypatch):
    monkeypatch.setattr(sources.time, "sleep", lambda _: None)
    page = "<!DOCTYPE html>\n<html><title>Site en cours de maintenance</title></html>".encode()
    monkeypatch.setattr(urllib.request, "urlopen", lambda *_, **__: FausseReponse(page))
    with pytest.raises(SiteEnMaintenance):
        telecharger(tmp_path)
    assert not list(tmp_path.iterdir())


def test_une_autre_page_web_reste_une_erreur(tmp_path, monkeypatch):
    monkeypatch.setattr(sources.time, "sleep", lambda _: None)
    monkeypatch.setattr(urllib.request, "urlopen", lambda *_, **__: FausseReponse(b"<html>Introuvable</html>"))
    with pytest.raises(ErreurSource) as e:
        telecharger(tmp_path)
    assert not isinstance(e.value, SiteEnMaintenance)


def test_zip_corrompu_echoue(tmp_path, monkeypatch):
    monkeypatch.setattr(sources.time, "sleep", lambda _: None)
    appels = []

    def faux_urlopen(requete, timeout=None):
        appels.append(requete.full_url)
        return FausseReponse(b"ceci n'est pas un zip")

    monkeypatch.setattr(urllib.request, "urlopen", faux_urlopen)
    existant = zip_de(tmp_path / "scrutins.zip", {"a.json": "{}"})
    avant = existant.read_bytes()
    with pytest.raises(ErreurSource):
        telecharger(tmp_path)
    assert existant.read_bytes() == avant
    assert len(appels) == 3
    assert not list(tmp_path.glob("*.part"))


class FausseReponse(io.BytesIO):
    def __init__(self, contenu, status=200, **entetes):
        super().__init__(contenu)
        self.status, self.headers = status, entetes


def test_un_transfert_coupe_reprend_ou_il_s_est_arrete(tmp_path, monkeypatch):
    monkeypatch.setattr("siege578.sources.time.sleep", lambda _: None)
    entier = zip_de(tmp_path / "source.zip", {"a.json": "{}"}).read_bytes()
    demandes = []

    def faux_urlopen(requete, timeout=None):
        demandes.append((requete.get_header("Range"), requete.get_header("If-range")))
        if len(demandes) == 1:
            return FausseReponse(entier[:40], **{"Content-Length": str(len(entier)), "ETag": '"v1"'})
        # La deuxième reprise n'apporte rien : la suivante repart du même endroit.
        return FausseReponse({2: entier[40:60], 3: b"", 4: entier[60:]}[len(demandes)], status=206)

    monkeypatch.setattr(urllib.request, "urlopen", faux_urlopen)
    telecharger(tmp_path / "archives", ["cr.zip"])
    assert (tmp_path / "archives" / "cr.zip").read_bytes() == entier
    assert demandes == [(None, None), ("bytes=40-", '"v1"'), *[("bytes=60-", '"v1"')] * 2]


def test_un_transfert_qui_n_avance_plus_est_une_erreur(tmp_path, monkeypatch):
    monkeypatch.setattr("siege578.sources.time.sleep", lambda _: None)
    monkeypatch.setattr(
        urllib.request, "urlopen", lambda *_, **__: FausseReponse(b"", **{"Content-Length": "9", "ETag": '"v1"'})
    )
    with pytest.raises(ErreurSource, match="coupé à 0 octets sur 9"):
        telecharger(tmp_path, ["cr.zip"])


def test_telechargement_ecrit_toutes_les_archives(tmp_path, monkeypatch):
    zip_valide = io.BytesIO()
    with zipfile.ZipFile(zip_valide, "w") as z:
        z.writestr("a.json", "{}")
    urls = []

    def faux_urlopen(requete, timeout=None):
        urls.append(requete.full_url)
        return FausseReponse(zip_valide.getvalue())

    monkeypatch.setattr(urllib.request, "urlopen", faux_urlopen)
    telecharger(tmp_path / "archives")
    assert sorted(p.name for p in (tmp_path / "archives").iterdir()) == [
        "amo.zip",
        "cr.zip",
        "dossiers.zip",
        "scrutins.zip",
    ]
    assert all(u.startswith("https://data.assemblee-nationale.fr/static/openData/repository/17/") for u in urls)
    assert any(u.endswith("AMO10_deputes_actifs_mandats_actifs_organes.json.zip") for u in urls)


def test_telechargement_des_seules_archives_demandees(tmp_path, monkeypatch):
    demandes = []
    monkeypatch.setattr("siege578.sources._telecharger_un", lambda url, cible: demandes.append(cible.name))
    telecharger(tmp_path, ["scrutins.zip", "amo.zip"])
    assert demandes == ["scrutins.zip", "amo.zip"]


def test_saut_de_ligne_donne_une_espace(tmp_path):
    contenu = paragraphe("PA1", "M. Jean Dupont", "L'amendement est défendu.<br/>Quel est l'avis ?")
    z = zip_de(tmp_path / "cr.zip", {"xml/cr1.xml": compte_rendu("S1", contenu)})
    (parole,) = lire_comptes_rendus(z, {"S1"})["S1"]
    assert parole.texte == "L'amendement est défendu. Quel est l'avis ?"
