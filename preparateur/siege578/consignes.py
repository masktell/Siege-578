"""Recopie dans le README les consignes envoyées à l'IA : `python -m siege578.consignes` depuis `preparateur`."""
from __future__ import annotations

import re
from pathlib import Path

from .fiches import SCHEMA_FICHE, SYSTEME_CORRECTION, SYSTEME_REDACTION

README = Path(__file__).resolve().parents[2] / "README.md"
DEBUT, FIN = "<!-- consignes : début -->", "<!-- consignes : fin -->"


def _lisible(consignes: str) -> str:
    """Le même texte, sans que GitHub prenne ses marques pour de la mise en forme."""
    texte = consignes.replace("*", r"\*")
    texte = re.sub(r"(?m)^# (.+)$", r"\n**\1**\n", texte)
    texte = re.sub(r"(?<!\n)\n(?![\n-])", "\n\n", texte)
    return re.sub(r"\n{3,}", "\n\n", texte).strip()


def _rubriques(schema: dict, retrait: str = "") -> list[str]:
    lignes = []
    for nom, champ in schema["properties"].items():
        lignes.append(f"{retrait}- `{nom}`" + (f" : {champ['description']}" if "description" in champ else ""))
        interieur = champ.get("items", champ)
        if "properties" in interieur:
            lignes += _rubriques(interieur, retrait + "  ")
    return lignes


def bloc() -> str:
    rubriques = "\n".join(_rubriques(SCHEMA_FICHE))
    return f"""\
{DEBUT}
<details>
<summary><b>Voir ce qui est envoyé à l'intelligence artificielle</b></summary>

Pour chaque loi, le robot envoie trois choses à Claude Sonnet, l'intelligence artificielle d'Anthropic :

1. les **consignes** ci-dessous, les mêmes pour toutes les lois ;
2. la **liste des rubriques** à remplir ;
3. le **dossier de la loi** : son titre, la date du vote, la liste des partis, le texte de départ, ses versions successives, les changements demandés et tous les débats.

Vos votes n'en font pas partie : le robot ne les connaît pas.

#### Les consignes

{_lisible(SYSTEME_REDACTION)}

#### Les rubriques à remplir

{rubriques}

#### Si le robot trouve un défaut

Le robot relit chaque page. S'il y trouve par exemple le nom d'un parti, il la renvoie avec la liste des défauts et ces consignes :

{_lisible(SYSTEME_CORRECTION)}

</details>
{FIN}"""


def mettre_a_jour(readme: str) -> str:
    avant, reste = readme.split(DEBUT)
    return avant + bloc() + reste.split(FIN)[1]


if __name__ == "__main__":
    README.write_text(mettre_a_jour(README.read_text(encoding="utf-8")), encoding="utf-8", newline="\n")
