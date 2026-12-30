"""Téléchargement et lecture des archives ouvertes de l'Assemblée nationale."""
from __future__ import annotations

import json
import logging
import re
import shutil
import time
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from collections.abc import Iterable, Iterator
from datetime import date
from pathlib import Path

from .modeles import Acteurs, Depute, Groupe, Parole, PositionGroupe, Scrutin, Voix, VotesDeputes

URL_BASE = "https://data.assemblee-nationale.fr/static/openData/repository/17/"
ARCHIVES = {
    "scrutins.zip": "loi/scrutins/Scrutins.json.zip",
    "dossiers.zip": "loi/dossiers_legislatifs/Dossiers_Legislatifs.json.zip",
    "cr.zip": "vp/syceronbrut/syseron.xml.zip",
    "amo.zip": "amo/deputes_actifs_mandats_actifs_organes/"
    "AMO10_deputes_actifs_mandats_actifs_organes.json.zip",
}
ESSAIS = 3
REPRISES = 20  # d'un même transfert
BLOCAGES = 4  # reprises de suite sans rien recevoir
_NS = "{http://schemas.assemblee-nationale.fr/referentiel}"
_SEANCE_REF = re.compile(rb"<seanceRef>([^<]+)</seanceRef>")


journal = logging.getLogger(__name__)


class ErreurSource(Exception):
    """Une archive n'a pas pu être téléchargée ou n'est pas un ZIP valide."""


class SiteEnMaintenance(ErreurSource):
    """Le site de l'Assemblée envoie sa page de maintenance à la place des archives."""


def _recevoir(url: str, partiel: Path) -> None:
    """Écrit le fichier entier dans `partiel`.

    Le serveur coupe parfois un long transfert, et `urllib` n'en dit rien : la taille reçue est comparée à
    la taille annoncée, puis le transfert reprend où il s'est arrêté, si le fichier n'a pas changé.
    """
    recu, total, version, blocages = 0, 0, None, 0
    for _ in range(REPRISES):
        entetes = {"User-Agent": "siege578-preparateur"}
        if recu:
            entetes |= {"Range": f"bytes={recu}-", "If-Range": version}
        with urllib.request.urlopen(urllib.request.Request(url, headers=entetes), timeout=120) as reponse:
            suite = reponse.status == 206
            if not suite:
                total, version = int(reponse.headers.get("Content-Length") or 0), reponse.headers.get("ETag")
            with partiel.open("ab" if suite else "wb") as f:
                shutil.copyfileobj(reponse, f)
        avant, recu = recu, partiel.stat().st_size
        if recu >= total:
            return
        journal.warning("Transfert coupé à %d octets sur %d : %s.", recu, total, url)
        blocages = 0 if recu > avant else blocages + 1
        if version is None or blocages == BLOCAGES:
            break
        time.sleep(2**blocages)
    raise ErreurSource(f"transfert coupé à {recu} octets sur {total}")


def _page_de_maintenance(fichier: Path) -> bool:
    with fichier.open("rb") as f:
        debut = f.read(20_000).lower()
    return debut.lstrip().startswith((b"<!doctype html", b"<html")) and b"maintenance" in debut


def _telecharger_un(url: str, cible: Path) -> None:
    partiel = cible.with_name(cible.name + ".part")
    derniere: Exception | None = None
    for essai in range(ESSAIS):
        if essai:
            time.sleep(2**essai)
        try:
            _recevoir(url, partiel)
            with zipfile.ZipFile(partiel) as z:
                mauvais = z.testzip()
            if mauvais is not None:
                raise ErreurSource(f"membre corrompu : {mauvais}")
            partiel.replace(cible)
            return
        except (OSError, zipfile.BadZipFile, ErreurSource) as e:
            derniere = e
    maintenance = isinstance(derniere, zipfile.BadZipFile) and _page_de_maintenance(partiel)
    partiel.unlink(missing_ok=True)
    if maintenance:
        raise SiteEnMaintenance(f"le site de l'Assemblée nationale est en maintenance : {url}")
    raise ErreurSource(f"échec du téléchargement de {url} : {derniere}")


def telecharger(dossier: Path, noms: Iterable[str] = tuple(ARCHIVES)) -> None:
    """Enregistre dans `dossier` les archives demandées, toutes par défaut."""
    dossier.mkdir(parents=True, exist_ok=True)
    for nom in noms:
        _telecharger_un(URL_BASE + ARCHIVES[nom], dossier / nom)


