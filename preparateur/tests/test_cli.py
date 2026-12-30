import json
import logging
from datetime import date, datetime, timedelta, timezone
from functools import partial

import anthropic
import pytest

from siege578 import cli
from siege578.amendements import Amendement
from siege578.budget import cout
from siege578.cli import ErreurConfiguration, ErreurPreparation, executer, lire_options, main
from siege578.etat import Etat, charger, enregistrer
from siege578.historique import Pages
from siege578.lots import CreditsEpuises
from siege578.videos import URL_COMPTE_RENDU
from siege578.pages import URL_TEXTE
from siege578.pcloud import ErreurDepot
from siege578.sources import ErreurSource, SiteEnMaintenance
from tests.test_lots import FICHE, NOMMEE, SANS_CREDITS, SOLDE, FauxClient, entree, refus, reussi
from tests.test_sources import acteur_json, compte_rendu, organe_json, paragraphe, scrutin_json, zip_de

MAINTENANT = datetime(2026, 12, 18, 6, 0, tzinfo=timezone.utc)
CODE = "kZsecretXYZ"
LIEN = f"https://u.pcloud.link/#page=puplink&code={CODE}"
FICHIERS = ["V1", "texte", "debat", "debat", "groupes", "index"]  # déposés pour une loi


def sujet(nom):
    """« V1 » pour « 2026-12-01_titre_V1-0123456789ab.json », « texte », « debat », « groupes » ou « index »."""
    return nom.rpartition("_")[2].split("-")[0]
RAPPORT = """<p>TRAVAUX DE LA COMMISSION</p><p>Lors de sa réunion du {jour} décembre 2026, la commission examine la proposition de loi.</p>
<p><b>M. Jean Dupont (RN).</b> L'eau manque partout.</p><p><i>La commission rejette l'amendement.</i></p>
<p><b>Mme Durand (RN).</b> Merci.</p>"""


class FauxDepot:
    def __init__(self):
        self.fichiers = []
        self.refuser = None  # début du nom d'un fichier refusé
        self.a_chaque_depot = lambda: None

    def deposer(self, nom, contenu):
        self.a_chaque_depot()
        if self.refuser is not None and sujet(nom).startswith(self.refuser.rstrip("-")):
            raise ErreurDepot("pCloud ne répond pas.")
        self.fichiers.append((nom, contenu))

    @property
    def noms(self):
        return [nom for nom, _ in self.fichiers]

    def deposer_lot(self, fichiers):
        for nom, contenu in fichiers:
            self.deposer(nom, contenu)

    def contenu(self, debut):
        return json.loads([c for nom, c in self.fichiers if sujet(nom) == debut.rstrip("-")][-1])


class Monde:
    """Archives miniatures, faux site de l'Assemblée, faux client, faux dépôt et état sur disque."""

    def __init__(self, racine):
        self.racine = racine
        self.chemin = racine / "donnees" / "etat.json"
        self.scrutins, self.dossiers, self.seances, self.site = {}, {}, {}, {}
        self.organes = {"PO845401": organe_json("PO845401")}
        self.depot = FauxDepot()
        self.client = FauxClient({})
        self.clients = self.depots = 0
        self.maintenant = MAINTENANT

    def scrutin(self, numero, jour, conclusion="adoptée sans modification", titre="l'ensemble de la proposition de loi sur l'eau"):
        """Une loi venue du Sénat, débattue en commission la veille puis votée le jour donné."""
        uid, seance, loi = f"V{numero}", f"S{numero}", f"D{numero}"
        brut = scrutin_json(uid, str(numero), objet={"libelle": titre, "dossierLegislatif": {"libelle": "L'eau", "dossierRef": loi}})
        brut["scrutin"] |= {"dateScrutin": jour, "seanceRef": seance, "titre": titre, "sort": {"code": "adopté"}}
        self.scrutins[uid] = brut
        texte, rapport = f"PIONANR5L17B{1000 + numero}", f"RAPPANR5L17B{2000 + numero}"

        def acte(code, quand, **reste):
            return {"codeActe": code, "dateActe": quand and f"{quand}T00:00:00.000+01:00", **reste}

        veille = (date.fromisoformat(jour) - timedelta(days=1)).isoformat()
        self.dossiers[loi] = {"dossierParlementaire": {
            "titreDossier": {"titre": f"L'eau {numero}", "senatChemin": None},
            "procedureParlementaire": {"libelle": "Proposition de loi ordinaire"},
            "actesLegislatifs": {"acteLegislatif": [
                acte("SN1-DEBATS-DEC", "2026-01-05", statutConclusion={"libelle": "adoptée"}),
                acte("AN1-DEPOT", "2026-01-06", texteAssocie=texte),
                acte("AN1-COM-FOND-RAPPORT", veille, texteAssocie=rapport),
                acte("AN1-DEBATS-DEC", jour, statutConclusion={"libelle": conclusion}, voteRefs={"voteRef": uid}),
            ]},
        }}
        self.site[URL_TEXTE.format(texte)] = "<p>PROPOSITION DE LOI</p><p>Article 1er</p><p>Le prix de l'eau est fixé.</p>"
        self.site[URL_TEXTE.format(rapport)] = RAPPORT.format(jour=date.fromisoformat(veille).day)
        self.seances[seance] = compte_rendu(
            seance,
            f'<point nivpoint="1"><texte>L\'eau {numero}</texte>'
            + paragraphe("PA1", "M. Jean Dupont", f"Le texte n° {1000 + numero} est utile.").replace("<texte>", '<texte stime="42.5">')
            + paragraphe("PA2", "Mme la présidente", "Voici le résultat du scrutin : Nombre de votants 56 Pour l'adoption 48")
            + "</point>",
        )
        return uid

    def amendements(self, refs, acteurs):
        return {ref: [Amendement("PIONANR5L17B1001", "7", "Mme Durand", "RN", "article 1", "Rejeté", "Baisser le prix.", "Trop cher.")]
                for ref in refs}

    def reponses(self, *uids, suite=None):
        self.client.reponses |= {uid: list(suite or [reussi(FICHE)]) for uid in uids}

    def archives(self):
        dossier = self.racine / "archives"
        dossier.mkdir(exist_ok=True)
        zip_de(dossier / "scrutins.zip", {f"json/{u}.json": json.dumps(b) for u, b in self.scrutins.items()})
        zip_de(dossier / "dossiers.zip", {f"json/{u}.json": json.dumps(b) for u, b in self.dossiers.items()})
        zip_de(dossier / "cr.zip", {f"xml/{s}.xml": x for s, x in self.seances.items()})
        mandat = {"typeOrgane": "GP", "dateFin": None, "organes": {"organeRef": "PO845401"}}
        zip_de(dossier / "amo.zip", {
            "json/acteur/PA1.json": acteur_json("PA1", mandat),
            **{f"json/organe/{ref}.json": organe for ref, organe in self.organes.items()},
        })
        return dossier

    def creer_client(self):
        self.clients += 1
        return self.client

    def creer_depot(self):
        self.depots += 1
        return self.depot

    def attendre(self, secondes):
        self.maintenant += timedelta(seconds=secondes)

    def lancer(self, *arguments, mode="normal", **remplacements):
        outils = {
            "creer_client": self.creer_client, "creer_depot": self.creer_depot,
            "maintenant": lambda: self.maintenant, "attendre": self.attendre, "archives": self.archives,
            "pages": Pages(lambda url: self.site.get(url, "")), "amendements": self.amendements,
        } | remplacements
        executer(lire_options(["--mode", mode, "--racine", str(self.racine), *arguments]), **outils)

    @property
    def etat(self):
        return charger(self.chemin)

    def partir_de(self, **champs):
        enregistrer(Etat(**champs), self.chemin)


@pytest.fixture
def monde(tmp_path, caplog):
    caplog.set_level(logging.INFO)
    m = Monde(tmp_path)
    m.partir_de(date_activation="2026-12-01")
    return m


# --- Parcours ---------------------------------------------------------------