def _liste(valeur) -> list:
    if valeur is None:
        return []
    return valeur if isinstance(valeur, list) else [valeur]


def _entier(valeur) -> int:
    return int(valeur or 0)


def _scrutin(brut: dict) -> Scrutin:
    dossier = (brut.get("objet") or {}).get("dossierLegislatif") or {}
    synthese = brut["syntheseVote"]
    decompte = synthese["decompte"]
    groupes = ((brut.get("ventilationVotes") or {}).get("organe") or {}).get("groupes") or {}
    positions = []
    for g in _liste(groupes.get("groupe")):
        vote = g["vote"]
        voix = vote["decompteVoix"]
        positions.append(
            PositionGroupe(
                organe_ref=g["organeRef"],
                position=vote.get("positionMajoritaire"),
                pour=_entier(voix["pour"]),
                contre=_entier(voix["contre"]),
                abstentions=_entier(voix["abstentions"]),
            )
        )
    return Scrutin(
        uid=brut["uid"],
        numero=int(brut["numero"]),
        date=date.fromisoformat(brut["dateScrutin"]),
        type_code=brut["typeVote"]["codeTypeVote"],
        type_libelle=brut["typeVote"]["libelleTypeVote"],
        titre=brut["titre"],
        sort=brut["sort"]["code"],
        seance_ref=brut["seanceRef"],
        dossier_ref=dossier.get("dossierRef"),
        dossier_libelle=dossier.get("libelle"),
        votants=_entier(synthese["nombreVotants"]),
        pour=_entier(decompte["pour"]),
        contre=_entier(decompte["contre"]),
        abstentions=_entier(decompte["abstentions"]),
        groupes=tuple(positions),
    )


def lire_scrutins(zip_: Path) -> list[Scrutin]:
    scrutins = []
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            if nom.endswith(".json"):
                scrutins.append(_scrutin(json.loads(z.read(nom))["scrutin"]))
    return sorted(scrutins, key=lambda s: s.numero)


def _siege(valeur) -> int | None:
    return int(valeur) if valeur and str(valeur).isdigit() else None


def _votes(brut: dict) -> VotesDeputes:
    voix, causes = {}, {}
    groupes = ((brut.get("ventilationVotes") or {}).get("organe") or {}).get("groupes") or {}
    for g in _liste(groupes.get("groupe")):
        nominatif = g["vote"].get("decompteNominatif") or {}
        for liste, choix in (("pours", "pour"), ("contres", "contre"), ("abstentions", "abstention")):
            for v in _liste((nominatif.get(liste) or {}).get("votant")):
                voix[v["acteurRef"]] = Voix(
                    g["organeRef"], choix, v.get("parDelegation") == "true", _siege(v.get("numPlace"))
                )
        for v in _liste((nominatif.get("nonVotants") or {}).get("votant")):
            if v.get("causePositionVote"):
                causes[v["acteurRef"]] = v["causePositionVote"]
    return VotesDeputes(voix, causes)


def lire_votes(zip_: Path, uids: set[str]) -> dict[str, VotesDeputes]:
    """Vote de chaque député, pour les seuls scrutins demandés."""
    with zipfile.ZipFile(zip_) as z:
        return {
            Path(nom).stem: _votes(json.loads(z.read(nom))["scrutin"])
            for nom in z.namelist()
            if nom.endswith(".json") and Path(nom).stem in uids
        }


def lire_tous_les_votes(zip_: Path) -> list[VotesDeputes]:
    """Vote de chaque député à tous les scrutins, du plus ancien au plus récent."""
    votes = []
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            if nom.endswith(".json"):
                brut = json.loads(z.read(nom))["scrutin"]
                votes.append((int(brut["numero"]), _votes(brut)))
    return [v for _, v in sorted(votes, key=lambda e: e[0])]


def _morceaux(element: ET.Element):
    yield element.text or ""
    for enfant in element:
        if enfant.tag.removeprefix(_NS) == "br":
            yield " "
        yield from _morceaux(enfant)
        yield enfant.tail or ""


def _texte(element: ET.Element) -> str:
    brut = "".join(_morceaux(element)).replace("\u00a0", " ").replace("\u202f", " ")
    return re.sub(r"\s+", " ", brut).strip()


def _instant(texte: ET.Element | None) -> int | None:
    valeur = texte.get("stime") if texte is not None else None
    return int(float(valeur)) if valeur and re.fullmatch(r"\d+(\.\d+)?", valeur) else None


def _paroles(contenu: ET.Element) -> list[Parole]:
    paroles: list[Parole] = []

    def parcourir(element: ET.Element) -> None:
        etiquette = element.tag.removeprefix(_NS)
        if etiquette == "paragraphe":
            nom = element.find(f"{_NS}orateurs/{_NS}orateur/{_NS}nom")
            texte = element.find(f"{_NS}texte")
            paroles.append(
                Parole(
                    acteur_ref=element.get("id_acteur"),
                    orateur=_texte(nom) if nom is not None else "",
                    texte=_texte(texte) if texte is not None else "",
                    titre=False,
                    niveau=None,
                    instant=_instant(texte),
                )
            )
            return
        if etiquette == "point":
            texte = element.find(f"{_NS}texte")
            if texte is not None:
                niveau = element.get("nivpoint")
                paroles.append(
                    Parole(None, "", _texte(texte), True, int(niveau) if niveau else None)
                )
        for enfant in element:
            parcourir(enfant)

    parcourir(contenu)
    return paroles


def _fichiers_des_seances(zip_: Path, seances: set[str]) -> Iterator[tuple[str, str, bytes]]:
    """Séance, nom du compte rendu et contenu XML, pour les seules séances demandées."""
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            if nom.endswith(".xml"):
                brut = z.read(nom)
                m = _SEANCE_REF.search(brut)
                if m and m.group(1).decode() in seances:
                    yield m.group(1).decode(), Path(nom).stem, brut


def lire_comptes_rendus(zip_: Path, seances: set[str]) -> dict[str, list[Parole]]:
    resultat: dict[str, list[Parole]] = {}
    for seance, _, brut in _fichiers_des_seances(zip_, seances):
        contenu = ET.fromstring(brut).find(f"{_NS}contenu")
        if contenu is not None:
            resultat[seance] = _paroles(contenu)
    return resultat


def noms_des_comptes_rendus(zip_: Path, seances: set[str]) -> dict[str, str]:
    """Séance -> identifiant de son compte rendu."""
    return {seance: nom for seance, nom, _ in _fichiers_des_seances(zip_, seances)}


def _uid(valeur) -> str:
    return valeur["#text"] if isinstance(valeur, dict) else valeur


def lire_deputes(zip_: Path) -> dict[str, Depute]:
    """Députés en fonction."""
    deputes = {}
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            if "/acteur/" not in nom or not nom.endswith(".json"):
                continue
            acteur = json.loads(z.read(nom))["acteur"]
            actifs = [m for m in _liste((acteur.get("mandats") or {}).get("mandat")) if not m.get("dateFin")]
            siege = next((m for m in actifs if m.get("typeOrgane") == "ASSEMBLEE"), None)
            groupe = next((m for m in actifs if m.get("typeOrgane") == "GP"), None)
            if siege and groupe:
                ident = acteur["etatCivil"]["ident"]
                deputes[_uid(acteur["uid"])] = Depute(
                    nom=f"{ident['prenom']} {ident['nom']}",
                    organe_ref=groupe["organes"]["organeRef"],
                    siege=_siege((siege.get("mandature") or {}).get("placeHemicycle")),
                    depuis=date.fromisoformat(siege["dateDebut"]),
                )
    return deputes


def lire_acteurs(zip_: Path) -> Acteurs:
    groupes: dict[str, Groupe] = {}
    groupe_par_acteur: dict[str, str] = {}
    with zipfile.ZipFile(zip_) as z:
        for nom in z.namelist():
            if not nom.endswith(".json"):
                continue
            if "/organe/" in nom:
                organe = json.loads(z.read(nom))["organe"]
                if organe.get("codeType") == "GP":
                    ref = organe["uid"]
                    groupes[ref] = Groupe(
                        organe_ref=ref,
                        nom=organe["libelle"],
                        sigle=organe.get("libelleAbrev") or organe.get("libelleAbrege") or "",
                        couleur=organe.get("couleurAssociee") or "",
                    )
            elif "/acteur/" in nom:
                acteur = json.loads(z.read(nom))["acteur"]
                mandats = _liste((acteur.get("mandats") or {}).get("mandat"))
                for mandat in mandats:
                    if mandat.get("typeOrgane") == "GP" and not mandat.get("dateFin"):
                        groupe_par_acteur[_uid(acteur["uid"])] = mandat["organes"]["organeRef"]
    return Acteurs(groupes=groupes, groupe_par_acteur=groupe_par_acteur)