def test_parcours_complet(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    video = "https://videos-diffusion.assemblee-nationale.fr/hemi_1.smil/master.m3u8"
    monde.site |= {URL_COMPTE_RENDU.format("S1"): f'<button data-content="{video}">', video: "#EXTM3U"}
    monde.scrutin(2, "2026-11-30")  # avant le premier jour traité
    monde.scrutin(3, "2026-12-03", conclusion="modifiée")  # retourne au Sénat
    monde.scrutin(4, "2026-12-04", titre="l'article 2 de la proposition de loi sur l'eau")
    monde.reponses("V1")
    monde.lancer()

    etat = monde.etat
    assert (etat.en_cours, etat.lot, etat.abandons) == ({}, None, {})
    assert [sujet(n) for n in monde.depot.noms] == FICHIERS
    v1, texte, commission, seance, groupes, _ = monde.depot.noms
    assert etat.publies == {
        "V1": {"loi_id": "D1", "loi_titre": "L'eau 1", "date": "2026-12-02", "fichier": v1, "categorie": "environnement"},
    }
    index = monde.depot.contenu("index")
    assert index["groupes"] == groupes == etat.fichier_groupes
    assert [s["fichier"] for loi in index["lois"] for s in loi["scrutins"]] == [v1]
    page = monde.depot.contenu("V1")
    assert (page["fiche"], page["a_verifier"], page["texte"]) == (FICHE, False, texte)
    assert page["debats"] == [
        {"titre": "En commission, première lecture", "date": "2026-12-01", "fichier": commission},
        {"titre": "Vote final", "date": "2026-12-02", "fichier": seance},
    ]
    assert monde.depot.contenu("texte")["blocs"][-1] == {"t": "alinea", "x": "Le prix de l'eau est fixé."}
    assert any("Nombre de votants" in p["texte"] for p in monde.depot.contenu("debat")["paroles"])
    assert monde.depot.contenu("debat")["video"] == video
    bilan = caplog.messages[-1]
    for attendu in ("1 loi(s) retenue(s)", "1 page(s) déposée(s)", "0 à vérifier", f"{etat.depenses['2026-12']:.4f} $"):
        assert attendu in bilan


def test_tout_l_historique_est_envoye_a_claude_sans_le_resultat(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.lancer()
    [[demande]] = monde.client.crees
    message = demande["params"]["messages"][0]["content"]
    for attendu in ("Le prix de l'eau est fixé.", "L'eau manque partout.", "Le texte n° 1001 est utile.", "Baisser le prix.", "- RN : "):
        assert attendu in message
    assert "Nombre de votants" not in message


def test_un_texte_revient_quand_son_sort_est_connu(monde):
    monde.scrutin(1, "2026-12-02", conclusion="modifiée")
    monde.lancer()
    assert monde.etat.en_cours == {} and not monde.client.crees
    monde.dossiers["D1"]["dossierParlementaire"]["actesLegislatifs"]["acteLegislatif"].append(
        {"codeActe": "SN2-DEBATS-DEC", "dateActe": "2026-12-17", "statutConclusion": {"libelle": "adoptée sans modification"}}
    )
    monde.reponses("V1")
    monde.lancer()
    assert list(monde.etat.publies) == ["V1"]


def test_une_page_du_senat_illisible_laisse_le_vote_en_attente(monde):
    monde.scrutin(1, "2026-12-02", titre="l'ensemble de la proposition de loi sur l'eau (texte de la commission mixte paritaire)")
    monde.scrutin(2, "2026-12-03")
    monde.dossiers["D1"]["dossierParlementaire"]["titreDossier"]["senatChemin"] = "https://www.senat.fr/d.html"
    monde.reponses("V2")

    def lire(url):
        if "senat" in url:
            raise OSError("panne")
        return monde.site.get(url, "")

    monde.lancer(pages=Pages(lire))
    assert list(monde.etat.publies) == ["V2"] and monde.etat.en_cours == {}


def test_un_compte_rendu_manquant_reporte_le_vote(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    debat = monde.seances.pop("S1")
    monde.lancer()
    assert monde.etat.en_cours == {} and "V1 reporté" in caplog.text
    monde.seances["S1"] = debat
    monde.reponses("V1")
    monde.lancer()
    assert list(monde.etat.publies) == ["V1"]


def test_une_page_mal_ecrite_est_corrigee_puis_signalee(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    vide = {**FICHE, "contexte": ""}
    monde.reponses("V1", suite=[reussi(vide), reussi(vide)])
    monde.lancer()
    assert "historique>" not in monde.client.crees[1][0]["params"]["messages"][0]["content"]
    assert monde.depot.contenu("V1")["a_verifier"] is True
    assert monde.etat.remarques["V1"] and "V1 à vérifier : " in caplog.text


def test_une_page_qui_nomme_un_parti_n_est_pas_deposee(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-03")
    monde.reponses("V1", suite=[reussi(NOMMEE), reussi(NOMMEE)])
    monde.reponses("V2")
    monde.lancer()
    assert list(monde.etat.abandons) == ["V1"] and list(monde.etat.publies) == ["V2"]
    assert "V1" not in [sujet(n) for n in monde.depot.noms] and "1 abandon(s)" in caplog.messages[-1]
    monde.lancer()
    assert len(monde.client.crees) == 2  # jamais redemandée


def test_relance_sans_nouveaute(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.lancer()
    avant, fichiers = monde.chemin.read_bytes(), list(monde.depot.fichiers)
    monde.lancer(creer_client=interdit)
    assert monde.depot.fichiers == fichiers
    assert monde.chemin.read_bytes() == avant


def test_l_index_garde_les_anciennes_pages_et_les_groupes_inchanges(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.lancer()
    monde.scrutin(2, "2026-12-08")
    monde.reponses("V2")
    monde.maintenant += timedelta(days=1)
    monde.lancer()
    assert [sujet(n) for n in monde.depot.noms[6:]] == ["V2", "texte", "debat", "debat", "index"]
    assert [s["uid"] for loi in monde.depot.contenu("index")["lois"] for s in loi["scrutins"]] == ["V2", "V1"]


# --- Pannes et reprises -----------------------------------------------------


@pytest.mark.parametrize("refuse", ["V1", "texte", "debat", "groupes", "index"])
def test_echec_d_un_depot_puis_reprise_sans_claude(monde, refuse):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.depot.refuser = refuse
    with pytest.raises(ErreurDepot):
        monde.lancer()
    etat = monde.etat
    assert etat.en_cours["V1"]["etape"] == "prete" and (etat.publies, etat.fichier_groupes) == ({}, None)
    monde.depot = FauxDepot()
    monde.lancer(creer_client=interdit)
    assert [sujet(n) for n in monde.depot.noms] == FICHIERS
    assert monde.etat.en_cours == {} and list(monde.etat.publies) == ["V1"]


def test_une_page_n_est_publiee_qu_apres_l_index(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    vus = []
    monde.depot.a_chaque_depot = lambda: vus.append((monde.etat.en_cours["V1"]["etape"], monde.etat.publies))
    monde.lancer()
    assert vus == [("prete", {})] * len(FICHIERS)


@pytest.mark.parametrize("erreur", [RuntimeError("imprévu"), ErreurConfiguration("ANTHROPIC_API_KEY manque.")])
def test_claude_injoignable_les_pages_pretes_sont_deposees(monde, erreur):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-08")
    monde.partir_de(date_activation="2026-12-01", en_cours={"V1": entree("prete", FICHE, a_verifier=False)})

    def panne():
        raise erreur

    with pytest.raises(type(erreur)):
        monde.lancer(creer_client=panne)
    assert [sujet(n) for n in monde.depot.noms] == FICHIERS
    assert list(monde.etat.publies) == ["V1"] and list(monde.etat.en_cours) == ["V2"]


def test_credits_epuises_alerte_puis_rattrapage_de_tous_les_jours(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.lancer()
    deposes = len(monde.depot.noms)

    monde.client.panne_comptage = refus(400, "invalid_request_error", SOLDE)
    for numero in (2, 3, 4):  # une loi nouvelle chaque nuit, sans crédits
        monde.maintenant += timedelta(days=1)
        monde.scrutin(numero, f"2026-12-{numero + 10}")
        with pytest.raises(anthropic.APIStatusError):
            monde.lancer()
    assert [sujet(n) for n in monde.depot.noms[deposes:]] == ["index"]  # signalé une seule fois
    index = monde.depot.contenu("index")
    assert index["alerte"] == monde.etat.alerte == {"type": "credits", "depuis": "2026-12-19"}
    assert [s["uid"] for loi in index["lois"] for s in loi["scrutins"]] == ["V1"]
    assert list(monde.etat.en_cours) == ["V2", "V3", "V4"] and "Crédits Claude épuisés" in caplog.text

    monde.client.panne_comptage = None
    monde.maintenant += timedelta(days=1)
    monde.reponses("V2", "V3", "V4")
    monde.lancer()
    index = monde.depot.contenu("index")
    assert "alerte" not in index and monde.etat.alerte is None
    assert [s["uid"] for loi in index["lois"] for s in loi["scrutins"]] == ["V4", "V3", "V2", "V1"]
    assert monde.etat.en_cours == {} and monde.etat.abandons == {}


ALERTE = {"type": "credits", "depuis": "2026-12-10"}


def test_credits_epuises_en_cours_de_lot_la_page_prete_part_avec_l_alerte(monde):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-03")
    monde.reponses("V1")
    monde.reponses("V2", suite=[SANS_CREDITS])
    with pytest.raises(CreditsEpuises):
        monde.lancer()
    assert [sujet(n) for n in monde.depot.noms] == FICHIERS  # un seul index
    assert monde.depot.contenu("index")["alerte"]["type"] == "credits"
    assert list(monde.etat.publies) == ["V1"] and monde.etat.en_cours == {"V2": entree()}


@pytest.mark.parametrize(("champs", "consultations", "reste"), [
    ({"depenses": {"2026-12": 7.0}}, 0, True),  # plafond atteint : rien ne prouve la recharge
    ({}, 400, False),  # lot accepté, pas encore fini
])
def test_l_alerte_part_quand_claude_accepte_de_nouveau(monde, champs, consultations, reste):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json", alerte=ALERTE, **champs)
    monde.reponses("V1")
    monde.client.consultations = consultations
    monde.lancer()
    assert monde.etat.alerte == (ALERTE if reste else None)
    assert [sujet(n) for n in monde.depot.noms] == ([] if reste else ["index"])


def test_plafond_atteint_alerte_puis_rattrapage_le_mois_suivant(monde):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json", depenses={"2026-12": 5.0})
    monde.reponses("V1")
    for _ in range(3):  # un passage par heure : l'alerte est signalée une seule fois, sans erreur
        monde.lancer()
        monde.maintenant += timedelta(hours=1)
    assert monde.client.crees == [] and [sujet(n) for n in monde.depot.noms] == ["index"]
    jour = MAINTENANT.date().isoformat()
    assert monde.depot.contenu("index")["alerte"] == monde.etat.alerte == {"type": "plafond", "depuis": jour}

    monde.maintenant += timedelta(days=31)
    monde.lancer()
    assert monde.etat.alerte is None and "alerte" not in monde.depot.contenu("index")
    assert list(monde.etat.publies) == ["V1"]


def test_plafond_atteint_en_cours_de_route_les_pages_pretes_partent_avec_l_alerte(monde):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-03")
    monde.partir_de(date_activation="2026-12-01", depenses={"2026-12": 5.0 - 1.5 * cout(1000, 16_000)})
    monde.reponses("V1", "V2", suite=[reussi(FICHE, sortie=16_000)])
    monde.lancer()
    assert len(monde.etat.publies) == 1 and len(monde.etat.en_cours) == 1
    assert monde.depot.contenu("index")["alerte"]["type"] == "plafond"


def test_limite_du_jour_alerte_puis_rattrapage_le_lendemain(monde):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json",
                    depenses={"2026-12": 1.0}, depenses_jour={MAINTENANT.date().isoformat(): 1.0})
    monde.reponses("V1")
    monde.lancer()
    monde.lancer()
    assert monde.client.crees == [] and [sujet(n) for n in monde.depot.noms] == ["index"]
    assert monde.depot.contenu("index")["alerte"] == {"type": "plafond_jour", "depuis": MAINTENANT.date().isoformat()}
    monde.maintenant += timedelta(days=1)
    monde.lancer()
    assert monde.etat.alerte is None and list(monde.etat.publies) == ["V1"]


def test_limite_de_la_console_alerte_sans_erreur_ni_abandon(monde):
    """Refus à l'envoi, puis dans un lot : la loi garde sa place."""
    message = "You have reached your specified API usage limits. You will regain access on 2027-01-01 at 00:00 UTC."
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json")
    monde.client.panne_comptage = refus(400, "invalid_request_error", message)
    monde.lancer()
    assert monde.etat.alerte["type"] == "plafond"
    monde.client.panne_comptage = None
    refusee = {"type": "errored", "error": {"type": "error", "request_id": None,
                                            "error": {"type": "invalid_request_error", "message": message}}}
    monde.reponses("V1", suite=[refusee, refusee, refusee, reussi(FICHE)])
    for _ in range(3):
        monde.lancer()
    assert monde.etat.alerte["type"] == "plafond" and monde.etat.en_cours == {"V1": entree()} and not monde.etat.abandons
    monde.lancer()
    assert monde.etat.alerte is None and list(monde.etat.publies) == ["V1"]


def test_credits_epuises_apres_le_plafond_l_alerte_change(monde):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json",
                    alerte={"type": "plafond", "depuis": "2026-12-10"})
    monde.client.panne_comptage = refus(400, "invalid_request_error", SOLDE)
    with pytest.raises(anthropic.APIStatusError):
        monde.lancer()
    assert monde.etat.alerte == {"type": "credits", "depuis": MAINTENANT.date().isoformat()}


def test_une_autre_panne_laisse_l_alerte(monde):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", fichier_groupes="groupes-0123456789ab.json", alerte=ALERTE)

    def panne():
        raise RuntimeError("imprévu")

    with pytest.raises(RuntimeError):
        monde.lancer(creer_client=panne)
    assert monde.etat.alerte == ALERTE and not monde.depot.fichiers


def test_lien_absent_aucun_appel(monde):
    monde.scrutin(1, "2026-12-02")
    avant = monde.chemin.read_bytes()

    def sans_lien():
        raise ErreurConfiguration("PCLOUD_LIEN_DEPOT manque.")

    with pytest.raises(ErreurConfiguration):
        monde.lancer(creer_depot=sans_lien)
    assert monde.clients == 0 and monde.chemin.read_bytes() == avant


def test_reprise_d_un_lot_en_cours(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.client.consultations = 400
    monde.lancer()
    assert monde.maintenant - MAINTENANT == timedelta(hours=5)
    assert monde.etat.lot["id"] == "msgbatch_1" and not monde.depot.fichiers
    monde.client.lots["msgbatch_1"]["reste"] = monde.client.consultations = 0
    monde.lancer()
    assert len(monde.client.crees) == 1 and list(monde.etat.publies) == ["V1"]
    assert monde.etat.depenses["2026-12"] == pytest.approx(cout(1000, 500))


def test_sans_envoi_de_l_etat_aucune_depense(monde):
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")

    def panne():
        raise OSError("GitHub injoignable")

    with pytest.raises(OSError):
        monde.lancer(abriter=panne)
    assert monde.client.crees == [] and monde.etat.lot is None
    monde.lancer()
    monde.lancer()  # une loi déjà publiée n'est jamais redemandée
    assert len(monde.client.crees) == 1 and list(monde.etat.publies) == ["V1"]


def test_un_vote_absent_des_archives_attend_son_retour(monde):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-03")
    pretes = {uid: entree("prete", FICHE, a_verifier=False) for uid in ("V1", "V2")}
    monde.partir_de(date_activation="2026-12-01", en_cours=pretes)
    absent = monde.scrutins.pop("V1")
    monde.lancer()
    assert (monde.etat.en_cours, list(monde.etat.publies)) == ({"V1": pretes["V1"]}, ["V2"])
    monde.scrutins["V1"] = absent
    monde.lancer(creer_client=interdit)
    assert monde.etat.en_cours == {} and set(monde.etat.publies) == {"V1", "V2"}


def test_une_preparation_impossible_n_empeche_pas_les_autres(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    monde.scrutin(2, "2026-12-03")
    texte = monde.site.pop(URL_TEXTE.format("PIONANR5L17B1002"))
    monde.reponses("V1", "V2")
    with pytest.raises(ErreurPreparation, match="V2"):
        monde.lancer()
    assert (list(monde.etat.publies), monde.etat.en_cours) == (["V1"], {"V2": entree()})
    assert "1 erreur(s) de préparation" in caplog.messages[-1]
    monde.site[URL_TEXTE.format("PIONANR5L17B1002")] = texte
    monde.lancer()
    assert list(monde.etat.publies) == ["V1", "V2"]


def test_un_groupe_disparu_garde_son_nom(monde):
    monde.scrutin(1, "2026-12-02")
    monde.partir_de(date_activation="2026-12-01", groupes={"PO800490": {"nom": "Ancien nom", "sigle": "AN", "couleur": "#112233"}})
    monde.reponses("V1")
    monde.lancer()
    assert monde.depot.contenu("groupes") == {
        "PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"},
        "PO800490": {"nom": "Ancien nom", "sigle": "AN", "couleur": "#112233", "disparu": True},
    }


def test_des_archives_vides_arretent_tout(monde):
    avant = monde.chemin.read_bytes()
    with pytest.raises(ErreurSource):
        monde.lancer()
    assert monde.chemin.read_bytes() == avant


def test_maintenance_de_l_assemblee_signalee_une_fois_par_jour(monde, caplog):
    def en_maintenance():
        raise SiteEnMaintenance("Le site de l'Assemblée nationale est en maintenance.")

    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    en_erreur = []
    for heure in range(50):
        monde.maintenant = MAINTENANT + timedelta(hours=heure)
        try:
            monde.lancer(archives=en_maintenance, creer_client=interdit)
        except SiteEnMaintenance:
            en_erreur.append(heure)
    assert en_erreur == [24, 48]
    assert "maintenance" in caplog.text and monde.depot.noms == []

    monde.lancer()  # le site est revenu : la loi en attente est préparée
    assert list(monde.etat.publies) == ["V1"] and monde.etat.maintenance is None


def test_maintenance_a_blanc_sans_ecriture(monde):
    def en_maintenance():
        raise SiteEnMaintenance("maintenance")

    avant = monde.chemin.read_bytes()
    with pytest.raises(SiteEnMaintenance):
        monde.lancer("--a-blanc", archives=en_maintenance)
    assert monde.chemin.read_bytes() == avant


@pytest.mark.parametrize(("arguments", "activation", "pages"), [([], "2026-12-18", []), (["--depuis", "2026-12-01"], "2026-12-01", ["V1"])])
def test_premier_lancement(monde, arguments, activation, pages):
    monde.chemin.unlink()
    monde.scrutin(1, "2026-12-02")
    monde.reponses("V1")
    monde.lancer(*arguments)
    assert monde.etat.date_activation == activation and list(monde.etat.publies) == pages


# --- Essai pCloud et essai à blanc ------------------------------------------


def interdit(*_):
    raise AssertionError("appel interdit")


def test_essai_pcloud_sans_claude_ni_archive(monde):
    avant = monde.chemin.read_bytes()
    monde.lancer(mode="essai-pcloud", creer_client=interdit, archives=interdit)
    assert monde.depot.noms == ["essai-20261218T060000Z.json"]
    assert monde.chemin.read_bytes() == avant


def test_a_blanc_sans_secret_ni_ecriture(monde, caplog):
    monde.scrutin(1, "2026-12-02")
    avant = monde.chemin.read_bytes()
    monde.lancer("--a-blanc", creer_client=interdit, creer_depot=interdit)
    assert monde.chemin.read_bytes() == avant
    for attendu in ("V1", "L'eau 1", "En commission, première lecture", "Vote final", "Essai à blanc : 1 loi(s)"):
        assert attendu in caplog.text


# --- Ligne de commande ------------------------------------------------------


@pytest.fixture
def en_ligne(monde, monkeypatch):
    """`main` avec de vraies fabriques, sans réseau."""
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    monkeypatch.delenv("PCLOUD_LIEN_DEPOT", raising=False)
    monkeypatch.setattr("urllib.request.urlopen", interdit)
    monkeypatch.setattr(cli, "Pages", lambda: Pages(lambda url: monde.site.get(url, "")))
    monkeypatch.setattr(cli, "executer", partial(executer, amendements=monde.amendements))

    def lancer(*arguments):
        return main(["--racine", str(monde.racine), *arguments])

    return lancer


def test_lien_absent_code_2(en_ligne, caplog):
    assert en_ligne("--mode", "essai-pcloud") == 2
    assert en_ligne("--mode", "normal") == 2
    assert "PCLOUD_LIEN_DEPOT" in caplog.text


def test_lien_illisible_code_2(en_ligne, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", f"https://u.pcloud.link/{CODE}")
    assert en_ligne("--mode", "essai-pcloud") == 2
    assert CODE not in caplog.text


def test_cle_absente_code_2(en_ligne, monde, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", LIEN)
    monde.scrutin(1, "2026-12-02")
    assert en_ligne("--mode", "normal", "--archives", str(monde.archives())) == 2
    assert "ANTHROPIC_API_KEY" in caplog.text
    assert CODE not in caplog.text and CODE not in monde.chemin.read_text(encoding="utf-8")


def test_a_blanc_avec_des_archives_locales(en_ligne, monde, caplog):
    monde.scrutin(1, "2026-12-02")
    assert en_ligne("--mode", "normal", "--a-blanc", "--archives", str(monde.archives())) == 0
    assert "V1" in caplog.text and monde.etat.publies == {}


def test_archives_telechargees_par_defaut(en_ligne, monde, monkeypatch):
    monde.scrutin(1, "2026-12-02")
    dossiers = []
    monkeypatch.setattr(cli, "telecharger", lambda dossier: dossiers.append(dossier) or monde.archives())
    monde.archives()
    assert en_ligne("--mode", "normal", "--a-blanc") == 0
    assert dossiers == [monde.racine / "archives"]  # des archives anciennes sont remplacées


def test_erreur_de_l_execution_code_1_sans_secret(en_ligne, monkeypatch, caplog):
    monkeypatch.setenv("PCLOUD_LIEN_DEPOT", LIEN)
    monkeypatch.setattr("siege578.pcloud.time.sleep", lambda _: None)

    def panne(requete, timeout=None):
        raise OSError(requete.full_url)

    monkeypatch.setattr("urllib.request.urlopen", panne)
    assert en_ligne("--mode", "essai-pcloud") == 1
    assert "pCloud" in caplog.text and CODE not in caplog.text


@pytest.mark.parametrize(
    "arguments",
    [[], ["--mode", "test"], ["--mode", "normal", "--depuis", "hier"], ["--mode", "essai-pcloud", "--a-blanc"]],
)
def test_arguments_refuses(arguments):
    with pytest.raises(SystemExit) as e:
        lire_options(arguments)
    assert e.value.code == 2


def test_depuis_vide_vaut_absent():
    """Le formulaire de GitHub transmet une chaîne vide."""
    assert lire_options(["--mode", "normal", "--depuis", ""]).depuis is None
    assert lire_options(["--mode", "normal", "--depuis", "2026-12-01"]).depuis == date(2026, 12, 1)
